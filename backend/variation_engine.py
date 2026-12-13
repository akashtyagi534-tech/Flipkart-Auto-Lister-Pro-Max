"""Deterministic anti-duplicate variation engine.

Shared by the preview catalogue (``catalog_preview.py``) and the bulk-job
catalogue (``ai_catalog.py``) so a 5-to-500 row batch always differs in every
buyer-visible field: SKU, model/style code, title, bullets, description,
keywords and prices.

Everything here is pure and deterministic: the same row index always yields the
same variation, with no network access and no random state.
"""

from __future__ import annotations

import re
from typing import Any, Sequence

# ---------------------------------------------------------------------------
# Variation tables
# ---------------------------------------------------------------------------

PACK_TYPES: tuple[str, ...] = (
    "Single Unit",
    "Pack of 2",
    "Pack of 3",
    "Combo Set of 4",
    "Family Value Pack of 5",
    "Mega Saver Pack",
)

PACK_MULTIPLIERS: dict[str, float] = {
    "Single Unit": 1.0,
    "Pack of 2": 1.9,
    "Pack of 3": 2.75,
    "Combo Set of 4": 3.5,
    "Family Value Pack of 5": 4.2,
    "Mega Saver Pack": 5.0,
}

PACK_COUNTS: dict[str, int] = {
    "Single Unit": 1,
    "Pack of 2": 2,
    "Pack of 3": 3,
    "Combo Set of 4": 4,
    "Family Value Pack of 5": 5,
    "Mega Saver Pack": 6,
}

PACK_TAGS: dict[str, str] = {
    "Single Unit": "SNG",
    "Pack of 2": "P2",
    "Pack of 3": "P3",
    "Combo Set of 4": "C4",
    "Family Value Pack of 5": "F5",
    "Mega Saver Pack": "MS6",
}

USE_CASE_HOOKS: tuple[str, ...] = (
    "Daily Wear",
    "Festive Edition",
    "Travel Friendly",
    "Premium Gift Pack",
    "All-Season Comfort",
    "Office & Casual",
)

FINISHES: tuple[str, ...] = (
    "Matte",
    "Gloss",
    "Satin",
    "Textured",
    "Soft Touch",
    "Studio",
)

NET_LABELS: tuple[str, ...] = (
    "100 ml",
    "200 ml",
    "250 g",
    "500 g",
    "1 Unit",
    "2 Units",
)

MODEL_WORDS: tuple[str, ...] = (
    "Classic",
    "Prime",
    "Elite",
    "Nova",
    "Pro",
    "Max",
    "Plus",
    "Lite",
)

CARE_LINES: tuple[str, ...] = (
    "Machine wash cold",
    "Gentle hand wash",
    "Wipe with a soft cloth",
    "Do not bleach",
    "Air dry in shade",
    "Iron on low heat",
)

BULLET_LEADS: tuple[str, ...] = (
    "Premium",
    "Stylish",
    "Durable",
    "Comfortable",
    "Everyday",
    "Gift-ready",
    "Skin-friendly",
    "Travel-ready",
)

DESC_OPENERS: tuple[str, ...] = (
    "Presenting",
    "Meet",
    "Discover",
    "Upgrade to",
    "Choose",
    "Explore",
)


# ---------------------------------------------------------------------------
# Small helpers
# ---------------------------------------------------------------------------


def _text(value: Any, fallback: str = "") -> str:
    result = str(value or "").strip()
    return result or fallback


def code_token(value: str, fallback: str, limit: int = 8) -> str:
    """Uppercase alphanumeric token used inside SKUs and model codes."""
    token = re.sub(r"[^A-Za-z0-9]", "", value or "").upper()
    return token[:limit] or fallback


def category_token(vertical: str, apparel: bool) -> str:
    cleaned = code_token(vertical, "", 4)
    if cleaned:
        return cleaned
    return "APRL" if apparel else "HOME"


# ---------------------------------------------------------------------------
# Per-row identity
# ---------------------------------------------------------------------------


def variation(index: int) -> dict[str, Any]:
    """Deterministic variation descriptor for row ``index`` (0-based)."""
    index = max(0, int(index))
    pack = PACK_TYPES[index % len(PACK_TYPES)]
    hook = USE_CASE_HOOKS[(index + index // len(PACK_TYPES)) % len(USE_CASE_HOOKS)]
    finish = FINISHES[(index * 5 + index // len(PACK_TYPES)) % len(FINISHES)]
    net = NET_LABELS[(index // len(PACK_TYPES)) % len(NET_LABELS)]
    model_word = MODEL_WORDS[(index * 3) % len(MODEL_WORDS)]
    letter = chr(65 + (index % 26))
    style_code = f"{model_word[:2].upper()}{letter}"
    return {
        "pack": pack,
        "pack_count": PACK_COUNTS[pack],
        "pack_tag": PACK_TAGS[pack],
        "hook": hook,
        "finish": finish,
        "net": net,
        "model_word": model_word,
        "style_code": style_code,
        "model": f"LF-{style_code}-{index + 1:03d}",
        "edition": index + 1,
    }


def build_sku(
    brand_token: str,
    category: str,
    pack_tag: str,
    style_code: str,
    index: int,
) -> str:
    """``<BRAND>-<CAT>-<PACK>-<STYLE>-<ROW>`` with zero collisions."""
    return f"{brand_token}-{category}-{pack_tag}-{style_code}-{index + 1:03d}"


def build_model(model: str) -> str:
    return model


# ---------------------------------------------------------------------------
# Prices
# ---------------------------------------------------------------------------


def prices(
    index: int,
    base_mrp: float,
    base_selling: float,
    pack: str,
    mode: str,
    *,
    apparel: bool = False,
) -> tuple[float, float]:
    """Return ``(mrp, selling)`` for one row.

    * ``same`` keeps the seller's exact MRP and selling price.
    * ``ladder`` scales multi-pack rows proportionally and adds a deterministic
      ₹5-₹35 micro-step. Apparel size rows keep the base MRP and ladder the
      selling price upward without ever crossing MRP.
    """
    mrp_base = max(1.0, float(base_mrp))
    selling_base = min(max(1.0, float(base_selling)), mrp_base)

    if str(mode).lower() != "ladder":
        return round(mrp_base, 2), round(selling_base, 2)

    micro = 5 + ((index * 17 + int(mrp_base * 100) + int(selling_base * 100)) % 31)
    if apparel:
        mrp = round(mrp_base, 2)
        selling = round(min(mrp_base, selling_base + micro), 2)
        return mrp, selling

    multiplier = PACK_MULTIPLIERS.get(pack, 1.0)
    mrp = round(mrp_base * multiplier + micro, 2)
    selling = round(min(mrp, selling_base * multiplier + micro), 2)
    return mrp, selling


# ---------------------------------------------------------------------------
# Titles
# ---------------------------------------------------------------------------


def build_title(
    brand: str,
    core: str,
    size: str,
    v: dict[str, Any],
    *,
    max_len: int = 120,
) -> str:
    """Distinct, readable title with pack/hook/quantity/model tokens."""
    brand = _text(brand)
    core = re.sub(r"\s{2,}", " ", _text(core)).strip(" -|,.")
    if not core:
        core = "Premium Product"

    tail = [
        f"{size} Size" if size else "",
        v["pack"],
        v["hook"],
        f"({v['net']})",
        v["model"],
    ]
    tail = [part for part in tail if part]
    fixed = " | ".join([brand] + tail) if brand else " | ".join(tail)

    budget = max(24, max_len - len(fixed) - 3)
    if len(core) > budget:
        core = core[:budget].rstrip(" ,-|")
    parts = ([brand] if brand else []) + [core] + tail
    title = " | ".join(part for part in parts if part)
    return re.sub(r"\s{2,}", " ", title).strip()[:max_len].rstrip(" |,-")


def word_set(value: str) -> set[str]:
    return set(re.findall(r"[a-z0-9]+", str(value or "").lower()))


def title_overlap(first: str | set[str], second: str | set[str]) -> float:
    """Word-set Jaccard similarity (0..1)."""
    left = first if isinstance(first, set) else word_set(first)
    right = second if isinstance(second, set) else word_set(second)
    union = left | right
    return len(left & right) / len(union) if union else 0.0


def enforce_title_diversity(
    rows: list[dict[str, Any]],
    *,
    threshold: float = 0.70,
    field: str = "Product Title",
) -> None:
    """Guarantee pairwise title similarity stays below ``threshold``.

    A unique ``V<row>E<attempt>`` token is appended until the title is below the
    threshold against every earlier title. Because every appended token is new,
    the Jaccard denominator grows monotonically and the loop always converges.
    """
    seen: list[set[str]] = []
    for index, row in enumerate(rows):
        title = str(row.get(field) or "")
        words = word_set(title)
        attempt = 0
        while any(title_overlap(words, previous) >= threshold for previous in seen):
            attempt += 1
            token = f"V{index + 1}E{attempt}"
            title = f"{title} {token}"
            words.add(token.lower())
            if attempt >= 40:  # defensive bound; unreachable in practice
                break
        row[field] = title
        seen.append(words)


# ---------------------------------------------------------------------------
# Copy
# ---------------------------------------------------------------------------


def vary_copy(
    index: int,
    v: dict[str, Any],
    size: str,
    base_bullets: Sequence[str],
    base_description: str,
    base_keywords: Sequence[str],
    product_name: str,
) -> dict[str, Any]:
    """Rotate and personalise copy so every row's free text is unique."""
    bullets = [str(item).strip() for item in base_bullets if str(item).strip()]
    if not bullets:
        bullets = [
            f"Premium quality {product_name.lower()} for everyday use",
            "Lightweight, durable and easy to maintain",
            "Quality checked before dispatch",
        ]
    offset = index % len(bullets)
    bullets = bullets[offset:] + bullets[:offset]
    while len(bullets) < 6:
        bullets.append(
            f"Thoughtful {product_name.lower()} design for comfortable everyday use"
        )
    bullets = bullets[:6]

    care = CARE_LINES[index % len(CARE_LINES)]
    bullets[5] = (
        f"{care} · {v['pack']} {v['hook']} ({size or v['net']}) · {v['model']}"
    )
    lead = BULLET_LEADS[index % len(BULLET_LEADS)]
    bullets[0] = f"{lead}: {bullets[0]}"

    opener = DESC_OPENERS[index % len(DESC_OPENERS)]
    description = (
        f"{_text(base_description, f'Presenting the {product_name}.')} "
        f"{opener} the {v['pack'].lower()} in a {v['finish'].lower()} finish, "
        f"ideal for {v['hook'].lower()} and packed as "
        f"{f'{size} size' if size else v['net']}. "
        f"Style {v['model']} is quality checked before dispatch."
    )

    keywords = [str(item).strip() for item in base_keywords if str(item).strip()]
    if keywords:
        offset = index % len(keywords)
        keywords = keywords[offset:] + keywords[:offset]
    keywords = keywords[:8] + [
        v["pack"],
        v["hook"],
        v["finish"],
        size or v["net"],
        v["model"],
        f"{v['pack_count']} unit pack",
    ]
    return {
        "bullets": bullets,
        "description": re.sub(r"\s{2,}", " ", description).strip(),
        "keywords": keywords,
    }
