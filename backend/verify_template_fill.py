"""Verify the 500-row template fill used by /api/catalog/{id}/fill-template.

Creates an official-style template with a hidden instruction sheet and a
sample row, fills 500 unique listings, then checks the output workbook.

Run from the repo root: python backend/verify_template_fill.py
"""

from __future__ import annotations

import asyncio
import sys
import tempfile
from pathlib import Path

BACKEND = Path(__file__).resolve().parent
sys.path.insert(0, str(BACKEND))

import catalog_preview  # noqa: E402
import template_mapper  # noqa: E402

HEADERS = [
    "Seller SKU ID", "Brand", "Model Name", "Product Title", "MRP",
    "Your Selling Price", "Key Features", "Description", "Search Keywords",
    "Main Image URL", "Other Image URL 1", "Other Image URL 2",
    "Other Image URL 3", "Size", "Group ID",
]


async def main() -> None:
    from openpyxl import Workbook, load_workbook

    workdir = Path(tempfile.mkdtemp(prefix="listflow-fill-"))
    workbook = Workbook()
    sheet = workbook.active
    sheet.title = "Listings"
    sheet.append(["Do not edit this row - mandatory Flipkart instructions"])
    sheet.append([])
    sheet.append(HEADERS)
    sheet.append(["SAMPLE-1", "Sample", "SAMPLE", "Sample title", 1, 1, "", "", "", "", "", "", "", "", ""])
    help_sheet = workbook.create_sheet("Help")
    help_sheet.append(["Help"])
    help_sheet.sheet_state = "hidden"
    blank = workdir / "Flipkart_Bulk_Template.xlsx"
    workbook.save(blank)

    catalog = await catalog_preview.build_preview({
        "product_name": "Cotton Printed Kurti",
        "brand": "Aura",
        "vertical": "Clothing",
        "base_mrp": 1499,
        "selling_price": 399,
        "price_ladder_mode": "ladder",
        "batch_count": 500,
        "seller_defaults": {"stock": 50, "hsn": "61091000", "gst_percent": 5},
    })
    rows = catalog["rows"]
    assert len(rows) == 500

    filled_path = template_mapper.fill_template(
        str(blank), rows, str(workdir / "Flipkart_Filled_Catalog.xlsx")
    )
    filled = load_workbook(filled_path)
    output = filled["Listings"]

    assert filled.sheetnames == ["Listings", "Help"]
    assert filled["Help"].sheet_state == "hidden", "hidden sheet must stay hidden"
    assert str(output.cell(1, 1).value).startswith("Do not edit this row")
    assert [output.cell(3, column).value for column in range(1, 5)] == HEADERS[:4]
    assert output.max_row == 3 + 500, f"expected 500 data rows, got {output.max_row - 3}"
    for index, row in enumerate(rows):
        assert output.cell(4 + index, 1).value == row["Seller SKU ID"]
        assert output.cell(4 + index, 3).value == row["Model Name"]
    assert output.cell(4, 5).value == 1499
    assert output.cell(4, 6).value == 422.0

    for path in workdir.glob("*"):
        path.unlink()
    workdir.rmdir()
    print("TEMPLATE_FILL_OK: 500 unique rows · hidden sheet preserved · instruction row intact")


if __name__ == "__main__":
    asyncio.run(main())
