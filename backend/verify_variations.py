"""End-to-end uniqueness verification for the 5-500 row engines.

Run from the repo root:

    python backend/verify_variations.py

Asserts 500 unique SKUs, titles, model names, bullets, descriptions, keywords
and per-listing image URLs for both catalogue engines, plus <70% pairwise title
similarity. When Pillow is available it also renders image variants and checks
their perceptual hashes differ.
"""

from __future__ import annotations

import asyncio
import shutil
import sys
from pathlib import Path

BACKEND = Path(__file__).resolve().parent
sys.path.insert(0, str(BACKEND))

import ai_catalog  # noqa: E402
import catalog_preview  # noqa: E402
from variation_engine import title_overlap  # noqa: E402

FIELDS = (
    "Seller SKU ID",
    "Model Name",
    "Product Title",
    "Key Features",
    "Description",
    "Search Keywords",
)
IMAGE_COLUMNS = (
    "Main Image URL",
    "Other Image URL 1",
    "Other Image URL 2",
    "Other Image URL 3",
)


def assert_unique(label: str, rows: list[dict]) -> None:
    assert len(rows) == 500, f"{label}: expected 500 rows, got {len(rows)}"
    for field in FIELDS:
        values = [str(row.get(field) or "") for row in rows]
        assert all(values), f"{label}: empty {field}"
        assert len(set(values)) == len(values), (
            f"{label}: {len(values) - len(set(values))} duplicate {field}"
        )
    for column in IMAGE_COLUMNS:
        values = [str(row.get(column) or "") for row in rows]
        assert all(value.endswith(".jpg") for value in values), (
            f"{label}: blank/non-jpg {column}"
        )
        assert len(set(values)) == len(values), f"{label}: duplicate {column}"
    for row in rows:
        assert float(row["Your Selling Price"]) <= float(row["MRP"]), (
            f"{label}: selling price above MRP"
        )


def worst_overlap(rows: list[dict]) -> float:
    titles = [str(row["Product Title"]) for row in rows]
    worst = 0.0
    for index, current in enumerate(titles):
        for previous in titles[:index]:
            worst = max(worst, title_overlap(current, previous))
    return worst


def dhash(path: Path) -> int:
    from PIL import Image

    image = Image.open(path).convert("L").resize((9, 8))
    pixels = list(image.getdata())
    bits = 0
    for row in range(8):
        for column in range(8):
            bits = (bits << 1) | (
                1 if pixels[row * 9 + column] > pixels[row * 9 + column + 1] else 0
            )
    return bits


async def verify_ai_catalog() -> None:
    rows = await ai_catalog.generate_catalog_rows(
        {
            "product_name": "Cotton Printed Kurti",
            "brand": "Aura",
            "vertical": "Clothing",
            "base_mrp": 1499,
            "base_selling_price": 399,
            "price_ladder_mode": "ladder",
            "batch_count": 500,
            "seller_defaults": {"stock": 50},
            "variant_base_url": (
                "https://listflow-ai-api-production.up.railway.app"
                "/api/images/variant/deadbeef"
            ),
        }
    )
    assert_unique("ai_catalog", rows)
    overlap = worst_overlap(rows)
    assert overlap < 0.70, f"ai_catalog: title overlap {overlap:.3f}"
    print(f"ai_catalog OK: 500 rows · worst title overlap {overlap:.3f}")


async def verify_preview() -> None:
    original_host = catalog_preview.host_images

    async def fake_host(images, imgbb_key, public_base_url=None):
        return ["https://example.com/master.jpg"] if images else []

    catalog_preview.host_images = fake_host
    try:
        result = await catalog_preview.build_preview(
            {
                "product_name": "Cotton Printed Kurti",
                "brand": "Aura",
                "vertical": "Clothing",
                "base_mrp": 1499,
                "selling_price": 399,
                "price_ladder_mode": "ladder",
                "batch_count": 500,
                "images_base64": ["data:image/jpeg;base64,AAAA"],
                "public_base_url": "https://example.com",
                "seller_defaults": {"stock": 50, "hsn": "61091000", "gst_percent": 5},
            }
        )
    finally:
        catalog_preview.host_images = original_host
    rows = result["rows"]
    assert_unique("catalog_preview", rows)
    overlap = worst_overlap(rows)
    assert overlap < 0.70, f"catalog_preview: title overlap {overlap:.3f}"
    assert result["sizes"] == ["S", "M", "L", "XL", "XXL"]
    assert len({row["Group ID"] for row in rows}) == 1
    assert [row["Size"] for row in rows[:5]] == ["S", "M", "L", "XL", "XXL"]
    assert result["batch_count"] == 500
    assert result["variant_base_url"].endswith(f"/api/images/variant/{result['catalog_id']}")
    print(f"catalog_preview OK: 500 rows · worst title overlap {overlap:.3f} · sizes S-XXL")


def verify_image_variants() -> None:
    try:
        from PIL import Image, ImageDraw
    except Exception:
        print("image variants SKIPPED: Pillow not installed here")
        return

    catalog_id = "deadbeef"
    directory = catalog_preview._variant_directory(catalog_id)
    shutil.rmtree(directory, ignore_errors=True)
    try:
        source = Image.new("RGB", (900, 900), (250, 248, 244))
        draw = ImageDraw.Draw(source)
        draw.rounded_rectangle([220, 160, 680, 760], radius=60, fill=(58, 96, 150))
        draw.ellipse([330, 280, 570, 520], fill=(240, 190, 90))
        import io

        buffer = io.BytesIO()
        source.save(buffer, "JPEG", quality=95)
        saved = catalog_preview.register_variant_sources(catalog_id, [buffer.getvalue()])
        assert saved == 1

        hashes = set()
        for row in range(4):
            for slot in range(4):
                path = catalog_preview.render_variant(catalog_id, row, slot)
                assert path.exists() and path.stat().st_size > 1000
                hashes.add(dhash(path))
        assert len(hashes) == 16, f"only {len(hashes)}/16 distinct perceptual hashes"
        print("image variants OK: 16/16 distinct perceptual hashes (1200x1200 JPEG)")
    finally:
        shutil.rmtree(directory, ignore_errors=True)


if __name__ == "__main__":
    asyncio.run(verify_ai_catalog())
    asyncio.run(verify_preview())
    verify_image_variants()
    print("ALL VARIATION CHECKS PASSED")
