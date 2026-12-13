"""Template mapping helpers for Flipkart Auto-Lister Pro Max.

This module reads official Flipkart bulk-listing templates (modern ``.xlsx``,
legacy binary ``.xls`` and the HTML tables that Flipkart sometimes serves with
an ``.xls`` extension), detects the real data header row, maps arbitrary input
dictionaries onto the template columns and writes a filled ``.xlsx`` file.

The module is import-safe: every third-party library is imported lazily
inside the functions that need it, so importing this file never requires a
network connection, credentials, or any optional dependency to be installed.
"""

from __future__ import annotations

import json
import logging
import os
import re
from difflib import SequenceMatcher
from html.parser import HTMLParser
from io import StringIO
from typing import Any, Iterable, Sequence

LOGGER = logging.getLogger(__name__)

# --------------------------------------------------------------------------- #
# Public constants
# --------------------------------------------------------------------------- #

CANONICAL_COLUMNS: list[str] = [
    "Seller SKU ID",
    "Listing Status",
    "Brand",
    "Model Name",
    "Product Title",
    "MRP",
    "Your Selling Price",
    "Minimum Order Quantity",
    "Fulfillment by",
    "Procurement type",
    "Procurement SLA",
    "Stock",
    "Shipping provider",
    "Local/Zonal/National handling fee",
    "Length",
    "Breadth",
    "Height",
    "Weight",
    "HSN",
    "Luxury Cess",
    "Tax Code",
    "Country Of Origin",
    "Manufacturer Details",
    "Packer Details",
    "Shelf Life",
    "Quantity",
    "Items Included",
    "Key Features",
    "Description",
    "Search Keywords",
    "Main Image URL",
    "Other Image URL 1",
    "Other Image URL 2",
    "Other Image URL 3",
]

# Keys are *normalized* header strings (lower-case, alphanumeric words joined
# by single spaces); values are canonical column names from CANONICAL_COLUMNS.
ALIASES: dict[str, str] = {
    "seller sku": "Seller SKU ID",
    "sku": "Seller SKU ID",
    "seller sku id": "Seller SKU ID",
    "listing status": "Listing Status",
    "status": "Listing Status",
    "brand name": "Brand",
    "brand": "Brand",
    "model": "Model Name",
    "model name": "Model Name",
    "product name": "Product Title",
    "title": "Product Title",
    "product title": "Product Title",
    "mrp": "MRP",
    "max retail price": "MRP",
    "maximum retail price": "MRP",
    "selling price": "Your Selling Price",
    "your price": "Your Selling Price",
    "price": "Your Selling Price",
    "your selling price": "Your Selling Price",
    "minimum order quantity": "Minimum Order Quantity",
    "min order quantity": "Minimum Order Quantity",
    "moq": "Minimum Order Quantity",
    "fulfilment by": "Fulfillment by",
    "fulfillment by": "Fulfillment by",
    "fulfilled by": "Fulfillment by",
    "procurement type": "Procurement type",
    "procurement s l a": "Procurement SLA",
    "procurement sla": "Procurement SLA",
    "stock": "Stock",
    "available stock": "Stock",
    "shipping provider": "Shipping provider",
    "local zonal national handling fee": "Local/Zonal/National handling fee",
    "handling fee": "Local/Zonal/National handling fee",
    "length": "Length",
    "breadth": "Breadth",
    "width": "Breadth",
    "height": "Height",
    "weight": "Weight",
    "weight kg": "Weight",
    "weight in kg": "Weight",
    "hsn": "HSN",
    "hsn code": "HSN",
    "hsn code goods": "HSN",
    "luxury cess": "Luxury Cess",
    "tax code": "Tax Code",
    "country of origin": "Country Of Origin",
    "country origin": "Country Of Origin",
    "manufacturer details": "Manufacturer Details",
    "manufacturer": "Manufacturer Details",
    "packer details": "Packer Details",
    "packer": "Packer Details",
    "shelf life": "Shelf Life",
    "quantity": "Quantity",
    "items included": "Items Included",
    "key features": "Key Features",
    "features": "Key Features",
    "description": "Description",
    "search keywords": "Search Keywords",
    "keywords": "Search Keywords",
    "main image": "Main Image URL",
    "main image url": "Main Image URL",
    "image url": "Main Image URL",
    "other image 1": "Other Image URL 1",
    "other image url 1": "Other Image URL 1",
    "image 1": "Other Image URL 1",
    "other image 2": "Other Image URL 2",
    "other image url 2": "Other Image URL 2",
    "image 2": "Other Image URL 2",
    "other image 3": "Other Image URL 3",
    "other image url 3": "Other Image URL 3",
    "image 3": "Other Image URL 3",
}

# A fuzzy score at or above this value is treated as a header match.  Higher
# than the ~0.83 ratio between "weight" and "height" so similar words do not
# cross-match.
MATCH_THRESHOLD = 0.88


# --------------------------------------------------------------------------- #
# Internal helpers
# --------------------------------------------------------------------------- #

def _normalize(value: Any) -> str:
    """Return a comparison-friendly form of a header cell."""
    if value is None:
        return ""
    text = str(value).strip().lower()
    text = text.replace("&", " and ")
    text = re.sub(r"[^a-z0-9]+", " ", text)
    return re.sub(r"\s+", " ", text).strip()


def _build_canonical_norm() -> dict[str, str]:
    return {_normalize(column): column for column in CANONICAL_COLUMNS}


def _canonical_for(value: Any) -> tuple[str | None, float]:
    """Resolve a header cell to a canonical column plus a match score.

    Exact normalized matches score 1.0, aliases 0.99, and fuzzy matches score
    with ``difflib.SequenceMatcher``.  Returns ``(None, best_ratio)`` when the
    header cannot be resolved with confidence.
    """
    norm = _normalize(value)
    if not norm:
        return None, 0.0

    canon_norm = _build_canonical_norm()
    if norm in canon_norm:
        return canon_norm[norm], 1.0
    if norm in ALIASES:
        return ALIASES[norm], 0.99

    best_col: str | None = None
    best_ratio = 0.0
    matcher = SequenceMatcher()
    matcher.set_seq1(norm)

    for canonical in CANONICAL_COLUMNS:
        matcher.set_seq2(_normalize(canonical))
        ratio = matcher.ratio()
        if ratio > best_ratio:
            best_col, best_ratio = canonical, ratio

    for alias, canonical in ALIASES.items():
        matcher.set_seq2(alias)
        ratio = matcher.ratio()
        if ratio > best_ratio:
            best_col, best_ratio = canonical, ratio

    if best_col is not None and best_ratio >= MATCH_THRESHOLD:
        return best_col, best_ratio
    return None, best_ratio


def _score_row(values: Sequence[Any]) -> float:
    """Score how likely a row is to be the Flipkart data header row."""
    score = 0.0
    matched: set[str] = set()
    for value in values:
        canonical, ratio = _canonical_for(value)
        if canonical is not None and ratio >= MATCH_THRESHOLD:
            score += ratio
            matched.add(canonical)
    # Reward rows that cover many *different* canonical columns.
    score += 0.5 * len(matched)
    return score


def _score_rows(rows: Sequence[Sequence[Any]]) -> list[float]:
    return [_score_row(row) for row in rows]


def _best_header_from_values(rows: Sequence[Sequence[Any]]) -> int:
    """Return the 1-based data-header row index from a table snapshot."""
    if not rows:
        return 1
    scores = _score_rows(rows[:60])
    best_index = max(range(len(scores)), key=lambda idx: scores[idx])
    return best_index + 1 if scores[best_index] > 0 else 1


def _snapshot(ws: Any, max_rows: int = 60, max_cols: int = 120) -> list[list[Any]]:
    """Take a lightweight value-only snapshot of an openpyxl worksheet."""
    rows: list[list[Any]] = []
    row_limit = min(int(getattr(ws, "max_row", 1) or 1), max_rows)
    col_limit = min(int(getattr(ws, "max_column", 1) or 1), max_cols)
    for row_idx in range(1, row_limit + 1):
        values: list[Any] = []
        for col_idx in range(1, col_limit + 1):
            try:
                values.append(ws.cell(row=row_idx, column=col_idx).value)
            except Exception:  # pragma: no cover - merged/malformed cells
                values.append(None)
        rows.append(values)
    return rows


def detect_header_row(ws: Any) -> int:
    """Detect the 1-based data header row of an openpyxl worksheet.

    Each candidate row is scored against :data:`CANONICAL_COLUMNS` using exact
    normalized matching, :data:`ALIASES` and
    :class:`difflib.SequenceMatcher` fuzzy ratios.  The highest scoring row
    wins; if no row scores, row 1 is returned.
    """
    try:
        return _best_header_from_values(_snapshot(ws))
    except Exception as exc:  # pragma: no cover - defensive
        LOGGER.warning("Header detection failed, using row 1: %s", exc)
        return 1


def _map_columns(header_values: Sequence[Any]) -> dict[int, str]:
    """Map 0-based column indexes to canonical column names."""
    mapping: dict[int, str] = {}
    used: set[str] = set()
    for index, value in enumerate(header_values):
        canonical, ratio = _canonical_for(value)
        if canonical is not None and ratio >= MATCH_THRESHOLD and canonical not in used:
            mapping[index] = canonical
            used.add(canonical)
    return mapping


def _prepare_row(row: dict, header_values: Sequence[Any]) -> tuple[dict[str, Any], dict[int, Any]]:
    """Resolve one input dictionary into canonical and raw-column writes."""
    canonical_values: dict[str, Any] = {}
    raw_values: dict[int, Any] = {}
    header_indexes: dict[str, int] = {}
    for index, value in enumerate(header_values):
        norm = _normalize(value)
        if norm and norm not in header_indexes:
            header_indexes[norm] = index

    for key, value in (row.items() if isinstance(row, dict) else []):
        if key is None:
            continue
        norm = _normalize(key)
        if not norm:
            continue
        canonical, ratio = _canonical_for(key)
        if canonical is not None and ratio >= MATCH_THRESHOLD:
            canonical_values[canonical] = value
            continue
        if norm in header_indexes:
            raw_values[header_indexes[norm]] = value
    return canonical_values, raw_values


def _coerce(value: Any) -> Any:
    """Coerce arbitrary cell values into something openpyxl can store."""
    if value is None:
        return ""
    if isinstance(value, bool):
        return "TRUE" if value else "FALSE"
    if isinstance(value, str):
        return value
    if isinstance(value, (int, float)):
        return value
    try:
        from decimal import Decimal

        if isinstance(value, Decimal):
            return float(value)
    except Exception:  # pragma: no cover
        pass
    if isinstance(value, (list, tuple, set)):
        return ", ".join(str(item) for item in value)
    if isinstance(value, dict):
        return json.dumps(value, ensure_ascii=False, default=str)
    try:
        return str(value)
    except Exception:  # pragma: no cover
        return ""


def _safe_set(ws: Any, row: int, col: int, value: Any) -> None:
    """Write a cell without crashing on merged or otherwise odd cells."""
    try:
        from openpyxl.cell.cell import MergedCell

        cell = ws.cell(row=row, column=col)
        if isinstance(cell, MergedCell):
            for merged_range in ws.merged_cells.ranges:
                if (row, col) in (
                    (r, c)
                    for r in range(merged_range.min_row, merged_range.max_row + 1)
                    for c in range(merged_range.min_col, merged_range.max_col + 1)
                ):
                    if row == merged_range.min_row and col == merged_range.min_col:
                        cell.value = _coerce(value)
                    return
            return
        cell.value = _coerce(value)
    except Exception as exc:  # pragma: no cover - defensive
        LOGGER.debug("Skipping cell (%s, %s): %s", row, col, exc)


def _xlsx_output_path(out_path: str) -> str:
    """Ensure the requested output path carries an .xlsx extension."""
    path = os.fspath(out_path)
    root, ext = os.path.splitext(path)
    result = path if ext.lower() == ".xlsx" else root + ".xlsx"
    parent = os.path.dirname(result)
    if parent:
        os.makedirs(parent, exist_ok=True)
    return result


class _HTMLTableParser(HTMLParser):
    """Minimal ``<table>`` extractor used when pandas is unavailable."""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.rows: list[list[str]] = []
        self._row: list[str] | None = None
        self._cell: list[str] | None = None

    def handle_starttag(self, tag: str, attrs: Any) -> None:
        if tag == "tr":
            self._row = []
        elif tag in ("td", "th") and self._row is not None:
            self._cell = []

    def handle_data(self, data: str) -> None:
        if self._cell is not None:
            self._cell.append(data)

    def handle_endtag(self, tag: str) -> None:
        if tag in ("td", "th") and self._cell is not None and self._row is not None:
            self._row.append("".join(self._cell).strip())
            self._cell = None
        elif tag == "tr" and self._row is not None:
            if any(cell for cell in self._row):
                self.rows.append(self._row)
            self._row = None


def _looks_like_html(path: str) -> bool:
    try:
        with open(path, "rb") as handle:
            head = handle.read(2048).lower()
    except Exception:
        return False
    return b"<html" in head or b"<table" in head or b"<!doctype" in head


def _read_html_rows(path: str) -> list[list[Any]]:
    """Read an HTML table file into rows, using pandas then a parser fallback."""
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            text = handle.read()
    except Exception as exc:
        LOGGER.warning("Could not read HTML template %s: %s", path, exc)
        return []

    try:
        import pandas as pd

        tables = pd.read_html(StringIO(text), header=None)
        for table in tables:
            try:
                values = table.fillna("").values.tolist()
                values = [[("" if _is_nan(cell) else cell) for cell in row] for row in values]
                if values:
                    return values
            except Exception:  # pragma: no cover
                continue
    except Exception as exc:
        LOGGER.debug("pandas.read_html unavailable/failed (%s); using parser", exc)

    parser = _HTMLTableParser()
    try:
        parser.feed(text)
    except Exception as exc:  # pragma: no cover
        LOGGER.warning("HTML parser failed: %s", exc)
    return [list(row) for row in parser.rows]


def _is_nan(value: Any) -> bool:
    try:
        import math

        return isinstance(value, float) and math.isnan(value)
    except Exception:  # pragma: no cover
        return False


def _read_xls_rows(path: str) -> list[list[Any]]:
    """Read a legacy binary .xls workbook via xlrd into value rows."""
    import xlrd

    book = xlrd.open_workbook(path, on_demand=True)
    best_rows: list[list[Any]] = []
    best_score = -1.0
    for sheet in book.sheets():
        rows: list[list[Any]] = []
        for row_idx in range(sheet.nrows):
            values: list[Any] = []
            for col_idx in range(sheet.ncols):
                try:
                    values.append(sheet.cell_value(row_idx, col_idx))
                except Exception:  # pragma: no cover
                    values.append("")
            rows.append(values)
        score = sum(_score_rows(rows[:60]))
        if score > best_score:
            best_score, best_rows = score, rows
    return best_rows


def _write_rows_into_sheet(
    ws: Any,
    all_rows: Sequence[Sequence[Any]],
    header_row: int,
    new_rows: Sequence[dict],
) -> None:
    """Map ``new_rows`` onto ``ws`` whose header lives at ``header_row``."""
    header_values = list(all_rows[header_row - 1]) if all_rows and header_row <= len(all_rows) else []
    mapping = _map_columns(header_values)

    prepared_rows = [_prepare_row(row, header_values) for row in new_rows]

    # Append canonical columns that carry data but are missing from the
    # template so that nothing is silently dropped.
    known = set(mapping.values())
    needed: list[str] = []
    for canonical_values, _ in prepared_rows:
        for canonical in CANONICAL_COLUMNS:
            if canonical in canonical_values and canonical not in known and canonical not in needed:
                needed.append(canonical)

    next_col = len(header_values) + 1
    for canonical in needed:
        _safe_set(ws, header_row, next_col, canonical)
        mapping[next_col - 1] = canonical
        next_col += 1

    # Replace pre-existing sample/blank data below the header, but preserve
    # hidden metadata/instruction rows wherever Flipkart placed them.
    try:
        max_row = int(getattr(ws, "max_row", header_row) or header_row)
    except Exception:  # pragma: no cover
        max_row = header_row

    preserved: set[int] = set()
    dimensions = getattr(ws, "row_dimensions", None)
    for row_idx in range(header_row + 1, max_row + 1):
        try:
            if dimensions is not None and bool(getattr(dimensions[row_idx], "hidden", False)):
                preserved.add(row_idx)
        except Exception:  # pragma: no cover
            pass
        first = all_rows[row_idx - 1][0] if row_idx - 1 < len(all_rows) and all_rows[row_idx - 1] else None
        if first and str(first).strip().upper().startswith("INSTRUCTIONS"):
            preserved.add(row_idx)

    for row_idx in range(header_row + 1, max_row + 1):
        if row_idx in preserved:
            continue
        for col_idx in range(1, next_col):
            _safe_set(ws, row_idx, col_idx, None)

    # Data rows skip preserved metadata rows so nothing is overwritten.
    target_rows: list[int] = []
    candidate = header_row + 1
    while len(target_rows) < len(prepared_rows):
        if candidate not in preserved:
            target_rows.append(candidate)
        candidate += 1

    for (canonical_values, raw_values), row_idx in zip(prepared_rows, target_rows):
        for col_idx, canonical in mapping.items():
            if canonical in canonical_values:
                _safe_set(ws, row_idx, col_idx + 1, canonical_values[canonical])
        for col_idx, value in raw_values.items():
            _safe_set(ws, row_idx, col_idx + 1, value)


def _new_workbook_from_rows(rows: Sequence[Sequence[Any]]) -> tuple[Any, Any]:
    from openpyxl import Workbook

    wb = Workbook()
    ws = wb.active
    ws.title = "Flipkart Bulk Listing"
    for row_idx, values in enumerate(rows, start=1):
        for col_idx, value in enumerate(values, start=1):
            _safe_set(ws, row_idx, col_idx, value)
    return wb, ws


# --------------------------------------------------------------------------- #
# Public API
# --------------------------------------------------------------------------- #

def make_blank_template(out_path: str) -> str:
    """Create a valid xlsx with canonical headers and instruction guidance.

    Row 1 contains :data:`CANONICAL_COLUMNS`.  Row 2 holds a short instruction
    note and is hidden, and a hidden ``Instructions`` sheet carries the same
    guidance.  The bot uses this as a fallback when Flipkart does not serve a
    real template download.
    """
    path = _xlsx_output_path(out_path)
    from openpyxl import Workbook
    from openpyxl.styles import Font

    wb = Workbook()
    ws = wb.active
    ws.title = "Flipkart Bulk Listing"
    ws.append(list(CANONICAL_COLUMNS))

    instruction = "INSTRUCTIONS: fill one listing per row; keep SKU, Brand, Title, images and stock populated."
    ws.append([instruction] + [""] * (len(CANONICAL_COLUMNS) - 1))
    ws.cell(row=2, column=1).font = Font(italic=True, color="888888")
    try:
        ws.row_dimensions[2].hidden = True
    except Exception:  # pragma: no cover
        pass

    guide = wb.create_sheet("Instructions")
    guide.append(["Flipkart Auto-Lister Pro Max - bulk listing instructions"])
    for line in (
        "One product per row, starting at row 3.",
        "Seller SKU ID, Brand, Product Title and Main Image URL are required.",
        "Use plain URLs in the image columns and numeric values for prices and stock.",
        "Extra columns not recognised by Flipkart are ignored on upload.",
    ):
        guide.append([line])
    try:
        guide.sheet_state = "hidden"
    except Exception:  # pragma: no cover
        pass

    wb.save(path)
    LOGGER.info("Created blank template at %s", path)
    return path


def fill_template(blank_path: str, rows: list[dict], out_path: str) -> str:
    """Fill a Flipkart blank template with ``rows`` and save an xlsx file.

    Supports modern ``.xlsx`` templates (edited in place so hidden metadata and
    instruction rows above the data header survive), legacy binary ``.xls``
    templates via ``xlrd``, and HTML-table templates via ``pandas.read_html``
    or a built-in ``html.parser`` fallback.  Header rows are detected by
    fuzzy/canonical scoring and columns are mapped dynamically.

    Args:
        blank_path: Path to the official blank template file.
        rows: List of dictionaries keyed by canonical or template header names.
        out_path: Desired output path.  Saved as xlsx even if input was .xls.

    Returns:
        The actual path of the written xlsx file.
    """
    safe_rows = [row if isinstance(row, dict) else {} for row in (rows or [])]
    destination = _xlsx_output_path(out_path)

    extension = os.path.splitext(str(blank_path))[1].lower()
    html_input = extension in (".htm", ".html") or _looks_like_html(str(blank_path))

    try:
        if extension in (".xlsx", ".xlsm") and not html_input:
            from openpyxl import load_workbook

            wb = load_workbook(blank_path)
            best_ws = None
            best_score = -1.0
            best_header = 1
            for ws in wb.worksheets:
                snapshot = _snapshot(ws)
                score = sum(_score_rows(snapshot[:60]))
                if score > best_score:
                    best_score = score
                    best_ws = ws
                    best_header = _best_header_from_values(snapshot)
            ws = best_ws if best_ws is not None else wb.active
            all_rows = _snapshot(ws, max_rows=max(int(getattr(ws, "max_row", 1) or 1), best_header + 1))
            _write_rows_into_sheet(ws, all_rows, best_header, safe_rows)
            wb.save(destination)
        else:
            if html_input:
                all_rows = _read_html_rows(str(blank_path))
            else:
                all_rows = _read_xls_rows(str(blank_path))
            wb, ws = _new_workbook_from_rows(all_rows)
            header_row = _best_header_from_values(all_rows)
            _write_rows_into_sheet(ws, all_rows, header_row, safe_rows)
            wb.save(destination)
    except Exception as exc:
        # Last-resort fallback: produce a canonical xlsx so the pipeline keeps
        # running and no input row is lost.
        LOGGER.warning("Could not use template %s (%s); using blank template", blank_path, exc)
        destination = make_blank_template(destination)
        wb = None
        try:
            from openpyxl import load_workbook

            wb = load_workbook(destination)
            ws = wb.active
            all_rows = _snapshot(ws, max_rows=max(int(getattr(ws, "max_row", 2) or 2), 2))
            _write_rows_into_sheet(ws, all_rows, 1, safe_rows)
            wb.save(destination)
        except Exception as inner:  # pragma: no cover
            LOGGER.warning("Fallback fill failed: %s", inner)
        finally:
            if wb is not None:
                try:
                    wb.close()
                except Exception:
                    pass

    LOGGER.info("Filled %d row(s) into %s", len(safe_rows), destination)
    return destination


__all__ = [
    "CANONICAL_COLUMNS",
    "ALIASES",
    "detect_header_row",
    "fill_template",
    "make_blank_template",
]
