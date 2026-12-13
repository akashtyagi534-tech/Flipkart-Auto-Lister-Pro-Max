"""Commercial studio-image generation for Flipkart Auto-Lister Pro Max.

This module turns a single seller-supplied product photo into four distinct,
marketplace-ready 1200x1200 JPEG images:

    01_studio_hero           isolated product, pure white background
    02_editorial_45deg       warm stone/wood pedestal, golden-hour rim light
    03_benefits_infographic  feature callout card with badges and typography
    04_lifestyle_scene       Indian home/vanity scene with bokeh depth of field

Generation uses a layered fallback chain so it never fails for a single style:

    1. Fal.ai Flux dev image-to-image (when ``fal_key`` is supplied)
    2. Google Gemini / Imagen image generation (round-robin over ``gemini_keys``)
    3. Deterministic local Pillow compositor (always available)

Every produced image is normalized through one shared helper and written to
``backend/data/outputs`` as an RGB JPEG.  The resulting files are then uploaded
to ImgBB, falling back to catbox.moe and uguu.se, so each result carries a
permanent public URL (or ``None`` when hosting is unavailable).

Nothing at import time touches the network or requires an API key.  All heavy
optional dependencies (``google.genai``) are imported lazily, and every external
call is wrapped in defensive error handling with bounded timeouts.
"""

from __future__ import annotations

import asyncio
import base64
import io
import itertools
import logging
import random
import uuid
from pathlib import Path
from typing import Any, Iterator

import httpx
from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageOps

__all__ = ["generate_studio_images"]

logger = logging.getLogger(__name__)

# --------------------------------------------------------------------------- #
# Constants
# --------------------------------------------------------------------------- #

_SIZE = 1200
_HTTP_TIMEOUT = httpx.Timeout(45.0)
_OUTPUT_DIR = Path(__file__).resolve().parent / "data" / "outputs"

try:  # Pillow >= 9.1
    _LANCZOS = Image.Resampling.LANCZOS
except AttributeError:  # pragma: no cover - older Pillow fallback
    _LANCZOS = Image.LANCZOS  # type: ignore[attr-defined]

# Prompt + strength per style.  Lower strength preserves the seller's product.
_STYLES: tuple[tuple[str, str, float], ...] = (
    (
        "01_studio_hero",
        (
            "Professional e-commerce main product photograph. Keep the exact same "
            "product, shape, colour and branding. Isolated product centered in frame, "
            "occupying roughly 82 percent of the image, pure #FFFFFF seamless white "
            "background, soft subtle grounded contact shadow beneath the item, even "
            "softbox lighting, sharp focus, no props, no text, no watermark, Flipkart "
            "catalogue compliant hero image."
        ),
        0.55,
    ),
    (
        "02_editorial_45deg",
        (
            "Luxury editorial product photography from a 45-degree three-quarter angle. "
            "Keep the exact same product. Place it on a warm textured stone and polished "
            "wood pedestal, gentle golden-hour rim lighting from the upper left, rich "
            "warm shadows, premium magazine art direction, realistic material texture, "
            "shallow depth of field, high-end commercial look, no text, no watermark."
        ),
        0.68,
    ),
    (
        "03_benefits_infographic",
        (
            "Clean modern commercial feature callout card. Keep the exact same product, "
            "shown crisply in the upper portion. Minimal light-grey studio backdrop, "
            "premium quality badge rectangles, neat rows of short benefit bullet points, "
            "net quantity and authenticity badges, crisp readable typography, balanced "
            "grid layout, sharp professional advertising graphic, no watermark."
        ),
        0.50,
    ),
    (
        "04_lifestyle_scene",
        (
            "Realistic Indian home vanity and daily-use lifestyle scene. Keep the exact "
            "same product, placed naturally on a bathroom or dressing vanity surface. "
            "Warm daylight from a window, soft natural shadows, tasteful domestic props, "
            "gentle depth-of-field bokeh in the background, authentic lived-in Indian "
            "household setting, premium commercial lifestyle photography, no text, no "
            "watermark."
        ),
        0.72,
    ),
)

_FONT_PATHS: tuple[str, ...] = (
    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/dejavu/DejaVuSans.ttf",
    "/usr/local/share/fonts/dejavu/DejaVuSans.ttf",
)


# --------------------------------------------------------------------------- #
# Small helpers
# --------------------------------------------------------------------------- #


def _load_font(size: int) -> ImageFont.FreeTypeFont | Any:
    """Load DejaVuSans when installed, otherwise Pillow's bundled bitmap font."""
    for path in _FONT_PATHS:
        try:
            return ImageFont.truetype(path, size=size)
        except Exception:  # font file absent / unreadable
            continue
    try:
        return ImageFont.load_default(size=size)
    except TypeError:  # older Pillow
        return ImageFont.load_default()


def _safe_load_product(image_bytes: bytes) -> Image.Image:
    """Decode the seller image; on failure synthesize a neutral product stand-in."""
    try:
        img = Image.open(io.BytesIO(image_bytes))
        img = ImageOps.exif_transpose(img)
        return img.convert("RGB")
    except Exception as exc:  # noqa: BLE001 - defensive by design
        logger.warning("Could not decode input image, using neutral stand-in: %s", exc)
        fallback = Image.new("RGB", (640, 640), (236, 236, 240))
        d = ImageDraw.Draw(fallback)
        d.rounded_rectangle((150, 150, 490, 490), radius=36, fill=(120, 136, 158))
        d.rounded_rectangle((190, 190, 450, 300), radius=18, fill=(232, 236, 244))
        return fallback


def _mime_for(image_bytes: bytes) -> str:
    if image_bytes[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    if image_bytes[:3] == b"\xff\xd8\xff":
        return "image/jpeg"
    if image_bytes[:4] == b"RIFF" and image_bytes[8:12] == b"WEBP":
        return "image/webp"
    return "image/jpeg"


def _fit(product: Image.Image, max_dim: int) -> Image.Image:
    """Return ``product`` as RGBA scaled so its longest side == ``max_dim``."""
    p = product.convert("RGBA")
    w, h = p.size
    scale = min(max_dim / max(w, 1), max_dim / max(h, 1))
    size = (max(1, int(w * scale)), max(1, int(h * scale)))
    return p.resize(size, _LANCZOS)


def _vertical_gradient(size: int, top: tuple[int, int, int], bottom: tuple[int, int, int]) -> Image.Image:
    """Build a smooth vertical RGB gradient without third-party dependencies."""
    grad = Image.new("RGB", (1, size))
    px = grad.load()
    for y in range(size):
        t = y / max(1, size - 1)
        px[0, y] = (
            int(top[0] + (bottom[0] - top[0]) * t),
            int(top[1] + (bottom[1] - top[1]) * t),
            int(top[2] + (bottom[2] - top[2]) * t),
        )
    return grad.resize((size, size), Image.NEAREST)


def _draw_centered_text(
    draw: ImageDraw.ImageDraw,
    text: str,
    cy: int,
    font: Any,
    fill: tuple[int, int, int],
    canvas_width: int,
) -> None:
    box = draw.textbbox((0, 0), text, font=font)
    tw, th = box[2] - box[0], box[3] - box[1]
    draw.text(((canvas_width - tw) // 2, cy - th // 2 - box[1]), text, font=font, fill=fill)


def _normalize_image(img: Image.Image, size: int = _SIZE) -> Image.Image:
    """EXIF-fix, convert to RGB, contain into an exact square with white padding."""
    img = ImageOps.exif_transpose(img)
    if img.mode != "RGB":
        img = img.convert("RGB")
    w, h = img.size
    if w < 1 or h < 1:
        return Image.new("RGB", (size, size), (255, 255, 255))
    scale = min(size / w, size / h)
    new_w = max(1, int(round(w * scale)))
    new_h = max(1, int(round(h * scale)))
    if (new_w, new_h) != (w, h):
        img = img.resize((new_w, new_h), _LANCZOS)
    canvas = Image.new("RGB", (size, size), (255, 255, 255))
    canvas.paste(img, ((size - new_w) // 2, (size - new_h) // 2))
    return canvas


def _save_image(img: Image.Image, style: str) -> str:
    """Persist a normalized image with a collision-proof name and return its path."""
    _OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    path = _OUTPUT_DIR / f"{style}_{uuid.uuid4().hex[:10]}.jpg"
    img.save(path, "JPEG", quality=95, optimize=True, subsampling=0)
    return str(path.resolve())


# --------------------------------------------------------------------------- #
# Deterministic Pillow renderers (always available)
# --------------------------------------------------------------------------- #


def _render_studio_hero(product: Image.Image) -> Image.Image:
    """Pure white catalogue hero with a soft elliptical contact shadow."""
    canvas = Image.new("RGBA", (_SIZE, _SIZE), (255, 255, 255, 255))
    p = _fit(product, int(_SIZE * 0.82))
    pw, ph = p.size

    shadow = Image.new("RGBA", (_SIZE, _SIZE), (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    cx = _SIZE // 2
    base_y = _SIZE // 2 + ph // 2
    rx = max(24, int(pw * 0.44))
    ry = max(10, int(ph * 0.055))
    sd.ellipse((cx - rx, base_y - ry, cx + rx, base_y + ry), fill=(20, 20, 25, 105))
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=24))
    canvas = Image.alpha_composite(canvas, shadow)

    canvas.alpha_composite(p, ((_SIZE - pw) // 2, (_SIZE - ph) // 2))
    return canvas.convert("RGB")


def _render_editorial(product: Image.Image) -> Image.Image:
    """Warm stone/wood pedestal with golden-hour rim light and a 3/4 tilt."""
    bg = _vertical_gradient(_SIZE, (240, 224, 201), (108, 78, 52)).convert("RGBA")
    try:
        noise = Image.effect_noise((_SIZE, _SIZE), 14).convert("RGB").convert("RGBA")
        bg = Image.alpha_composite(bg, Image.blend(
            Image.new("RGBA", (_SIZE, _SIZE), (0, 0, 0, 0)), noise, 0.07
        ))
    except Exception:  # effect_noise unavailable on some builds
        pass

    d = ImageDraw.Draw(bg)
    # Pedestal: top surface ellipse + front face.
    top_y = int(_SIZE * 0.74)
    d.rounded_rectangle((170, top_y, _SIZE - 170, _SIZE - 40), radius=26,
                        fill=(150, 112, 78, 255))
    d.ellipse((170, top_y - 62, _SIZE - 170, top_y + 62), fill=(206, 172, 131, 255))
    d.ellipse((205, top_y - 44, _SIZE - 205, top_y + 44), outline=(232, 205, 166, 255), width=4)

    # Golden rim glow behind the product.
    glow = Image.new("RGBA", (_SIZE, _SIZE), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((_SIZE // 2 - 300, 120, _SIZE // 2 + 340, 720), fill=(255, 198, 112, 150))
    glow = glow.filter(ImageFilter.GaussianBlur(radius=70))
    bg = Image.alpha_composite(bg, glow)

    p = product.convert("RGBA")
    try:
        p = p.rotate(-9, resample=_LANCZOS, expand=True)
    except Exception:
        pass
    p = _fit(p, int(_SIZE * 0.70))
    pw, ph = p.size
    px = (_SIZE - pw) // 2
    py = int(_SIZE * 0.60) - ph // 2

    contact = Image.new("RGBA", (_SIZE, _SIZE), (0, 0, 0, 0))
    cd = ImageDraw.Draw(contact)
    cd.ellipse((px + pw // 6, py + ph - 26, px + pw - pw // 6, py + ph + 26), fill=(40, 24, 12, 130))
    bg = Image.alpha_composite(bg, contact.filter(ImageFilter.GaussianBlur(radius=20)))

    # Warm golden-hour wash on the product itself.
    warm = Image.new("RGBA", p.size, (255, 196, 120, 26))
    p = Image.alpha_composite(p, warm)
    bg.alpha_composite(p, (px, py))
    return bg.convert("RGB")


def _render_infographic(product: Image.Image) -> Image.Image:
    """Commercial feature card with title, benefit rows and quality badges."""
    card = Image.new("RGB", (_SIZE, _SIZE), (248, 249, 251))
    d = ImageDraw.Draw(card)
    for y in range(0, _SIZE, 18):
        d.line((0, y, _SIZE, y), fill=(242, 244, 247), width=1)

    d.rounded_rectangle((56, 56, _SIZE - 56, _SIZE - 56), radius=34,
                        fill=(255, 255, 255), outline=(222, 226, 232), width=3)
    d.rectangle((56, 56, _SIZE - 56, 150), fill=(24, 42, 74))
    title_font = _load_font(46)
    _draw_centered_text(d, "PREMIUM QUALITY", 103, title_font, (255, 255, 255), _SIZE)

    p = _fit(product, 380)
    pw, ph = p.size
    card.paste(p, ((_SIZE - pw) // 2, 176), p)

    body = _load_font(25)
    small = _load_font(20)
    badge_font = _load_font(19)
    y = 176 + ph + 26
    bullets = (
        "Crafted for everyday excellence",
        "Trusted performance, lasting value",
        "Carefully sourced premium materials",
    )
    for line in bullets:
        d.ellipse((258, y + 6, 272, y + 20), fill=(27, 94, 168))
        d.text((290, y), line, font=body, fill=(44, 52, 64))
        y += 46

    badge_specs = (
        ("100% AUTHENTIC", (27, 94, 168)),
        ("NET QTY: 1 UNIT", (22, 128, 92)),
        ("TOP RATED", (182, 118, 22)),
    )
    total_w = 3 * 300 + 2 * 18
    bx = (_SIZE - total_w) // 2
    by = min(y + 16, _SIZE - 150)
    for text, colour in badge_specs:
        d.rounded_rectangle((bx, by, bx + 300, by + 54), radius=14, fill=colour)
        _draw_centered_text(d, text, by + 27, badge_font, (255, 255, 255), bx + 150)
        d.text((bx + 150 - (d.textbbox((0, 0), text, font=badge_font)[2]) // 2, by + 15),
               "", font=small, fill=(0, 0, 0))
        bx += 318
    return card


def _render_lifestyle(product: Image.Image) -> Image.Image:
    """Warm interior with defocused bokeh, a vanity plane and the product in context."""
    bg = _vertical_gradient(_SIZE, (247, 236, 224), (198, 174, 152)).convert("RGBA")
    bokeh = Image.new("RGBA", (_SIZE, _SIZE), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bokeh)
    rng = random.Random(20240517)
    colours = ((255, 226, 176, 120), (255, 255, 255, 95), (255, 205, 150, 105))
    for _ in range(55):
        x = rng.randint(-40, _SIZE + 40)
        y = rng.randint(0, int(_SIZE * 0.66))
        r = rng.randint(28, 125)
        bd.ellipse((x - r, y - r, x + r, y + r), fill=rng.choice(colours))
    bokeh = bokeh.filter(ImageFilter.GaussianBlur(radius=30))
    bg = Image.alpha_composite(bg, bokeh)

    d = ImageDraw.Draw(bg)
    plane_y = int(_SIZE * 0.71)
    d.polygon([(0, plane_y + 26), (_SIZE, plane_y - 10), (_SIZE, _SIZE), (0, _SIZE)],
              fill=(219, 199, 178, 255))
    d.line((0, plane_y + 26, _SIZE, plane_y - 10), fill=(236, 220, 202, 255), width=5)

    p = _fit(product, int(_SIZE * 0.62))
    pw, ph = p.size
    px = (_SIZE - pw) // 2
    py = plane_y - ph + int(ph * 0.18)

    contact = Image.new("RGBA", (_SIZE, _SIZE), (0, 0, 0, 0))
    cd = ImageDraw.Draw(contact)
    cd.ellipse((px + pw // 8, py + ph - 34, px + pw - pw // 8, py + ph + 30), fill=(52, 36, 24, 140))
    bg = Image.alpha_composite(bg, contact.filter(ImageFilter.GaussianBlur(radius=22)))
    bg.alpha_composite(p, (px, py))
    return bg.convert("RGB")


_RENDERERS = {
    "01_studio_hero": _render_studio_hero,
    "02_editorial_45deg": _render_editorial,
    "03_benefits_infographic": _render_infographic,
    "04_lifestyle_scene": _render_lifestyle,
}


def _render_generic(product: Image.Image, style: str) -> Image.Image:
    """Last-resort distinct canvas if a specific renderer raises unexpectedly."""
    tint = {
        "01_studio_hero": (255, 255, 255),
        "02_editorial_45deg": (196, 156, 110),
        "03_benefits_infographic": (238, 242, 248),
        "04_lifestyle_scene": (214, 190, 168),
    }.get(style, (240, 240, 242))
    canvas = Image.new("RGBA", (_SIZE, _SIZE), tint + (255,))
    p = _fit(product, int(_SIZE * 0.72))
    canvas.alpha_composite(p, ((_SIZE - p.width) // 2, (_SIZE - p.height) // 2))
    return canvas.convert("RGB")


def _render_pillow(style: str, product: Image.Image) -> Image.Image:
    try:
        return _RENDERERS[style](product)
    except Exception:  # noqa: BLE001 - keep the pipeline alive
        logger.exception("Pillow renderer failed for %s; using generic canvas", style)
        return _render_generic(product, style)


# --------------------------------------------------------------------------- #
# External generation backends
# --------------------------------------------------------------------------- #


def _extract_fal_url(data: Any) -> str | None:
    if not isinstance(data, dict):
        return None
    images = data.get("images")
    if isinstance(images, list) and images:
        first = images[0]
        if isinstance(first, dict):
            for key in ("url", "image_url"):
                if first.get(key):
                    return str(first[key])
            b64 = first.get("b64_json") or first.get("base64")
            if b64:
                return f"data:image/jpeg;base64,{b64}"
    return data.get("image_url")


async def _fal_generate(
    client: httpx.AsyncClient,
    fal_key: str,
    prompt: str,
    strength: float,
    image_bytes: bytes,
) -> Image.Image:
    data_url = f"data:{_mime_for(image_bytes)};base64,{base64.b64encode(image_bytes).decode('ascii')}"
    payload = {
        "image_url": data_url,
        "prompt": prompt,
        "strength": strength,
        "num_images": 1,
        "image_size": "square",
        "output_format": "jpeg",
    }
    headers = {"Authorization": f"Key {fal_key}", "Content-Type": "application/json"}
    resp = await client.post(
        "https://fal.run/fal-ai/flux/dev/image-to-image", headers=headers, json=payload
    )
    resp.raise_for_status()
    url = _extract_fal_url(resp.json())
    if not url:
        raise RuntimeError("Fal.ai response contained no image URL")
    if url.startswith("data:"):
        raw = base64.b64decode(url.split(",", 1)[1])
    else:
        dl = await client.get(url)
        dl.raise_for_status()
        raw = dl.content
    return Image.open(io.BytesIO(raw))


def _is_retryable(exc: BaseException) -> bool:
    code = getattr(exc, "status_code", None)
    if code in (429, 503):
        return True
    text = f"{type(exc).__name__}: {exc}".lower()
    for token in (
        "429", "503", "quota", "resource_exhausted", "resourceexhausted",
        "resource exhausted", "rate limit", "ratelimit", "too many requests",
        "unavailable", "overloaded",
    ):
        if token in text:
            return True
    return False


async def _gemini_generate(
    api_key: str,
    prompt: str,
    product: Image.Image,
    image_bytes: bytes,
) -> Image.Image:
    """Try gemini-2.5-flash-image, then imagen-3.0-generate-002, for one key."""
    from google import genai  # lazy: no import-time dependency
    from google.genai import types

    client = genai.Client(api_key=api_key)
    last_error: BaseException | None = None

    # Attempt 1: Gemini native image output.
    try:
        try:
            image_part: Any = types.Part.from_bytes(data=image_bytes, mime_type="image/jpeg")
        except Exception:  # older SDKs accept PIL images directly
            image_part = product
        response = await asyncio.wait_for(
            asyncio.to_thread(
                client.models.generate_content,
                model="gemini-2.5-flash-image",
                contents=[prompt, image_part],
                config=types.GenerateContentConfig(response_modalities=["TEXT", "IMAGE"]),
            ),
            timeout=60.0,
        )
        for candidate in getattr(response, "candidates", None) or []:
            content = getattr(candidate, "content", None)
            for part in getattr(content, "parts", None) or []:
                inline = getattr(part, "inline_data", None)
                blob = getattr(inline, "data", None) if inline is not None else None
                if blob:
                    return Image.open(io.BytesIO(blob))
    except Exception as exc:  # noqa: BLE001
        last_error = exc

    # Attempt 2: Imagen model.
    try:
        response = await asyncio.wait_for(
            asyncio.to_thread(
                client.models.generate_images,
                model="imagen-3.0-generate-002",
                prompt=prompt,
                config=types.GenerateImagesConfig(number_of_images=1, aspect_ratio="1:1"),
            ),
            timeout=60.0,
        )
        generated = getattr(response, "generated_images", None) or []
        if generated:
            image_obj = getattr(generated[0], "image", None)
            blob = getattr(image_obj, "image_bytes", None)
            if not blob and isinstance(image_obj, dict):
                blob = image_obj.get("image_bytes")
            if blob:
                return Image.open(io.BytesIO(blob))
    except Exception as exc:  # noqa: BLE001
        last_error = exc

    raise last_error or RuntimeError("Gemini returned no inline image data")


async def _generate_one(
    client: httpx.AsyncClient,
    style: str,
    prompt: str,
    strength: float,
    image_bytes: bytes,
    product: Image.Image,
    fal_key: str | None,
    key_cycle: Iterator[str] | None,
    gemini_attempts: int,
) -> tuple[Image.Image, str]:
    """Generate a single style, falling back one backend at a time."""
    if fal_key:
        try:
            image = await _fal_generate(client, fal_key, prompt, strength, image_bytes)
            logger.info("Generated %s via Fal.ai", style)
            return image, "fal"
        except Exception as exc:  # noqa: BLE001
            logger.warning("Fal.ai failed for %s: %s", style, exc)

    if key_cycle is not None:
        for _ in range(max(1, gemini_attempts)):
            api_key = next(key_cycle)
            try:
                image = await _gemini_generate(api_key, prompt, product, image_bytes)
                logger.info("Generated %s via Gemini", style)
                return image, "gemini"
            except Exception as exc:  # noqa: BLE001
                if _is_retryable(exc):
                    logger.warning("Gemini key exhausted/rate-limited for %s: %s", style, exc)
                    continue
                logger.warning("Gemini failed for %s: %s", style, exc)
                break

    logger.info("Using Pillow compositor for %s", style)
    return _render_pillow(style, product), "pillow"


# --------------------------------------------------------------------------- #
# Permanent hosting
# --------------------------------------------------------------------------- #


async def _upload_one(client: httpx.AsyncClient, path: str, imgbb_key: str | None) -> str | None:
    """Upload one JPEG to ImgBB, then catbox.moe, then uguu.se."""
    try:
        raw = Path(path).read_bytes()
    except Exception as exc:  # noqa: BLE001
        logger.warning("Cannot read %s for upload: %s", path, exc)
        return None
    filename = Path(path).name
    b64 = base64.b64encode(raw).decode("ascii")

    if imgbb_key:
        try:
            resp = await client.post(
                "https://api.imgbb.com/1/upload",
                data={"key": imgbb_key, "image": b64},
            )
            resp.raise_for_status()
            payload = resp.json()
            data = payload.get("data") or {}
            url = (
                (data.get("image") or {}).get("url")
                or data.get("url")
                or data.get("display_url")
                or payload.get("url")
            )
            if url:
                return str(url)
        except Exception as exc:  # noqa: BLE001
            logger.warning("ImgBB upload failed for %s: %s", filename, exc)

    try:
        resp = await client.post(
            "https://catbox.moe/user/api.php",
            data={"reqtype": "fileupload"},
            files={"fileToUpload": (filename, raw, "image/jpeg")},
        )
        resp.raise_for_status()
        url = resp.text.strip().strip('"')
        if url.startswith("https://") or url.startswith("http://"):
            return url
    except Exception as exc:  # noqa: BLE001
        logger.warning("catbox.moe upload failed for %s: %s", filename, exc)

    try:
        resp = await client.post(
            "https://uguu.se/upload.php",
            files={"files[]": (filename, raw, "image/jpeg")},
        )
        resp.raise_for_status()
        try:
            payload = resp.json()
            files = payload.get("files") or []
            if files and files[0].get("url"):
                return str(files[0]["url"])
        except Exception:  # plain-text response
            pass
        url = resp.text.strip().strip('"')
        if url.startswith("https://") or url.startswith("http://"):
            return url
    except Exception as exc:  # noqa: BLE001
        logger.warning("uguu.se upload failed for %s: %s", filename, exc)

    logger.warning("All hosting backends failed for %s", filename)
    return None


# --------------------------------------------------------------------------- #
# Public API
# --------------------------------------------------------------------------- #


async def generate_studio_images(
    image_bytes: bytes,
    gemini_keys: list[str] | None = None,
    fal_key: str | None = None,
    imgbb_key: str | None = None,
) -> list[dict]:
    """Create four normalized studio images from one product photo.

    Returns exactly four dictionaries (in the documented style order) with
    keys ``style``, ``path``, ``url``, ``width``, ``height`` and ``source``.
    The function is defensive: a failure in any single backend or style is
    logged and transparently replaced by the local Pillow compositor, and a
    failure of every upload host simply leaves ``url`` as ``None``.
    """
    keys = tuple(k for k in (gemini_keys or []) if k)
    key_cycle: Iterator[str] | None = itertools.cycle(keys) if keys else None
    gemini_attempts = max(1, len(keys) * 2)

    product = _safe_load_product(image_bytes)
    results: list[dict] = []

    async with httpx.AsyncClient(timeout=_HTTP_TIMEOUT, follow_redirects=True) as client:
        for style, prompt, strength in _STYLES:
            try:
                image, source = await _generate_one(
                    client, style, prompt, strength, image_bytes, product,
                    fal_key, key_cycle, gemini_attempts,
                )
            except Exception as exc:  # noqa: BLE001 - final safety net
                logger.exception("Unexpected generation error for %s: %s", style, exc)
                image, source = _render_pillow(style, product), "pillow"

            try:
                normalized = _normalize_image(image, _SIZE)
                path = _save_image(normalized, style)
            except Exception as exc:  # noqa: BLE001
                logger.exception("Normalization/save failed for %s: %s", style, exc)
                normalized = _normalize_image(_render_pillow(style, product), _SIZE)
                path = _save_image(normalized, style)

            results.append({
                "style": style,
                "path": path,
                "url": None,
                "width": _SIZE,
                "height": _SIZE,
                "source": source,
            })

        # Host all four images concurrently; one host failure never affects others.
        urls = await asyncio.gather(
            *(_upload_one(client, item["path"], imgbb_key) for item in results),
            return_exceptions=True,
        )
        for item, url in zip(results, urls):
            if isinstance(url, BaseException):
                logger.warning("Upload task raised for %s: %s", item["style"], url)
                continue
            item["url"] = url

    return results
