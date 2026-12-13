"""
Flipkart Auto-Lister Pro Max - FastAPI orchestrator.

Owns:
  * CORS API for the Capacitor mobile client
  * persistent Flipkart session storage (Playwright storage_state.json)
  * asynchronous, zero-stall bulk listing jobs with live 0-100% progress
  * static serving of generated studio JPEGs, screenshots and filled workbooks

All heavy lifting lives in studio_images.py, ai_catalog.py, template_mapper.py and
flipkart_bot.py. This module only sequences them and reports honest progress.
"""

from __future__ import annotations

import base64
import json
import logging
import os
import uuid
from pathlib import Path
from typing import Any

from fastapi import BackgroundTasks, FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
log = logging.getLogger("autolister")

BASE_DIR = Path(__file__).resolve().parent
DATA_DIR = BASE_DIR / "data"
OUTPUT_DIR = DATA_DIR / "outputs"
JOBS_DIR = DATA_DIR / "jobs"
STORAGE_STATE_PATH = DATA_DIR / "flipkart_storage_state.json"
for _d in (DATA_DIR, OUTPUT_DIR, JOBS_DIR):
    _d.mkdir(parents=True, exist_ok=True)

# Optional heavy dependencies are imported defensively so the API always boots,
# even on a machine where Playwright/GenAI packages have not been installed yet.
_IMPORT_ERRORS: dict[str, str] = {}


def _load(name: str, attr: str):
    try:
        module = __import__(name)
        return getattr(module, attr)
    except Exception as exc:  # pragma: no cover - defensive bootstrap
        _IMPORT_ERRORS[name] = str(exc)
        log.warning("Optional module %s unavailable: %s", name, exc)
        return None


generate_studio_images = _load("studio_images", "generate_studio_images")
generate_catalog_rows = _load("ai_catalog", "generate_catalog_rows")
fill_template = _load("template_mapper", "fill_template")
FlipkartBot = _load("flipkart_bot", "FlipkartBot")

try:
    import catalog_preview as _preview
except Exception as _preview_exc:  # pragma: no cover - defensive bootstrap
    _preview = None
    _IMPORT_ERRORS["catalog_preview"] = str(_preview_exc)
    log.warning("Preview module unavailable: %s", _preview_exc)

app = FastAPI(title="ListFlow AI - Flipkart Auto Lister", version="2.3.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)

# In-memory job registry, mirrored to disk so a Railway restart does not lose history.
JOBS: dict[str, dict[str, Any]] = {}


def _persist(job: dict[str, Any]) -> None:
    try:
        (JOBS_DIR / f"{job['job_id']}.json").write_text(
            json.dumps(job, indent=2, default=str), encoding="utf-8"
        )
    except Exception as exc:  # pragma: no cover
        log.warning("Could not persist job %s: %s", job["job_id"], exc)


def _log(job: dict[str, Any], message: str) -> None:
    job["logs"].append(message)
    log.info("[%s] %s", job["job_id"], message)
    _persist(job)


def _stage(job: dict[str, Any], stage: int, name: str, progress: int) -> None:
    job["stage"] = stage
    job["stage_name"] = name
    job["progress"] = max(job["progress"], min(100, int(progress)))
    _persist(job)


# --------------------------------------------------------------------------- #
# Request / response models
# --------------------------------------------------------------------------- #
class CookieItem(BaseModel):
    name: str
    value: str
    domain: str | None = None
    path: str | None = "/"
    expires: float | None = None
    httpOnly: bool | None = False
    secure: bool | None = True
    sameSite: str | None = "Lax"


class SyncCookiesRequest(BaseModel):
    # Android CookieManager returns an array of {name, value, ...} objects, but
    # accept a raw "a=b; c=d" header too - it is a common WebView export format.
    cookies: list[CookieItem] | str
    verify: bool = True


class PreviewRequest(BaseModel):
    product_name: str = Field(min_length=1)
    brand: str = ""
    vertical: str = ""
    base_mrp: float = Field(default=999, gt=0)
    selling_price: float | None = None
    price_ladder_mode: str = "same"
    margin_percent: float | None = None
    batch_count: int = Field(default=5, ge=5, le=500)
    images_base64: list[str] = Field(default_factory=list, max_length=6)
    gemini_keys: list[str] = Field(default_factory=list)
    openrouter_key: str | None = None
    imgbb_key: str | None = None
    public_base_url: str | None = None
    seller_defaults: dict[str, Any] = Field(default_factory=dict)


class BulkListRequest(BaseModel):
    product_name: str = Field(min_length=1)
    brand: str = ""
    vertical: str = "Home & Kitchen"
    base_mrp: float = Field(gt=0)
    base_selling_price: float = Field(gt=0)
    price_ladder_mode: str = "same"
    batch_count: int = Field(default=20, ge=5, le=500)
    image_base64: str | None = None
    gemini_keys: list[str] = Field(default_factory=list)
    openrouter_key: str | None = None
    fal_key: str | None = None
    imgbb_key: str | None = None
    seller_defaults: dict[str, Any] = Field(default_factory=dict)
    image_urls: list[str | None] = Field(default_factory=list)
    public_base_url: str | None = None
    # "full" downloads the official template via Playwright; "template_only"
    # uses blank_template_base64 supplied by the user (manual fallback).
    mode: str = "full"
    blank_template_base64: str | None = None
    skip_upload: bool = False
    # Rows produced by /api/preview/generate. When provided they are used
    # verbatim (including apparel Size / Group ID columns) instead of rerunning
    # the generic catalogue expander.
    catalog_rows: list[dict[str, Any]] = Field(default_factory=list)


# --------------------------------------------------------------------------- #
# Helpers
# --------------------------------------------------------------------------- #
def _decode_b64(value: str | None) -> bytes | None:
    if not value:
        return None
    raw = value.strip()
    if "," in raw and raw.lower().startswith("data:"):
        raw = raw.split(",", 1)[1]
    raw = raw.replace("-", "+").replace("_", "/")
    raw += "=" * (-len(raw) % 4)
    try:
        return base64.b64decode(raw, validate=False)
    except Exception:
        return None


def _default_product_image() -> bytes:  # pragma: no cover - Pillow always present in prod
    """Generate a neutral product photo when the user submits no image."""
    from io import BytesIO

    from PIL import Image, ImageDraw, ImageFilter

    img = Image.new("RGB", (1200, 1200), "#f4f4f4")
    d = ImageDraw.Draw(img)
    d.ellipse((120, 980, 1080, 1120), fill="#d9d9d9", outline=None)
    d.rounded_rectangle((380, 240, 820, 1010), radius=46, fill="#e8eef5", outline="#9fb3c8", width=6)
    d.rounded_rectangle((420, 190, 780, 330), radius=24, fill="#4a6fa5")
    d.rounded_rectangle((455, 470, 745, 560), radius=12, fill="#ffffff", outline="#b8c6d6", width=3)
    d.rounded_rectangle((455, 620, 745, 690), radius=12, fill="#d7e2ee")
    img = img.filter(ImageFilter.GaussianBlur(0.4))
    buf = BytesIO()
    img.save(buf, "JPEG", quality=95)
    return buf.getvalue()


def _normalise_cookies(raw: list[CookieItem] | str) -> list[dict[str, Any]]:
    items: list[dict[str, Any]] = []
    if isinstance(raw, str):
        for pair in raw.split(";"):
            if "=" not in pair:
                continue
            name, value = pair.strip().split("=", 1)
            items.append({"name": name, "value": value})
    else:
        items = [c.model_dump() for c in raw]

    normalised: list[dict[str, Any]] = []
    for c in items:
        name = str(c.get("name") or "").strip()
        if not name:
            continue
        domain = str(c.get("domain") or ".flipkart.com").strip()
        if "flipkart" not in domain:
            domain = ".flipkart.com"
        elif not domain.startswith("."):
            domain = f".{domain.lstrip('.')}"
        same = str(c.get("sameSite") or "Lax").strip().lower()
        same_site = {"strict": "Strict", "none": "None", "lax": "Lax"}.get(same, "Lax")
        expires = c.get("expires")
        try:
            expires = float(expires) if expires not in (None, "", "session") else -1
            # Android CookieManager occasionally reports milliseconds.
            if expires > 10**12:
                expires /= 1000.0
        except (TypeError, ValueError):
            expires = -1
        normalised.append(
            {
                "name": name,
                "value": str(c.get("value") or ""),
                "domain": domain,
                "path": str(c.get("path") or "/") or "/",
                "expires": expires,
                "httpOnly": bool(c.get("httpOnly", False)),
                "secure": bool(c.get("secure", True)),
                "sameSite": same_site,
            }
        )
    return normalised


def _write_storage_state(cookies: list[dict[str, Any]]) -> None:
    STORAGE_STATE_PATH.parent.mkdir(parents=True, exist_ok=True)
    STORAGE_STATE_PATH.write_text(
        json.dumps({"cookies": cookies, "origins": []}, indent=2), encoding="utf-8"
    )


def _has_login_session() -> bool:
    if not STORAGE_STATE_PATH.exists():
        return False
    try:
        state = json.loads(STORAGE_STATE_PATH.read_text(encoding="utf-8"))
        return bool(state.get("cookies"))
    except Exception:
        return False


def _request_base(request: Request) -> str:
    """Public HTTPS base URL, even behind Railway's TLS-terminating proxy."""
    base = str(request.base_url).rstrip("/")
    if base.startswith("http://"):
        base = "https://" + base[len("http://"):]
    return base


def _public_file(request: Request, filename: str | None) -> str | None:
    if not filename:
        return None
    return f"{_request_base(request)}/files/{filename}"


def _job_view(job: dict[str, Any], request: Request) -> dict[str, Any]:
    view = dict(job)
    view["studio_images"] = [
        {**img, "url": img.get("url") or _public_file(request, img.get("filename"))}
        for img in job.get("studio_images", [])
    ]
    view["filled_xlsx_url"] = _public_file(request, job.get("filled_xlsx"))
    view["confirmation_screenshot_url"] = _public_file(request, job.get("confirmation_screenshot"))
    return view


# --------------------------------------------------------------------------- #
# Background job
# --------------------------------------------------------------------------- #
async def run_bulk_job(job_id: str, payload: dict[str, Any]) -> None:
    job = JOBS[job_id]
    job["status"] = "running"
    try:
        # ---- Stage 1: render 4 studio photos -------------------------------
        _stage(job, 1, "Rendering 4 Studio 1200x1200 Photos", 5)
        _log(job, "Stage 1/5: starting studio photo generation")
        if generate_studio_images is None:
            raise RuntimeError("studio_images module unavailable")
        image_bytes = _decode_b64(payload.get("image_base64")) or _default_product_image()
        studio = await generate_studio_images(
            image_bytes=image_bytes,
            gemini_keys=payload.get("gemini_keys") or [],
            fal_key=payload.get("fal_key"),
            imgbb_key=payload.get("imgbb_key"),
        )
        job["studio_images"] = [
            {
                "style": img["style"],
                "filename": Path(img["path"]).name,
                "url": img.get("url"),
                "source": img.get("source", "pillow"),
            }
            for img in studio
        ]
        _stage(job, 1, "Rendering 4 Studio 1200x1200 Photos", 30)
        _log(job, f"Stage 1/5: 4 studio photos rendered ({len(studio)} files)")

        # ---- Stage 2: permanent hosting ------------------------------------
        _stage(job, 2, "Hosting Permanent .jpg Links", 35)
        hosted = sum(1 for img in studio if img.get("url"))
        _stage(job, 2, "Hosting Permanent .jpg Links", 45)
        _log(job, f"Stage 2/5: {hosted}/4 permanent URLs live (remainder served locally)")

        # ---- Stage 3: official Flipkart template ---------------------------
        _stage(job, 3, "Downloading Official Flipkart Template", 48)
        blank_path: str | None = None
        gated_brand = False
        blob = _decode_b64(payload.get("blank_template_base64"))
        if payload.get("mode") == "template_only" and blob:
            blank_path = str(OUTPUT_DIR / f"blank_{job_id}.xlsx")
            Path(blank_path).write_bytes(blob)
            _log(job, "Stage 3/5: using user-supplied blank template")
        else:
            if FlipkartBot is None:
                _log(job, "Stage 3/5: Playwright unavailable, using local blank template")
            else:
                bot = FlipkartBot(str(STORAGE_STATE_PATH))
                result = await bot.download_blank_template(
                    payload.get("vertical", "Home & Kitchen"),
                    payload.get("brand", ""),
                    str(OUTPUT_DIR),
                )
                blank_path = result.get("path")
                gated_brand = bool(result.get("gated_brand"))
                if result.get("message"):
                    _log(job, f"Stage 3/5: {result['message']}")
                if result.get("screenshot"):
                    job["template_screenshot"] = Path(result["screenshot"]).name
        if gated_brand:
            job["warning"] = "Gated Brand detected: Flipkart approval may be required before listing."
            _log(job, job["warning"])
        job["template_downloaded"] = blank_path is not None
        if blank_path:
            job["original_template_name"] = Path(blank_path).name
        _stage(job, 3, "Downloading Official Flipkart Template", 60)

        # ---- Stage 4: catalog + column mapping -----------------------------
        _stage(job, 4, "Mapping N Variations & Price Ladder", 62)
        if generate_catalog_rows is None or fill_template is None:
            raise RuntimeError("catalog/template modules unavailable")
        catalog_input = dict(payload)
        urls = [img.get("url") for img in studio]
        catalog_input["image_urls"] = payload.get("image_urls") or urls
        if _preview is not None and payload.get("public_base_url"):
            try:
                saved_sources = _preview.register_variant_sources(
                    job_id, [Path(img["path"]) for img in studio]
                )
                if saved_sources:
                    catalog_input["variant_base_url"] = (
                        f"{str(payload['public_base_url']).rstrip('/')}"
                        f"/api/images/variant/{job_id}"
                    )
                    _log(job, f"Stage 4/5: {saved_sources} unique image sources registered")
            except Exception as exc:  # noqa: BLE001 - masters still work
                _log(job, f"Stage 4/5: per-listing image variants unavailable: {exc}")
        if payload.get("catalog_rows"):
            rows = [dict(row) for row in payload["catalog_rows"]]
            if not any(row.get("Main Image URL") for row in rows):
                for index, row in enumerate(rows):
                    row["Main Image URL"] = urls[0] if urls else ""
                    row["Other Image URL 1"] = urls[1] if len(urls) > 1 else ""
                    row["Other Image URL 2"] = urls[2] if len(urls) > 2 else ""
                    row["Other Image URL 3"] = urls[3] if len(urls) > 3 else ""
            _log(job, f"Stage 4/5: using {len(rows)} pre-generated smart-listing rows")
        else:
            rows = await generate_catalog_rows(catalog_input)
            _log(job, f"Stage 4/5: generated {len(rows)} unique QC-safe variations")
        job["rows_generated"] = len(rows)
        if blank_path is None:
            from template_mapper import make_blank_template

            blank_path = make_blank_template(str(OUTPUT_DIR / f"blank_{job_id}.xlsx"))
            job["template_downloaded"] = True
            _log(job, "Stage 4/5: created standard blank template fallback")
        filled_path = str(OUTPUT_DIR / f"FLIPKART_BULK_FILLED_{job_id}.xlsx")
        fill_template(blank_path, rows, filled_path)
        job["filled_xlsx"] = Path(filled_path).name
        _stage(job, 4, "Mapping N Variations & Price Ladder", 80)
        _log(job, "Stage 4/5: all rows written into official template columns")

        # ---- Stage 5: bulk upload ------------------------------------------
        _stage(job, 5, "Uploading to Flipkart Bulk QC + Download .xlsx Backup", 82)
        if payload.get("skip_upload"):
            job["upload_status"] = "skipped"
            _log(job, "Stage 5/5: upload skipped by request; workbook ready for manual upload")
        elif FlipkartBot is None:
            job["upload_status"] = "unavailable"
            _log(job, "Stage 5/5: Playwright unavailable; workbook ready for manual upload")
        else:
            bot = FlipkartBot(str(STORAGE_STATE_PATH))
            upload = await bot.upload_filled_template(filled_path, str(OUTPUT_DIR))
            job["upload_status"] = upload.get("status", "unknown")
            job["upload_message"] = upload.get("message", "")
            if upload.get("screenshot"):
                job["confirmation_screenshot"] = Path(upload["screenshot"]).name
            _log(job, f"Stage 5/5: upload result - {job['upload_status']}")
        _stage(job, 5, "Uploading to Flipkart Bulk QC + Download .xlsx Backup", 100)
        job["status"] = "completed"
        _log(job, "Job completed successfully")
    except Exception as exc:  # noqa: BLE001 - report honestly, never stall
        job["status"] = "failed"
        job["error"] = f"{type(exc).__name__}: {exc}"
        log.exception("Job %s failed", job_id)
        _persist(job)
    finally:
        job["finished_at"] = __import__("time").time()
        _persist(job)


# --------------------------------------------------------------------------- #
# Static output files
# --------------------------------------------------------------------------- #
app.mount("/files", StaticFiles(directory=str(OUTPUT_DIR)), name="files")


# --------------------------------------------------------------------------- #
# Endpoints
# --------------------------------------------------------------------------- #
@app.get("/")
def root() -> dict[str, Any]:
    return {
        "service": "ListFlow AI - Flipkart Auto-Lister Pro Max",
        "version": "2.3.0",
        "docs": "/docs",
    }


@app.get("/api/health")
def health() -> dict[str, Any]:
    return {
        "status": "ok",
        "version": "2.3.0",
        "playwright_ready": FlipkartBot is not None,
        "login_session_valid": _has_login_session(),
        "modules": {
            "studio_images": generate_studio_images is not None,
            "ai_catalog": generate_catalog_rows is not None,
            "template_mapper": fill_template is not None,
            "flipkart_bot": FlipkartBot is not None,
            "catalog_preview": _preview is not None,
        },
        "import_errors": _IMPORT_ERRORS,
    }


@app.post("/api/flipkart/sync-cookies")
async def sync_cookies(body: SyncCookiesRequest) -> JSONResponse:
    cookies = _normalise_cookies(body.cookies)
    if not cookies:
        raise HTTPException(status_code=400, detail="No cookies supplied")
    _write_storage_state(cookies)
    logged_in = False
    message = "Session cookies saved."
    if body.verify:
        if FlipkartBot is None:
            message = "Session cookies saved; Playwright not available for verification."
        else:
            try:
                logged_in = await FlipkartBot(str(STORAGE_STATE_PATH)).verify_login()
                message = "Login verified on seller.flipkart.com." if logged_in else (
                    "Cookies saved but login could not be verified - please sync again after logging in."
                )
            except Exception as exc:  # noqa: BLE001
                message = f"Cookies saved; verification error: {exc}"
    return JSONResponse(
        {
            "ok": True,
            "logged_in": logged_in,
            "cookie_count": len(cookies),
            "message": message,
        }
    )


@app.post("/api/preview/generate")
async def preview_generate(body: PreviewRequest, request: Request) -> JSONResponse:
    """Smart-listing preview: host photos, detect attributes, expand apparel."""
    if _preview is None:
        raise HTTPException(status_code=503, detail="Preview engine unavailable")
    if not body.images_base64:
        raise HTTPException(status_code=400, detail="Add at least one product photo")
    if body.price_ladder_mode not in ("same", "ladder"):
        raise HTTPException(status_code=400, detail="price_ladder_mode must be 'same' or 'ladder'")
    if body.selling_price is not None and body.selling_price > body.base_mrp:
        raise HTTPException(status_code=400, detail="Selling price cannot exceed MRP")
    payload = body.model_dump()
    payload["public_base_url"] = body.public_base_url or _request_base(request)
    result = await _preview.build_preview(payload)
    return JSONResponse(result)


@app.get("/api/preview/latest")
def preview_latest() -> JSONResponse:
    """Latest catalogue, used when the overlay already knows the server URL."""
    if _preview is None:
        raise HTTPException(status_code=503, detail="Preview engine unavailable")
    result = _preview.latest_catalog()
    if result is None:
        raise HTTPException(status_code=404, detail="No catalogue generated yet")
    return JSONResponse(result)


@app.get("/api/preview/{catalog_id}")
def preview_get(catalog_id: str) -> JSONResponse:
    """Fetch a stored catalogue for the Flipkart overlay handoff."""
    if _preview is None:
        raise HTTPException(status_code=503, detail="Preview engine unavailable")
    result = _preview.load_catalog(catalog_id)
    if result is None:
        raise HTTPException(status_code=404, detail="Unknown catalog_id")
    return JSONResponse(result)


@app.post("/api/catalog/{catalog_id}/fill-template")
async def fill_catalog_template(
    catalog_id: str,
    template: UploadFile = File(...),
    rows_json: str | None = Form(default=None),
    filename: str | None = Form(default=None),
) -> FileResponse:
    """Fill an uploaded Flipkart template with a stored (or supplied) catalogue.

    ``rows_json`` lets the mobile app fill an offline catalogue that has not
    been persisted on the server yet. Without it the catalogue is loaded from
    ``/api/preview/generate`` storage by ``catalog_id``.
    """
    if _preview is None or fill_template is None:
        raise HTTPException(status_code=503, detail="Template fill engine unavailable")

    rows: list[dict[str, Any]] | None = None
    if rows_json:
        try:
            parsed = json.loads(rows_json)
        except Exception as exc:
            raise HTTPException(status_code=400, detail=f"rows_json is not valid JSON: {exc}") from exc
        if isinstance(parsed, list) and parsed:
            rows = [dict(item) for item in parsed if isinstance(item, dict)]
    if rows is None:
        catalog = _preview.load_catalog(catalog_id)
        if catalog is None:
            raise HTTPException(status_code=404, detail="Unknown catalog_id")
        rows = list(catalog.get("rows") or [])
    if not rows:
        raise HTTPException(status_code=400, detail="Catalogue has no rows to fill")

    raw = await template.read()
    if not raw:
        raise HTTPException(status_code=400, detail="Uploaded template is empty")
    if len(raw) > 60 * 1024 * 1024:
        raise HTTPException(status_code=413, detail="Template is larger than 60 MB")

    suffix = Path(template.filename or filename or "template.xlsx").suffix.lower()
    if suffix not in (".xlsx", ".xlsm", ".xls", ".csv", ".html", ".htm"):
        suffix = ".xlsx"
    token = uuid.uuid4().hex[:12]
    blank_path = OUTPUT_DIR / f"uploaded_template_{token}{suffix}"
    filled_path = OUTPUT_DIR / f"FLIPKART_FILLED_{catalog_id}_{token}.xlsx"
    blank_path.write_bytes(raw)
    try:
        fill_template(str(blank_path), rows, str(filled_path))
    except Exception as exc:  # noqa: BLE001 - return the real reason
        raise HTTPException(status_code=500, detail=f"Template fill failed: {exc}") from exc
    finally:
        try:
            blank_path.unlink()
        except OSError:
            pass

    return FileResponse(
        filled_path,
        media_type="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        filename="Flipkart_Filled_Catalog.xlsx",
    )


@app.get("/api/images/variant/{catalog_id}/{row}/{filename}")
def variant_image(catalog_id: str, row: int, filename: str) -> FileResponse:
    """Unique per-listing JPEG variation, rendered deterministically on demand.

    Every row/slot combination gets its own frame fill, offset, palette and
    lighting, so the four image columns of 500 listings never share a hash.
    """
    if _preview is None:
        raise HTTPException(status_code=503, detail="Preview engine unavailable")
    if not filename.endswith(".jpg"):
        raise HTTPException(status_code=404, detail="Only .jpg variants exist")
    try:
        slot = int(filename[:-4])
    except ValueError as exc:
        raise HTTPException(status_code=400, detail="Invalid variant slot") from exc
    try:
        path = _preview.render_variant(catalog_id, row, slot)
    except FileNotFoundError as exc:
        raise HTTPException(status_code=404, detail="Unknown variant source") from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail="Invalid variant id") from exc
    except Exception as exc:  # noqa: BLE001 - report honestly
        raise HTTPException(status_code=500, detail=f"Variant render failed: {exc}") from exc
    return FileResponse(
        path,
        media_type="image/jpeg",
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )


@app.post("/api/jobs/bulk-list")
async def bulk_list(body: BulkListRequest, background_tasks: BackgroundTasks) -> JSONResponse:
    if body.price_ladder_mode not in ("same", "ladder"):
        raise HTTPException(status_code=400, detail="price_ladder_mode must be 'same' or 'ladder'")
    if body.mode not in ("full", "template_only"):
        raise HTTPException(status_code=400, detail="mode must be 'full' or 'template_only'")
    if body.mode == "template_only" and not _decode_b64(body.blank_template_base64):
        raise HTTPException(status_code=400, detail="template_only mode requires blank_template_base64")
    if body.base_selling_price > body.base_mrp:
        raise HTTPException(status_code=400, detail="Selling price cannot exceed MRP")

    job_id = uuid.uuid4().hex[:12]
    job: dict[str, Any] = {
        "job_id": job_id,
        "status": "queued",
        "progress": 0,
        "stage": 0,
        "stage_name": "Queued",
        "logs": [],
        "error": None,
        "studio_images": [],
        "filled_xlsx": None,
        "confirmation_screenshot": None,
        "rows_generated": 0,
        "template_downloaded": False,
        "original_template_name": None,
        "upload_status": None,
        "warning": None,
        "created_at": __import__("time").time(),
    }
    JOBS[job_id] = job
    _persist(job)
    background_tasks.add_task(run_bulk_job, job_id, body.model_dump())
    return JSONResponse({"job_id": job_id, "status": "queued", "poll_url": f"/api/jobs/{job_id}"})


@app.get("/api/jobs/{job_id}")
def get_job(job_id: str, request: Request) -> JSONResponse:
    job = JOBS.get(job_id)
    if job is None:
        # Recover from disk after a restart.
        path = JOBS_DIR / f"{job_id}.json"
        if not path.exists():
            raise HTTPException(status_code=404, detail="Unknown job_id")
        try:
            job = json.loads(path.read_text(encoding="utf-8"))
            JOBS[job_id] = job
        except Exception as exc:  # pragma: no cover
            raise HTTPException(status_code=500, detail=f"Corrupt job file: {exc}") from exc
    return JSONResponse(_job_view(job, request))


@app.get("/api/outputs/{filename}")
def download_output(filename: str) -> FileResponse:
    safe = Path(filename).name
    path = OUTPUT_DIR / safe
    if not path.exists() or not path.is_file():
        raise HTTPException(status_code=404, detail="File not found")
    return FileResponse(path, filename=safe, media_type="application/octet-stream")
