"""Playwright automation for the Flipkart Seller Hub listing workflows.

The bot keeps a persistent browser storage state (cookies / local storage) so
a human login performed once can be reused by later automated runs.  All
Playwright calls carry explicit timeouts, and every public coroutine is
guaranteed to return its documented dictionary rather than raising.

The module is import-safe: Playwright and the template helper are imported
lazily, so importing this file needs neither a network connection nor
credentials.
"""

from __future__ import annotations

import asyncio
import logging
import os
import time
from typing import Any

LOGGER = logging.getLogger(__name__)

SELLER_HUB_URL = "https://seller.flipkart.com"
HOME_URL = "https://seller.flipkart.com/home"

# Candidate bulk-listing / bulk-upload destinations.  Flipkart has used several
# URL schemes over time, so each is tried in order until one looks useful.
BULK_UPLOAD_URLS: tuple[str, ...] = (
    "https://seller.flipkart.com/index.php?action=bulkupload",
    "https://seller.flipkart.com/bulk-upload",
    "https://seller.flipkart.com/listing/bulk-upload",
    "https://seller.flipkart.com/add-listing",
)

ADD_LISTING_TEXTS: tuple[str, ...] = ("Add Listing", "Bulk Listings", "Add Bulk Listings")
DOWNLOAD_TEXTS: tuple[str, ...] = (
    "Download Template",
    "Sample Template",
    "Download sample",
    "Download Sample",
    "Download",
)
FILE_INPUT_SELECTORS: tuple[str, ...] = (
    "input[type=file]",
    "input[name*=file]",
    "input[accept*=excel]",
    "input[accept*='xls']",
)
UPLOAD_TEXTS: tuple[str, ...] = ("Upload File", "Upload", "Submit")
STATUS_KEYWORDS: tuple[str, ...] = ("success", "uploaded", "validation", "error", "rejected")


def _playwright_factory() -> Any:
    """Lazily import ``async_playwright``; return None if unavailable."""
    try:
        from playwright.async_api import async_playwright

        return async_playwright
    except Exception as exc:  # pragma: no cover - depends on environment
        LOGGER.warning("Playwright is unavailable: %s", exc)
        return None


def _make_blank_template(path: str) -> str | None:
    """Delegate to template_mapper.make_blank_template without import risk."""
    try:
        from template_mapper import make_blank_template

        return make_blank_template(path)
    except Exception as exc:  # pragma: no cover
        LOGGER.warning("Blank template fallback failed: %s", exc)
        return None


def _safe_filename(name: str | None, fallback: str) -> str:
    cleaned = os.path.basename(name or "") or fallback
    cleaned = "".join(ch if ch.isalnum() or ch in "._- " else "_" for ch in cleaned)
    return cleaned.strip() or fallback


class FlipkartBot:
    """Automate login verification, template download and bulk template upload."""

    def __init__(self, storage_state_path: str, headless: bool = True) -> None:
        """
        Args:
            storage_state_path: JSON file holding Playwright storage state.
            headless: Whether Chromium should run without a visible window.
        """
        self.storage_state_path = os.fspath(storage_state_path)
        self.headless = bool(headless)

    # ------------------------------------------------------------------ #
    # Browser lifecycle helpers
    # ------------------------------------------------------------------ #

    async def _open(self) -> tuple[Any, Any, Any, Any]:
        """Start Playwright/Chromium and return (playwright, browser, context, page)."""
        factory = _playwright_factory()
        if factory is None:
            return None, None, None, None

        playwright = await factory().start()
        browser = await playwright.chromium.launch(
            headless=self.headless,
            args=["--no-sandbox", "--disable-dev-shm-usage"],
        )
        context_kwargs: dict[str, Any] = {}
        if os.path.isfile(self.storage_state_path):
            context_kwargs["storage_state"] = self.storage_state_path
            LOGGER.info("Using saved storage state from %s", self.storage_state_path)
        else:
            LOGGER.warning("No storage state at %s; starting an anonymous session", self.storage_state_path)
        context = await browser.new_context(**context_kwargs)
        page = await context.new_page()
        return playwright, browser, context, page

    @staticmethod
    async def _close(playwright: Any, browser: Any, context: Any) -> None:
        """Close context, browser and Playwright, never propagating errors."""
        for closer in (
            (context, "close"),
            (browser, "close"),
            (playwright, "stop"),
        ):
            target, method_name = closer
            if target is None:
                continue
            try:
                await getattr(target, method_name)()
            except Exception as exc:  # pragma: no cover - defensive
                LOGGER.debug("Error during browser cleanup (%s): %s", method_name, exc)

    @staticmethod
    async def _has(page: Any, selector: str, timeout: int = 3000) -> bool:
        """Return True when a selector appears within ``timeout`` ms."""
        try:
            await page.locator(selector).first.wait_for(state="attached", timeout=timeout)
            return True
        except Exception:
            return False

    @staticmethod
    async def _body_text(page: Any, timeout: int = 5000) -> str:
        """Read lower-cased body text with an explicit timeout."""
        try:
            text = await page.locator("body").first.inner_text(timeout=timeout)
            return (text or "").lower()
        except Exception:
            return ""

    @staticmethod
    async def _click_text(page: Any, texts: tuple[str, ...], timeout: int = 6000) -> bool:
        """Click the first visible element whose text matches one of ``texts``."""
        for text in texts:
            try:
                await page.get_by_text(text, exact=False).first.click(timeout=timeout)
                LOGGER.info("Clicked text link/button: %s", text)
                return True
            except Exception:
                continue
        return False

    async def _goto_bulk_upload(self, page: Any) -> bool:
        """Navigate from Seller Hub to the bulk upload page via URLs or links."""
        try:
            await page.goto(HOME_URL, wait_until="domcontentloaded", timeout=30000)
        except Exception as exc:
            LOGGER.warning("Could not open Seller Hub home: %s", exc)

        if await self._click_text(page, ADD_LISTING_TEXTS, timeout=8000):
            await self._click_text(page, ("Bulk Listings", "Add Bulk Listings", "Upload via CSV"), timeout=8000)
            return True

        for url in BULK_UPLOAD_URLS:
            try:
                await page.goto(url, wait_until="domcontentloaded", timeout=15000)
                body = await self._body_text(page, timeout=5000)
                if any(word in body for word in ("bulk", "template", "upload", "listing")):
                    LOGGER.info("Reached bulk upload page at %s", url)
                    return True
            except Exception as exc:
                LOGGER.debug("Bulk URL %s failed: %s", url, exc)
        return False

    @staticmethod
    async def _select_if_found(page: Any, selectors: tuple[str, ...], value: str, label: str) -> None:
        """Select ``value`` in the first matching dropdown, if any."""
        if not value:
            return
        for selector in selectors:
            if not await FlipkartBot._has(page, selector, timeout=2000):
                continue
            locator = page.locator(selector).first
            try:
                await locator.select_option(label=value, timeout=5000)
                LOGGER.info("Selected %s by label: %s", label, value)
                return
            except Exception:
                try:
                    await locator.select_option(value=value, timeout=5000)
                    LOGGER.info("Selected %s by value: %s", label, value)
                    return
                except Exception as exc:
                    LOGGER.debug("Could not select %s (%s): %s", label, value, exc)

    # ------------------------------------------------------------------ #
    # Public API
    # ------------------------------------------------------------------ #

    async def verify_login(self) -> bool:
        """Return True when the saved session is an authenticated seller session.

        A session counts as logged-in when the resulting URL contains ``/home``
        or ``seller.flipkart.com/index`` *and* there is no password field and
        no visible Login/Sign In text.  The browser is always closed.
        """
        playwright = browser = context = None
        try:
            playwright, browser, context, page = await self._open()
            if page is None:
                return False

            await page.goto(SELLER_HUB_URL, wait_until="domcontentloaded", timeout=30000)
            url = (page.url or "").lower()
            url_says_logged_in = "/home" in url or "seller.flipkart.com/index" in url
            has_password = await self._has(page, "input[type=password]", timeout=3000)
            body = await self._body_text(page, timeout=5000)
            login_text_present = "login" in body or "sign in" in body

            logged_in = bool(url_says_logged_in and not has_password and not login_text_present)
            LOGGER.info(
                "Login check: url=%s url_ok=%s password_field=%s login_text=%s result=%s",
                url,
                url_says_logged_in,
                has_password,
                login_text_present,
                logged_in,
            )
            return logged_in
        except Exception as exc:  # pragma: no cover - defensive
            LOGGER.warning("Login verification failed: %s", exc)
            return False
        finally:
            await self._close(playwright, browser, context)

    async def download_blank_template(self, vertical: str, brand: str, output_dir: str) -> dict:
        """Download the official blank template, or fall back to a canonical xlsx.

        Returns a dict with keys ``path``, ``gated_brand``, ``message`` and
        ``screenshot``.  This coroutine never raises: timeouts, missing
        selectors and unavailable downloads all degrade to a generated blank
        template so the listing pipeline can continue.
        """
        os.makedirs(output_dir, exist_ok=True)
        result: dict[str, Any] = {
            "path": None,
            "gated_brand": False,
            "message": "",
            "screenshot": None,
        }
        playwright = browser = context = None

        try:
            playwright, browser, context, page = await self._open()
            if page is None:
                result["message"] = "Playwright unavailable; used fallback blank template."
                return result

            await self._goto_bulk_upload(page)

            await self._select_if_found(
                page,
                ("select[name*=vertical]", "select#vertical", "select[id*=vertical]"),
                vertical,
                "vertical",
            )
            await self._select_if_found(
                page,
                ("select[name*=brand]", "select#brand", "select[id*=brand]"),
                brand,
                "brand",
            )

            body = await self._body_text(page, timeout=5000)
            result["gated_brand"] = "gated brand" in body
            if result["gated_brand"]:
                result["message"] = "Gated brand detected for '%s'." % brand

            try:
                async with page.expect_download(timeout=20000) as download_info:
                    clicked = await self._click_text(page, DOWNLOAD_TEXTS, timeout=6000)
                    if not clicked:
                        for selector in (
                            "a[href*=template]",
                            "a[href*=sample]",
                            "a[download]",
                            "button:has-text('Download')",
                        ):
                            if await self._has(page, selector, timeout=2000):
                                try:
                                    await page.locator(selector).first.click(timeout=6000)
                                    clicked = True
                                    break
                                except Exception as exc:
                                    LOGGER.debug("Download selector %s failed: %s", selector, exc)
                    if not clicked:
                        raise RuntimeError("No download trigger found on the page")

                download = await asyncio.wait_for(download_info.value, timeout=10)
                filename = _safe_filename(
                    getattr(download, "suggested_filename", None),
                    "blank_template_%s_%s.xlsx" % (vertical or "vertical", brand or "brand"),
                )
                if not filename.lower().endswith((".xls", ".xlsx")):
                    filename += ".xlsx"
                destination = os.path.join(output_dir, filename)
                await asyncio.wait_for(download.save_as(destination), timeout=20)
                result["path"] = destination
                result["message"] = (result["message"] + " " if result["message"] else "") + (
                    "Downloaded official blank template from Seller Hub."
                )
                LOGGER.info("Saved downloaded template to %s", destination)
            except Exception as exc:
                LOGGER.warning("Template download failed (%s); using fallback", exc)
                fallback = _make_blank_template(
                    os.path.join(
                        output_dir,
                        "blank_template_%s_%s.xlsx" % (vertical or "vertical", brand or "brand"),
                    )
                )
                result["path"] = fallback
                result["message"] = (result["message"] + " " if result["message"] else "") + (
                    "Live template download failed (%s); used generated blank template." % exc
                )

            try:
                screenshot_path = os.path.join(output_dir, "blank_template_page.png")
                await page.screenshot(path=screenshot_path, full_page=False, timeout=10000)
                result["screenshot"] = screenshot_path
            except Exception as exc:  # pragma: no cover
                LOGGER.debug("Screenshot failed: %s", exc)
        except Exception as exc:  # pragma: no cover - outer safety net
            LOGGER.warning("download_blank_template failed: %s", exc)
            result["message"] = (result["message"] + " " if result["message"] else "") + str(exc)
        finally:
            await self._close(playwright, browser, context)
            if result["path"] is None:
                fallback = _make_blank_template(
                    os.path.join(
                        output_dir,
                        "blank_template_%s_%s.xlsx" % (vertical or "vertical", brand or "brand"),
                    )
                )
                result["path"] = fallback
                if fallback is None:
                    result["message"] = (result["message"] + " " if result["message"] else "") + (
                        "Fallback template generation failed."
                    )
        return result

    async def upload_filled_template(self, xlsx_path: str, output_dir: str) -> dict:
        """Upload a filled xlsx template to Flipkart bulk upload.

        Returns ``{"success", "status", "message", "screenshot"}`` and never
        raises.  Status polling uses Playwright waits only (no ``time.sleep``).
        """
        result: dict[str, Any] = {
            "success": False,
            "status": "error",
            "message": "",
            "screenshot": None,
        }
        playwright = browser = context = None

        if not os.path.isfile(xlsx_path):
            result["message"] = "Upload file does not exist: %s" % xlsx_path
            return result

        try:
            os.makedirs(output_dir, exist_ok=True)
            playwright, browser, context, page = await self._open()
            if page is None:
                result["message"] = "Playwright unavailable; upload not attempted."
                return result

            await self._goto_bulk_upload(page)

            file_input = None
            for selector in FILE_INPUT_SELECTORS:
                if await self._has(page, selector, timeout=3000):
                    file_input = page.locator(selector).first
                    break
            if file_input is None:
                raise RuntimeError("No file input found on the bulk upload page")

            await file_input.set_input_files(xlsx_path, timeout=15000)
            LOGGER.info("Attached %s to the upload form", xlsx_path)

            clicked = False
            for label in UPLOAD_TEXTS:
                try:
                    await page.get_by_role("button", name=label).first.click(timeout=6000)
                    clicked = True
                    LOGGER.info("Clicked upload button: %s", label)
                    break
                except Exception:
                    try:
                        await page.get_by_text(label, exact=False).first.click(timeout=6000)
                        clicked = True
                        LOGGER.info("Clicked upload text button: %s", label)
                        break
                    except Exception:
                        continue
            if not clicked:
                LOGGER.warning("No upload button clicked; waiting for automatic status changes")

            deadline = time.monotonic() + 25.0
            status = "unknown"
            while time.monotonic() < deadline:
                body = await self._body_text(page, timeout=3000)
                for keyword in STATUS_KEYWORDS:
                    if keyword in body:
                        status = keyword
                        break
                if status != "unknown":
                    break
                await page.wait_for_timeout(1000)

            result["status"] = status
            result["success"] = status in ("success", "uploaded", "validation")
            result["message"] = (
                "Template uploaded; page status: %s" % status
                if result["success"]
                else "Upload status could not be confirmed (status: %s)" % status
            )

            try:
                screenshot_path = os.path.join(output_dir, "upload_status.png")
                await page.screenshot(path=screenshot_path, full_page=False, timeout=10000)
                result["screenshot"] = screenshot_path
            except Exception as exc:  # pragma: no cover
                LOGGER.debug("Screenshot failed: %s", exc)
        except Exception as exc:  # pragma: no cover - outer safety net
            LOGGER.warning("upload_filled_template failed: %s", exc)
            result["success"] = False
            result["status"] = "error"
            result["message"] = str(exc)
        finally:
            await self._close(playwright, browser, context)
        return result


__all__ = ["FlipkartBot"]
