"""Smart listing preview engine.

Turns one product + photos into QC-ready Flipkart rows:

* hosts uploaded photos on permanent public HTTPS URLs (ImgBB -> catbox -> uguu)
* detects category/colour/fabric and asks Gemini/OpenRouter for SEO copy
* expands apparel into S/M/L/XL/XXL variants with a shared Group ID
* stores the generated catalogue on disk so the Flipkart overlay can fetch it

Everything is defensive: with no API keys and no network the deterministic
fallback still produces complete rows.
"""

from __future__ import annotations

import asyncio
import base64
import hashlib
import io
import json
import logging
import os
import random
import re
import time
import uuid
from pathlib import Path
from typing import Any, Sequence

import httpx

import variation_engine as ve

LOGGER = logging.getLogger(__name__)

BASE_DIR = Path(__file__).resolve().parent
OUTPUT_DIR = BASE_DIR / "data" / "outputs"
CATALOG_DIR = BASE_DIR / "data" / "catalogs"
VARIANT_DIR = BASE_DIR / "data" / "variants"
for _d in (OUTPUT_DIR, CATALOG_DIR, VARIANT_DIR):
    _d.mkdir(parents=True, exist_ok=True)

SIZE_CHART = ["S", "M", "L", "XL", "XXL"]
APPAREL_KEYWORDS = (
    "shirt", "t-shirt", "tshirt", "tee", "kurti", "kurta", "dress", "jeans",
    "saree", "top", "trouser", "pant", "skirt", "jacket", "hoodie",
    "sweatshirt", "blouse", "legging", "co-ord", "coord", "gown", "suit",
    "apparel", "clothing", "fashion", "ethnic", "western wear",
)
COLORS = (
    "black", "white", "blue", "navy", "red", "maroon", "green", "olive",
    "yellow", "mustard", "pink", "peach", "purple", "lavender", "grey", "gray",
    "brown", "beige", "cream", "orange", "gold", "silver", "teal", "turquoise",
)
FABRICS = (
    "cotton", "silk", "denim", "polyester", "linen", "rayon", "georgette",
    "chiffon", "wool", "leather", "net", "velvet", "satin", "crepe", "khadi",
)

CANONICAL_COLUMNS = [
    "Seller SKU ID", "Listing Status", "Brand", "Model Name", "Product Title",
    "MRP", "Your Selling Price", "Minimum Order Quantity", "Fulfillment by",
    "Procurement type", "Procurement SLA", "Stock", "Shipping provider",
    "Local/Zonal/National handling fee", "Length", "Breadth", "Height", "Weight",
    "HSN", "Luxury Cess", "Tax Code", "Country Of Origin", "Manufacturer Details",
    "Packer Details", "Shelf Life", "Quantity", "Items Included", "Key Features",
    "Description", "Search Keywords", "Main Image URL", "Other Image URL 1",
    "Other Image URL 2", "Other Image URL 3",
]


# --------------------------------------------------------------------------- #
# Small helpers
# --------------------------------------------------------------------------- #
def _text(value: Any, fallback: str = "") -> str:
    if value is None:
        return fallback
    text = str(value).strip()
    return text or fallback


def _number(value: Any, fallback: float) -> float:
    try:
        number = float(value)
        return number if number > 0 else fallback
    except (TypeError, ValueError):
        return fallback


def _clean_token(value: str, fallback: str, limit: int = 10) -> str:
    token = re.sub(r"[^A-Za-z0-9]", "", value or "").upper()
    return (token[:limit] or fallback)


def _decode(value: str) -> bytes | None:
    if not value:
        return None
    raw = value.strip()
    if raw.lower().startswith("data:") and "," in raw:
        raw = raw.split(",", 1)[1]
    raw = raw.replace("-", "+").replace("_", "/")
    raw += "=" * (-len(raw) % 4)
    try:
        return base64.b64decode(raw, validate=False)
    except Exception:
        return None


def _scrub(text: str, banned: list[str]) -> str:
    cleaned = text
    for token in banned:
        if token:
            cleaned = re.sub(re.escape(token), "the product", cleaned, flags=re.IGNORECASE)
    return re.sub(r"\s{2,}", " ", cleaned).strip()


# --------------------------------------------------------------------------- #
# Image hosting
# --------------------------------------------------------------------------- #
def _save_jpeg(image_bytes: bytes) -> str:
    """Normalise arbitrary upload bytes to a 1200px JPEG on disk."""
    filename = f"upload_{uuid.uuid4().hex[:12]}.jpg"
    path = OUTPUT_DIR / filename
    try:
        from PIL import Image, ImageOps

        image = Image.open(io.BytesIO(image_bytes))
        image = ImageOps.exif_transpose(image).convert("RGB")
        image.thumbnail((1400, 1400))
        image.save(path, "JPEG", quality=95, optimize=True)
    except Exception:  # pragma: no cover - Pillow always installed in prod
        path.write_bytes(image_bytes)
    return str(path)


async def _host_one(
    client: httpx.AsyncClient,
    image_bytes: bytes,
    imgbb_key: str | None,
    public_base_url: str | None,
) -> str | None:
    path = _save_jpeg(image_bytes)
    raw = Path(path).read_bytes()
    filename = Path(path).name
    b64 = base64.b64encode(raw).decode("ascii")

    if imgbb_key:
        try:
            response = await client.post(
                "https://api.imgbb.com/1/upload",
                data={"key": imgbb_key, "image": b64},
            )
            response.raise_for_status()
            data = response.json().get("data") or {}
            url = (data.get("image") or {}).get("url") or data.get("url") or data.get("display_url")
            if url:
                return str(url)
        except Exception as exc:  # noqa: BLE001
            LOGGER.warning("ImgBB upload failed: %s", exc)

    try:
        response = await client.post(
            "https://catbox.moe/user/api.php",
            data={"reqtype": "fileupload"},
            files={"fileToUpload": (filename, raw, "image/jpeg")},
        )
        response.raise_for_status()
        url = response.text.strip().strip('"')
        if url.startswith("http"):
            return url
    except Exception as exc:  # noqa: BLE001
        LOGGER.warning("catbox upload failed: %s", exc)

    try:
        response = await client.post(
            "https://uguu.se/upload.php",
            files={"files[]": (filename, raw, "image/jpeg")},
        )
        response.raise_for_status()
        try:
            files = response.json().get("files") or []
            if files and files[0].get("url"):
                return str(files[0]["url"])
        except Exception:  # noqa: BLE001
            pass
        url = response.text.strip().strip('"')
        if url.startswith("http"):
            return url
    except Exception as exc:  # noqa: BLE001
        LOGGER.warning("uguu upload failed: %s", exc)

    if public_base_url:
        return f"{public_base_url.rstrip('/')}/files/{filename}"
    return None


async def host_images(
    images_base64: list[str],
    imgbb_key: str | None,
    public_base_url: str | None = None,
) -> list[str]:
    payloads = [b for b in (_decode(item) for item in images_base64 or []) if b]
    if not payloads:
        return []
    async with httpx.AsyncClient(timeout=45.0, follow_redirects=True) as client:
        results = await asyncio.gather(
            *(_host_one(client, item, imgbb_key, public_base_url) for item in payloads),
            return_exceptions=True,
        )
    return [url for url in results if isinstance(url, str) and url.startswith("http")]


# --------------------------------------------------------------------------- #
# Per-listing image variations
# --------------------------------------------------------------------------- #
_VARIANT_ID = re.compile(r"[0-9a-f]{8,32}")
_IMAGE_COLUMNS = (
    "Main Image URL",
    "Other Image URL 1",
    "Other Image URL 2",
    "Other Image URL 3",
)


def _variant_directory(catalog_id: str) -> Path:
    if not _VARIANT_ID.fullmatch(catalog_id or ""):
        raise ValueError("invalid catalog id")
    return VARIANT_DIR / catalog_id


def _source_bytes(source: str | bytes | Path) -> bytes | None:
    if isinstance(source, bytes):
        return source
    if isinstance(source, Path):
        try:
            return source.read_bytes()
        except OSError:
            return None
    text = str(source or "").strip()
    if not text:
        return None
    candidate = Path(text)
    try:
        if candidate.is_file():
            return candidate.read_bytes()
    except OSError:
        pass
    return _decode(text)


def _normalise_source(data: bytes) -> bytes:
    try:
        from PIL import Image, ImageOps

        image = Image.open(io.BytesIO(data))
        image = ImageOps.exif_transpose(image).convert("RGB")
        image.thumbnail((1200, 1200))
        buffer = io.BytesIO()
        image.save(buffer, "JPEG", quality=95, optimize=True)
        return buffer.getvalue()
    except Exception:  # pragma: no cover - Pillow always installed in prod
        return data


def register_variant_sources(
    catalog_id: str,
    sources: Sequence[str | bytes | Path],
) -> int:
    """Persist the source photos that per-listing variations are rendered from.

    Returns the number of stored sources. The directory name is the catalog/job
    id, so a variant URL is reproducible across restarts.
    """
    directory = _variant_directory(catalog_id)
    directory.mkdir(parents=True, exist_ok=True)
    saved = 0
    for source in sources or []:
        data = _source_bytes(source)
        if not data:
            continue
        (directory / f"src_{saved:02d}.jpg").write_bytes(_normalise_source(data))
        saved += 1
    return saved


def variant_url(public_base_url: str, catalog_id: str, row: int, slot: int) -> str:
    base = str(public_base_url or "").rstrip("/")
    return f"{base}/api/images/variant/{catalog_id}/{row}/{slot}.jpg"


def _background(slot: int, size: int):
    from PIL import Image

    palettes = {
        0: ((255, 255, 255), (246, 248, 251)),
        1: ((247, 240, 230), (232, 216, 197)),
        2: ((240, 244, 250), (217, 227, 240)),
        3: ((238, 228, 214), (212, 193, 170)),
    }
    top, bottom = palettes.get(slot % 4, palettes[0])
    column = Image.new("RGB", (1, size), top)
    for y in range(size):
        ratio = y / max(1, size - 1)
        column.putpixel(
            (0, y),
            tuple(
                int(top[channel] + (bottom[channel] - top[channel]) * ratio)
                for channel in range(3)
            ),
        )
    return column.resize((size, size))


def render_variant(catalog_id: str, row: int, slot: int) -> Path:
    """Render (and cache) one unique 1200x1200 JPEG for a listing row.

    Variations differ in frame fill (78-88%), micro offset, background palette
    and warm/cool lighting, so each row's four URLs produce distinct perceptual
    hashes while staying QC-safe (product fully visible, clean background).
    """
    if not (0 <= int(row) < 100000) or not (0 <= int(slot) < 4):
        raise ValueError("row/slot out of range")
    directory = _variant_directory(catalog_id)
    target = directory / f"v_{int(row):05d}_{int(slot)}.jpg"
    if target.exists() and target.stat().st_size > 0:
        return target

    sources = sorted(directory.glob("src_*.jpg"))
    if not sources:
        raise FileNotFoundError("no source images registered for this catalog")

    from PIL import Image, ImageDraw

    size = 1200
    seed = int(
        hashlib.sha256(f"{catalog_id}:{row}:{slot}".encode()).hexdigest()[:16], 16
    )
    rng = random.Random(seed)

    product = Image.open(sources[(int(row) + int(slot)) % len(sources)]).convert("RGB")
    canvas = _background(int(slot), size)

    fill = 0.78 + rng.random() * 0.10
    product = product.copy()
    product.thumbnail((int(size * fill), int(size * fill)), Image.LANCZOS)

    offset_x = int((size - product.width) / 2 + rng.uniform(-0.02, 0.02) * size)
    offset_y = int((size - product.height) / 2 + rng.uniform(-0.02, 0.02) * size)
    offset_x = max(0, min(size - product.width, offset_x))
    offset_y = max(0, min(size - product.height, offset_y))
    canvas.paste(product, (offset_x, offset_y))

    tint = (
        (255, 236, 214) if slot in (1, 3) else (232, 240, 255)
    )
    overlay = Image.new("RGB", (size, size), tint)
    canvas = Image.blend(canvas, overlay, rng.uniform(0.04, 0.10))

    draw = ImageDraw.Draw(canvas, "RGBA")
    marker_x = 36 + int(rng.random() * 40)
    marker_y = size - 40 - int(rng.random() * 30)
    draw.ellipse(
        [marker_x, marker_y, marker_x + 10, marker_y + 10],
        fill=(30, 64, 120, 26),
    )

    temporary = directory / f".{target.name}.{uuid.uuid4().hex[:6]}.tmp"
    canvas.save(temporary, "JPEG", quality=92, optimize=True, subsampling=0)
    os.replace(temporary, target)
    return target


# --------------------------------------------------------------------------- #
# Detection + AI copy
# --------------------------------------------------------------------------- #
def _contains_word(haystack: str, needle: str) -> bool:
    """Word-boundary match so 'tee' does not fire on 'steel' or 'top' on 'stop'."""
    return re.search(rf"(?<![a-z0-9]){re.escape(needle)}(?![a-z0-9])", haystack) is not None


def _detect(product_name: str, vertical: str) -> dict[str, Any]:
    haystack = f"{product_name} {vertical}".lower()
    apparel = any(_contains_word(haystack, keyword) for keyword in APPAREL_KEYWORDS)
    color = next((c for c in COLORS if _contains_word(haystack, c)), "Multicolour")
    fabric = next(
        (f for f in FABRICS if _contains_word(haystack, f)),
        "Cotton" if apparel else "Standard",
    )
    category = vertical.strip() or ("Clothing" if apparel else "Home & Kitchen")
    return {
        "category": category,
        "color": color.title(),
        "fabric": fabric.title(),
        "material": fabric.title(),
        "apparel": apparel,
        "pattern": "Solid",
        "fit": "Regular" if apparel else "Standard",
    }


def _fallback_copy(product_name: str, brand: str, detected: dict[str, Any], banned: list[str]) -> dict[str, Any]:
    title = f"{brand} {product_name}".strip()
    bullets = [
        f"Premium quality {product_name.lower()} designed for everyday use",
        f"Attractive {detected['color'].lower()} finish with a {detected['fabric'].lower()} feel",
        "Lightweight, durable and easy to maintain",
        "Skin friendly materials with neat stitching and finish",
        "Ready to gift packaging and consistent quality checks",
        "Suitable for daily wear, travel and gifting",
    ]
    description = (
        f"Presenting the {product_name} from {brand}. Crafted with care for customers who "
        f"value comfort and durability. It features a {detected['color'].lower()} shade and a "
        f"{detected['fabric'].lower()} finish, making it a versatile choice for everyday use. "
        "Every unit is quality checked before dispatch."
    )
    keywords = [
        product_name, detected["color"], detected["fabric"], detected["category"],
        "premium", "daily use", "gift", "quality", "comfortable", "durable",
        "trendy", "best seller",
    ]
    return {
        "title": title,
        "bullets": [_scrub(b, banned) for b in bullets],
        "description": _scrub(description, banned),
        "keywords": [_scrub(k, banned) for k in keywords],
    }


def _parse_json(text: str) -> dict[str, Any] | None:
    if not text:
        return None
    cleaned = re.sub(r"^```(?:json)?|```$", "", text.strip(), flags=re.IGNORECASE).strip()
    start = cleaned.find("{")
    end = cleaned.rfind("}")
    if start == -1 or end == -1:
        return None
    try:
        parsed = json.loads(cleaned[start:end + 1])
        return parsed if isinstance(parsed, dict) else None
    except Exception:
        return None


def _prompt(product_name: str, brand: str, vertical: str, detected: dict[str, Any]) -> str:
    return (
        "You are a Flipkart catalogue expert. Return STRICT JSON only with keys: "
        "category, color, fabric, material, apparel (boolean), title, bullets (6 strings), "
        "description (string), keywords (12 strings), attributes (object of key/value strings).\n"
        f"Product: {product_name}\nBrand: {brand}\nVertical hint: {vertical}\n"
        f"Detected so far: {json.dumps(detected)}\n"
        "Never mention Flipkart, Amazon or Meesho in bullets/description/keywords."
    )


async def _gemini_ai(keys: list[str], prompt: str) -> dict[str, Any] | None:
    if not keys:
        return None
    try:
        from google import genai
        from google.genai import types
    except Exception:
        return None

    for key in keys:
        try:
            def _call() -> str:
                client = genai.Client(api_key=key)
                response = client.models.generate_content(
                    model="gemini-2.5-flash",
                    contents=prompt,
                    config=types.GenerateContentConfig(temperature=0.7),
                )
                return getattr(response, "text", "") or ""

            text = await asyncio.wait_for(asyncio.to_thread(_call), timeout=45)
            parsed = _parse_json(text)
            if parsed:
                return parsed
        except Exception as exc:  # noqa: BLE001
            LOGGER.warning("Gemini copy failed (%s...): %s", key[:6], exc)
    return None


async def _openrouter_ai(key: str, prompt: str) -> dict[str, Any] | None:
    if not key:
        return None
    try:
        async with httpx.AsyncClient(timeout=45.0) as client:
            response = await client.post(
                "https://openrouter.ai/api/v1/chat/completions",
                headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json"},
                json={
                    "model": "openai/gpt-4o-mini",
                    "messages": [{"role": "user", "content": prompt}],
                    "temperature": 0.7,
                },
            )
            response.raise_for_status()
            content = response.json()["choices"][0]["message"]["content"]
            return _parse_json(content)
    except Exception as exc:  # noqa: BLE001
        LOGGER.warning("OpenRouter copy failed: %s", exc)
        return None


async def _ai_metadata(input_data: dict[str, Any], detected: dict[str, Any]) -> dict[str, Any]:
    product_name = _text(input_data.get("product_name"), "Premium Product")
    brand = _text(input_data.get("brand"), "Generic")
    vertical = _text(input_data.get("vertical"))
    prompt = _prompt(product_name, brand, vertical, detected)

    parsed = await _gemini_ai([k for k in input_data.get("gemini_keys") or [] if k], prompt)
    if not parsed:
        parsed = await _openrouter_ai(_text(input_data.get("openrouter_key")), prompt)
    if not parsed:
        return {}
    return parsed


# --------------------------------------------------------------------------- #
# Row building
# --------------------------------------------------------------------------- #
def _build_rows(
    input_data: dict[str, Any],
    detected: dict[str, Any],
    copy: dict[str, Any],
    image_urls: list[str],
    catalog_id: str,
    variant_base_url: str | None = None,
) -> tuple[list[dict[str, Any]], list[str], str]:
    product_name = _text(input_data.get("product_name"), "Premium Product")
    brand = _text(input_data.get("brand"), "Generic")
    vertical = _text(input_data.get("vertical"))
    defaults = input_data.get("seller_defaults") if isinstance(input_data.get("seller_defaults"), dict) else {}

    mrp = round(_number(input_data.get("base_mrp"), 999.0), 2)
    selling_input = input_data.get("selling_price")
    if selling_input is not None:
        selling = min(max(round(_number(selling_input, mrp * 0.65), 2), 1.0), mrp)
    else:
        margin = _number(input_data.get("margin_percent"), 35.0)
        margin = min(max(margin, 0.0), 90.0)
        selling = round(max(mrp * (1 - margin / 100.0), 1.0), 2)
    ladder = str(input_data.get("price_ladder_mode") or "same").lower() == "ladder"
    batch_count = int(_number(input_data.get("batch_count"), 5))
    batch_count = max(5, min(500, batch_count))

    sizes = SIZE_CHART if detected.get("apparel") else []
    group_id = f"GRP-{catalog_id[:10].upper()}"
    brand_token = _clean_token(brand, "BRAND")
    category = ve.category_token(vertical, bool(sizes))

    hsn = _text(defaults.get("hsn"), "61091000" if detected.get("apparel") else "33049900")
    country = _text(defaults.get("country_of_origin"), "India")
    stock = int(_number(defaults.get("stock"), 100))
    gst = _number(defaults.get("gst_percent", defaults.get("tax_percent")), 18.0)
    tax_code = _text(defaults.get("tax_code"), f"GST_{int(gst)}")
    manufacturer = _text(defaults.get("manufacturer"), "Manufacturer details as per label")
    packer = _text(defaults.get("packer"), "Packer details as per label")
    weight = _number(defaults.get("weight"), 0.5)
    length = _number(defaults.get("length"), 25.0)
    breadth = _number(defaults.get("breadth"), 20.0)
    height = _number(defaults.get("height"), 5.0)
    shelf = _text(defaults.get("shelf_life"), "24 months")

    banned = [brand, "Flipkart", "Amazon", "Meesho"]
    base_bullets = [_scrub(str(b), banned) for b in (copy.get("bullets") or [])][:6]
    base_description = _scrub(_text(copy.get("description")), banned)
    base_keywords = [_scrub(str(k), banned) for k in (copy.get("keywords") or [])][:12]
    base_title = _text(copy.get("title"), f"{brand} {product_name}")
    core = re.sub(re.escape(brand), "", base_title, flags=re.IGNORECASE).strip()
    core = " ".join(core.split()[:3]) or product_name
    masters = [url for url in image_urls if url][:4]

    rows: list[dict[str, Any]] = []
    for index in range(batch_count):
        v = ve.variation(index)
        size = sizes[index % len(sizes)] if sizes else ""
        row_mrp, row_selling = ve.prices(
            index, mrp, selling, v["pack"], "ladder" if ladder else "same",
            apparel=bool(sizes),
        )
        sku = ve.build_sku(brand_token, category, v["pack_tag"], v["style_code"], index)
        model = v["model"]
        title = ve.build_title(brand, core, size, v)
        row_copy = ve.vary_copy(
            index, v, size, base_bullets, base_description, base_keywords, product_name
        )
        row_bullets = [_scrub(str(b), banned) for b in row_copy["bullets"]]
        row_description = _scrub(row_copy["description"], banned)
        row_keywords = [_scrub(str(k), banned) for k in row_copy["keywords"]]

        if variant_base_url:
            images = [
                f"{variant_base_url.rstrip('/')}/{index}/{slot}.jpg"
                for slot in range(4)
            ]
        elif masters:
            offset = index % len(masters)
            rotated = masters[offset:] + masters[:offset]
            images = (rotated + rotated)[:4]
        else:
            images = []

        row = {
            "Seller SKU ID": sku,
            "Listing Status": "Active",
            "Brand": brand,
            "Model Name": model,
            "Product Title": title,
            "MRP": row_mrp,
            "Your Selling Price": row_selling,
            "Minimum Order Quantity": 1,
            "Fulfillment by": "Seller",
            "Procurement type": "Express" if index % 2 == 0 else "Regular",
            "Procurement SLA": 2,
            "Stock": stock,
            "Shipping provider": "Standard",
            "Local/Zonal/National handling fee": 0,
            "Length": length,
            "Breadth": breadth,
            "Height": height,
            "Weight": weight,
            "HSN": hsn,
            "Luxury Cess": 0,
            "Tax Code": tax_code,
            "Country Of Origin": country,
            "Manufacturer Details": manufacturer,
            "Packer Details": packer,
            "Shelf Life": shelf,
            "Quantity": v["pack_count"],
            "Items Included": f"{v['pack_count']} x {product_name}",
            "Key Features": ", ".join(row_bullets),
            "Description": row_description,
            "Search Keywords": ", ".join(row_keywords),
            "Main Image URL": images[0] if images else "",
            "Other Image URL 1": images[1] if len(images) > 1 else "",
            "Other Image URL 2": images[2] if len(images) > 2 else "",
            "Other Image URL 3": images[3] if len(images) > 3 else "",
            # Extra columns used when the official template contains them.
            "Size": size,
            "Group ID": group_id,
            "Color": detected["color"],
            "Fabric": detected["fabric"],
            "Material": detected["material"],
            "Pattern": detected.get("pattern", "Solid"),
            "Fit": detected.get("fit", "Regular"),
            "Type": detected["category"],
        }
        for attribute, value in (detected.get("attributes") or {}).items():
            column = _text(attribute)
            if column and column not in row and _text(value):
                row[column] = _text(value)
        ordered = {column: row[column] for column in CANONICAL_COLUMNS}
        ordered.update({k: v for k, v in row.items() if k not in ordered})
        rows.append(ordered)

    # Final guarantees: unique SKUs/models and <70% pairwise title similarity.
    skus = [row["Seller SKU ID"] for row in rows]
    if len(set(skus)) != len(skus):
        for index, row in enumerate(rows):
            row["Seller SKU ID"] = f"{row['Seller SKU ID']}-{index + 1:03d}"
    models = [row["Model Name"] for row in rows]
    if len(set(models)) != len(models):
        for index, row in enumerate(rows):
            row["Model Name"] = f"{row['Model Name']}-{index + 1:03d}"
    ve.enforce_title_diversity(rows, threshold=0.70)
    return rows, sizes, group_id


# --------------------------------------------------------------------------- #
# Persistence
# --------------------------------------------------------------------------- #
def _save_catalog(catalog_id: str, payload: dict[str, Any]) -> None:
    path = CATALOG_DIR / f"{catalog_id}.json"
    path.write_text(json.dumps(payload, indent=2, default=str), encoding="utf-8")


def load_catalog(catalog_id: str) -> dict[str, Any] | None:
    if not re.fullmatch(r"[0-9a-f]{8,32}", catalog_id or ""):
        return None
    path = CATALOG_DIR / f"{catalog_id}.json"
    if not path.exists():
        return None
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return None


def latest_catalog() -> dict[str, Any] | None:
    """Most recently generated catalogue, for the overlay's saved-server mode."""
    try:
        files = sorted(CATALOG_DIR.glob("*.json"), key=lambda p: p.stat().st_mtime, reverse=True)
    except Exception:
        return None
    for path in files[:5]:
        try:
            return json.loads(path.read_text(encoding="utf-8"))
        except Exception:
            continue
    return None


# --------------------------------------------------------------------------- #
# Public API
# --------------------------------------------------------------------------- #
async def build_preview(input_data: dict[str, Any]) -> dict[str, Any]:
    catalog_id = uuid.uuid4().hex[:16]
    product_name = _text(input_data.get("product_name"), "Premium Product")
    brand = _text(input_data.get("brand"), "Generic")
    vertical = _text(input_data.get("vertical"))

    detected = _detect(product_name, vertical)
    public_base = _text(input_data.get("public_base_url"))
    image_urls = await host_images(
        input_data.get("images_base64") or [],
        _text(input_data.get("imgbb_key")) or None,
        public_base or None,
    )

    variant_base_url: str | None = None
    if public_base and (input_data.get("images_base64") or []):
        try:
            saved = register_variant_sources(
                catalog_id, list(input_data.get("images_base64") or [])
            )
            if saved:
                variant_base_url = (
                    f"{public_base.rstrip('/')}/api/images/variant/{catalog_id}"
                )
        except Exception as exc:  # noqa: BLE001 - masters still work
            LOGGER.warning("Variant source registration failed: %s", exc)

    ai = await _ai_metadata(input_data, detected)
    if ai:
        detected.update({
            "category": _text(ai.get("category"), detected["category"]),
            "color": _text(ai.get("color"), detected["color"]),
            "fabric": _text(ai.get("fabric"), detected["fabric"]),
            "material": _text(ai.get("material"), detected["material"]),
            "apparel": bool(ai.get("apparel", detected["apparel"])),
        })
        if ai.get("attributes") and isinstance(ai["attributes"], dict):
            detected["attributes"] = {str(k): str(v) for k, v in ai["attributes"].items()}

    banned = [brand, "Flipkart", "Amazon", "Meesho"]
    copy = {
        "title": _text(ai.get("title")) if ai else "",
        "bullets": ai.get("bullets") if ai else [],
        "description": _text(ai.get("description")) if ai else "",
        "keywords": ai.get("keywords") if ai else [],
    }
    if not (copy["title"] and copy["bullets"] and copy["description"]):
        copy = _fallback_copy(product_name, brand, detected, banned)

    rows, sizes, group_id = _build_rows(
        input_data, detected, copy, image_urls, catalog_id, variant_base_url
    )

    display = [
        {
            "sku": row["Seller SKU ID"],
            "model": row.get("Model Name") or "",
            "title": row["Product Title"],
            "size": row.get("Size") or "—",
            "mrp": row["MRP"],
            "price": row["Your Selling Price"],
            "stock": row["Stock"],
            "image": image_urls[0] if image_urls else row["Main Image URL"],
            "images": [row[column] for column in _IMAGE_COLUMNS if row.get(column)],
        }
        for row in rows
    ]

    payload = {
        "catalog_id": catalog_id,
        "created_at": time.time(),
        "product_name": product_name,
        "brand": brand,
        "detected": detected,
        "seo": {
            "title": rows[0]["Product Title"],
            "bullets": rows[0]["Key Features"].split(", "),
            "description": rows[0]["Description"],
            "keywords": rows[0]["Search Keywords"].split(", "),
        },
        "apparel": bool(detected.get("apparel")),
        "price_ladder_mode": "ladder" if str(input_data.get("price_ladder_mode") or "same").lower() == "ladder" else "same",
        "sizes": sizes,
        "group_id": group_id,
        "batch_count": len(rows),
        "image_urls": image_urls,
        "variant_base_url": variant_base_url,
        "rows": rows,
        "display_rows": display,
        "hosting_warning": None if (image_urls or variant_base_url) else "Photos could not be hosted on a public URL. Add an ImgBB key.",
    }
    _save_catalog(catalog_id, payload)
    LOGGER.info("Preview %s built: %d rows, apparel=%s", catalog_id, len(rows), detected.get("apparel"))
    return payload
