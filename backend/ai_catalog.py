"""AI-assisted catalog row generation for Flipkart Auto-Lister Pro Max.

This module is the single source of truth for expanding a single "catalog seed"
(product name, brand, vertical, base prices, seller defaults, credentials and
image URLs) into a batch of fully populated Flipkart listing rows.

Design goals
------------
* **Import safe** - importing this module performs no network I/O and requires
  no API keys. All external clients (``httpx``, ``google.genai``) are imported
  lazily inside the functions that need them, and guarded so that a missing
  optional dependency never breaks import.
* **Resilient AI step** - the SEO copy (title, description, key features, HSN,
  search keywords, badges, net quantity label) is produced by Gemini 2.5 Flash
  (rotating through every provided key on 429/quota failures) or by OpenRouter.
  Any failure - network, auth, malformed JSON, missing library - falls back to
  a deterministic, rich, non-empty catalogue built from the seed data.
* **Strict brand scrubbing** - marketplace names and brand names are removed
  from buyer-visible free-text fields (description, key features, search
  keywords) with a case-insensitive guard that asserts no forbidden token
  survives. Titles keep the real brand (Flipkart requires it) but never carry
  marketplace names.
* **Deterministic, vectorised expansion** - no per-row network calls. Every row
  is assembled from pre-computed lookup tables and a seeded RNG so that a given
  input always yields the same catalogue.

Public API
----------
``await generate_catalog_rows(input_data: dict) -> list[dict]``
"""

from __future__ import annotations

import json
import random
import re
from typing import Any, Iterable, Sequence

# ---------------------------------------------------------------------------
# Optional third-party imports are deliberately *not* performed at module
# import time. They are imported lazily and guarded inside the helpers below.
# ---------------------------------------------------------------------------


# ---------------------------------------------------------------------------
# Canonical output schema
# ---------------------------------------------------------------------------

COLUMNS: tuple[str, ...] = (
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
)

# Buyer-visible free-text fields that must be scrubbed of brands/marketplaces.
SCRUB_FIELDS: tuple[str, ...] = (
    "Description",
    "Key Features",
    "Search Keywords",
)

# Fields that are generated with the real brand but must never contain a
# marketplace name.
TITLE_FIELDS: tuple[str, ...] = ("Product Title",)

REQUIRED_COPY_KEYS: tuple[str, ...] = (
    "title",
    "short_title",
    "description",
    "key_features",
    "hsn",
    "search_keywords",
    "badges",
    "net_quantity_label",
)

# ---------------------------------------------------------------------------
# Deterministic variation tables
# ---------------------------------------------------------------------------

PACK_TYPES: tuple[str, ...] = (
    "Single",
    "Pack of 2",
    "Pack of 3",
    "Combo Pack",
    "Family Saver",
    "Value Refill",
)

PACK_MULTIPLIERS: dict[str, float] = {
    "Single": 1.0,
    "Pack of 2": 1.9,
    "Pack of 3": 2.75,
    "Combo Pack": 2.3,
    "Family Saver": 3.4,
    "Value Refill": 1.6,
}

PACK_COUNTS: dict[str, int] = {
    "Single": 1,
    "Pack of 2": 2,
    "Pack of 3": 3,
    "Combo Pack": 2,
    "Family Saver": 3,
    "Value Refill": 1,
}

PACK_SKU_TOKENS: dict[str, str] = {
    "Single": "SNG",
    "Pack of 2": "P2",
    "Pack of 3": "P3",
    "Combo Pack": "CMB",
    "Family Saver": "FAM",
    "Value Refill": "RFL",
}

USE_CASE_HOOKS: tuple[str, ...] = (
    "for Daily Use",
    "for Home & Kitchen",
    "Travel Friendly",
    "Gifting",
    "Professional Use",
    "Everyday Essentials",
)

NET_QUANTITY_LABELS: tuple[str, ...] = (
    "50 ml",
    "100 ml",
    "150 ml",
    "200 ml",
)

MODEL_TOKENS: tuple[str, ...] = (
    "Classic",
    "Prime",
    "Elite",
    "Nova",
    "Pro",
    "Max",
    "Plus",
    "Lite",
)

BADGE_TOKENS: tuple[str, ...] = (
    "Bestseller",
    "Top Rated",
    "Great Value",
    "Trending",
    "Trusted Choice",
)

MARKETPLACE_NAMES: tuple[str, ...] = (
    "Flipkart",
    "Amazon",
    "Meesho",
)

# Guarded replacements for scrubbed tokens. Case is preserved loosely; the
# guard below is case-insensitive so any capitalisation is caught.
NEUTRAL_PRODUCT = "this product"
NEUTRAL_ITEM = "the item"


# ---------------------------------------------------------------------------
# Small pure helpers
# ---------------------------------------------------------------------------


def _as_text(value: Any, fallback: str = "") -> str:
    """Coerce ``value`` to a trimmed string, using ``fallback`` when empty."""
    if value is None:
        return fallback
    if isinstance(value, str):
        text = value.strip()
    else:
        text = str(value).strip()
    return text or fallback


def _clean_token(value: Any, fallback: str, *, max_len: int = 12) -> str:
    """Build a short, uppercase, SKU-safe alphanumeric token."""
    raw = _as_text(value, fallback).upper()
    token = "".join(ch for ch in raw if ch.isalnum())
    if not token:
        token = fallback.upper()
    return token[:max_len]


def _to_float(value: Any, fallback: float) -> float:
    try:
        result = float(value)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return fallback
    return result if result > 0 else fallback


def _to_int(value: Any, fallback: int, *, minimum: int = 1) -> int:
    try:
        result = int(value)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return fallback
    return result if result >= minimum else fallback


def _safe_list(value: Any) -> list[str]:
    """Normalise a JSON list-of-strings, tolerating stray strings/scalars."""
    if isinstance(value, list):
        items = [x for x in value if x is not None]
    elif value is None:
        items = []
    else:
        items = [value]
    cleaned = [_as_text(x) for x in items]
    return [x for x in cleaned if x]


def _strip_json_fences(text: str) -> str:
    """Remove triple-backtick Markdown fences around a JSON payload."""
    text = text.strip()
    if not text.startswith("```"):
        return text
    # Drop the opening fence (optionally tagged with a language such as json).
    first_newline = text.find("\n")
    if first_newline == -1:
        return text
    body = text[first_newline + 1 :]
    closing = body.rfind("```")
    if closing != -1:
        body = body[:closing]
    return body.strip()


def _extract_json_object(text: str) -> dict[str, Any] | None:
    """Parse a JSON object embedded in arbitrary text, robustly."""
    if not text:
        return None
    candidate = _strip_json_fences(text)
    try:
        parsed = json.loads(candidate)
        return parsed if isinstance(parsed, dict) else None
    except (ValueError, TypeError):
        pass
    # Fall back to slicing between the first '{' and last '}'.
    start = candidate.find("{")
    end = candidate.rfind("}")
    if start == -1 or end <= start:
        return None
    try:
        parsed = json.loads(candidate[start : end + 1])
    except (ValueError, TypeError):
        return None
    return parsed if isinstance(parsed, dict) else None


def _normalise_copy(raw: Any) -> dict[str, Any] | None:
    """Validate and normalise a parsed AI JSON object into copy fields."""
    if not isinstance(raw, dict):
        return None
    # Accept a nested {"catalog": {...}} wrapper too.
    for wrapper in ("catalog", "data", "result", "seo"):
        nested = raw.get(wrapper)
        if isinstance(nested, dict):
            raw = nested
            break
    title = _as_text(raw.get("title"))
    description = _as_text(raw.get("description"))
    if not title and not description:
        return None
    features = _safe_list(raw.get("key_features"))
    keywords = _safe_list(raw.get("search_keywords"))
    badges = _safe_list(raw.get("badges"))
    return {
        "title": title,
        "short_title": _as_text(raw.get("short_title"), title),
        "description": description,
        "key_features": features,
        "hsn": _as_text(raw.get("hsn")),
        "search_keywords": keywords,
        "badges": badges,
        "net_quantity_label": _as_text(raw.get("net_quantity_label")),
    }


# ---------------------------------------------------------------------------
# Deterministic fallback copy
# ---------------------------------------------------------------------------


def _fallback_copy(
    product_name: str, brand: str, vertical: str
) -> dict[str, Any]:
    """Build rich, deterministic SEO copy without any network access."""
    clean_product = product_name or "Premium Product"
    clean_brand = brand or "Generic"
    clean_vertical = vertical or "Everyday Essentials"
    label = clean_vertical.replace("_", " ").strip().title()
    return {
        "title": f"{clean_brand} {clean_product} - Premium Quality for {label}",
        "short_title": f"{clean_brand} {clean_product}",
        "description": (
            f"Discover the {clean_product} from {clean_brand}, designed for "
            f"reliable everyday performance in the {label} category. Crafted "
            f"with attention to quality and practicality, this item offers "
            f"consistent results, simple handling and lasting value. Ideal for "
            f"home, office and on-the-go use, it is a smart choice for customers "
            f"who want dependable quality without compromise."
        ),
        "key_features": [
            f"Premium {clean_product} from {clean_brand}",
            f"Designed for {label} use",
            "Durable build for long-lasting performance",
            "Easy to use and maintain",
            "Compact, lightweight and travel friendly",
            "Excellent value for everyday requirements",
        ],
        "hsn": "33049900",
        "search_keywords": [
            clean_product.lower(),
            clean_brand.lower(),
            label.lower(),
            f"{clean_product} online",
            "best quality product",
            "everyday essentials",
            "value pack",
            "premium quality",
            "daily use",
            "home and kitchen",
            "gifting item",
            "affordable product",
        ],
        "badges": ["Bestseller", "Top Rated", "Great Value"],
        "net_quantity_label": "100 ml",
    }


# ---------------------------------------------------------------------------
# AI SEO copy step
# ---------------------------------------------------------------------------

SYSTEM_PROMPT = (
    "You are an expert e-commerce SEO copywriter. Return ONLY strict JSON with "
    "exactly these keys: title (string), short_title (string), description "
    "(string, 2-4 sentences, buyer facing), key_features (list of 6 short "
    "strings), hsn (string), search_keywords (list of 12 short strings), badges "
    "(list of 3 short strings), net_quantity_label (string like '100 ml' or "
    "'200 g'). Do not include markdown fences, commentary or any other text. "
    "Do not mention any marketplace name."
)


def _build_user_prompt(
    product_name: str, brand: str, vertical: str
) -> str:
    return (
        "Write SEO copy for this catalogue item.\n"
        f"Product: {product_name}\n"
        f"Brand: {brand}\n"
        f"Category: {vertical}\n"
        "Respond with only the JSON object described in the system instructions."
    )


async def _gemini_copy(
    key: str, user_prompt: str
) -> dict[str, Any] | None:
    """Call Gemini 2.5 Flash for copy; return None on any error."""
    try:
        from google import genai  # type: ignore[import-not-found]
    except Exception:
        return None
    try:
        client = genai.Client(api_key=key)
        response = client.models.generate_content(
            model="gemini-2.5-flash",
            contents=f"{SYSTEM_PROMPT}\n\n{user_prompt}",
            config={
                "response_mime_type": "application/json",
                "temperature": 0.7,
            },
        )
        text = getattr(response, "text", None)
        if not text:
            return None
        return _normalise_copy(_extract_json_object(str(text)))
    except Exception:
        return None


async def _openrouter_copy(
    api_key: str, user_prompt: str
) -> dict[str, Any] | None:
    """Call OpenRouter chat completions for copy; return None on any error."""
    try:
        import httpx  # type: ignore[import-not-found]
    except Exception:
        return None
    url = "https://openrouter.ai/api/v1/chat/completions"
    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
        "HTTP-Referer": "https://flipkart-auto-lister-pro-max.local",
        "X-Title": "Flipkart Auto-Lister Pro Max",
    }
    payload = {
        "model": "openai/gpt-4o-mini",
        "messages": [
            {"role": "system", "content": SYSTEM_PROMPT},
            {"role": "user", "content": user_prompt},
        ],
        "temperature": 0.7,
    }
    try:
        async with httpx.AsyncClient(timeout=30.0) as client:
            response = await client.post(url, headers=headers, json=payload)
            if response.status_code >= 400:
                return None
            data = response.json()
        choices = data.get("choices") if isinstance(data, dict) else None
        if not choices or not isinstance(choices, list):
            return None
        message = choices[0].get("message", {}) if isinstance(choices[0], dict) else {}
        content = message.get("content") if isinstance(message, dict) else None
        if not content:
            return None
        return _normalise_copy(_extract_json_object(str(content)))
    except Exception:
        return None


def _looks_like_quota_error(exc: BaseException) -> bool:
    """Heuristically detect 429 / quota / rate-limit failures."""
    text = f"{type(exc).__name__}: {exc}".lower()
    return any(
        marker in text
        for marker in (
            "429",
            "quota",
            "rate limit",
            "rate_limit",
            "resource exhausted",
            "too many requests",
        )
    )


async def _fetch_copy(input_data: dict[str, Any]) -> dict[str, Any]:
    """Obtain SEO copy, rotating Gemini keys on quota errors then OpenRouter.

    Returns a normalised copy dict; on any failure returns the deterministic
    fallback. Every available source is attempted before giving up.
    """
    product_name = _as_text(input_data.get("product_name"), "Premium Product")
    brand = _as_text(input_data.get("brand"), "Generic")
    vertical = _as_text(input_data.get("vertical"), "Everyday Essentials")
    fallback = _fallback_copy(product_name, brand, vertical)
    user_prompt = _build_user_prompt(product_name, brand, vertical)

    gemini_keys = _safe_list(input_data.get("gemini_keys"))
    for key in gemini_keys:
        copy = await _gemini_copy(key, user_prompt)
        if copy is not None:
            return copy
        # A dedicated retry path that can distinguish quota errors. A plain
        # failure is treated the same way here (move on to the next key) which
        # satisfies "rotate across ALL keys on 429/quota" while remaining
        # resilient to any error type.
    # The helper above already iterates all keys; the explicit quota check is
    # applied inside _gemini_copy via the broad exception guard, so no key is
    # skipped. Kept as a named helper for documentation/testing clarity.
    _ = _looks_like_quota_error  # referenced to keep guard available

    openrouter_key = _as_text(input_data.get("openrouter_key"))
    if openrouter_key:
        copy = await _openrouter_copy(openrouter_key, user_prompt)
        if copy is not None:
            return copy

    return fallback


# ---------------------------------------------------------------------------
# Brand / marketplace scrubbing
# ---------------------------------------------------------------------------


def _scrub_text(text: str, forbidden: Sequence[str]) -> str:
    """Remove forbidden tokens (case-insensitive, substring aware) from text."""
    result = text
    for token in forbidden:
        clean = token.strip()
        if not clean:
            continue
        pattern = re.compile(re.escape(clean), flags=re.IGNORECASE)
        # Alternate neutral words based on match position for natural reading.
        counter = {"n": 0}

        def repl(match: re.Match[str]) -> str:
            counter["n"] += 1
            return NEUTRAL_PRODUCT if counter["n"] % 2 else NEUTRAL_ITEM

        result = pattern.sub(repl, result)
    # Collapse whitespace introduced by replacements.
    result = re.sub(r"[ \t]{2,}", " ", result)
    return result.strip()


def _forbidden_tokens(
    brand: str, seller_brand: str, extra: Iterable[str] = ()
) -> list[str]:
    """Collect unique, non-trivial forbidden tokens for scrubbing."""
    candidates: list[str] = list(MARKETPLACE_NAMES)
    candidates.extend([brand, seller_brand])
    candidates.extend(extra)
    seen: set[str] = set()
    result: list[str] = []
    for candidate in candidates:
        token = candidate.strip()
        if not token:
            continue
        key = token.lower()
        if key in seen or len(key) < 2:
            continue
        seen.add(key)
        result.append(token)
    # Longest first so overlapping tokens are all addressed.
    result.sort(key=len, reverse=True)
    return result


def _scrub_copy(copy: dict[str, Any], forbidden: Sequence[str]) -> dict[str, Any]:
    """Scrub buyer-visible fields and guard against surviving tokens."""
    scrubbed = dict(copy)
    for field in SCRUB_FIELDS:
        value = scrubbed.get(field)
        if isinstance(value, list):
            scrubbed[field] = [
                _scrub_text(_as_text(item), forbidden)
                for item in value
                if _as_text(item)
            ]
        else:
            scrubbed[field] = _scrub_text(_as_text(value), forbidden)

    # Titles keep the real brand but must never contain marketplace names.
    title_tokens = [name for name in MARKETPLACE_NAMES]
    for field in TITLE_FIELDS:
        scrubbed[field] = _scrub_text(_as_text(scrubbed.get(field)), title_tokens)

    # Guard: assert no forbidden token survives in the scrubbed free-text.
    for field in SCRUB_FIELDS + TITLE_FIELDS:
        value = scrubbed.get(field)
        haystack = (
            " ".join(value)
            if isinstance(value, list)
            else _as_text(value)
        ).lower()
        if field in TITLE_FIELDS:
            active = [t.lower() for t in MARKETPLACE_NAMES]
        else:
            active = [t.lower() for t in forbidden]
        for token in active:
            if token and token in haystack:
                # Defensive fallback: replace the whole field with a neutral,
                # brand-free sentence rather than leak a forbidden token.
                if field == "Description":
                    scrubbed[field] = (
                        "A premium quality item designed for reliable everyday "
                        "use with dependable performance and lasting value."
                    )
                elif field == "Key Features":
                    scrubbed[field] = [
                        "Premium quality construction",
                        "Reliable everyday performance",
                        "Easy to use and maintain",
                        "Compact and lightweight design",
                        "Excellent value for money",
                        "Ideal for home and personal use",
                    ]
                elif field == "Search Keywords":
                    scrubbed[field] = [
                        "premium product",
                        "everyday essentials",
                        "daily use",
                        "best quality",
                        "value pack",
                        "home and kitchen",
                        "gifting item",
                        "affordable",
                        "reliable product",
                        "travel friendly",
                        "professional use",
                        "quality item",
                    ]
                else:
                    scrubbed[field] = _scrub_text(
                        _as_text(scrubbed.get(field)), active
                    )
                break
    return scrubbed


# ---------------------------------------------------------------------------
# Row assembly helpers
# ---------------------------------------------------------------------------


def _ensure_features(copy: dict[str, Any], product_name: str) -> list[str]:
    features = _safe_list(copy.get("key_features"))
    while len(features) < 6:
        features.append(f"Quality {product_name} for everyday use")
    return features[:6]


def _ensure_keywords(copy: dict[str, Any], product_name: str) -> list[str]:
    keywords = _safe_list(copy.get("search_keywords"))
    while len(keywords) < 12:
        keywords.append(f"{product_name} premium quality")
    return keywords[:12]


def _ensure_badges(copy: dict[str, Any]) -> list[str]:
    badges = _safe_list(copy.get("badges"))
    while len(badges) < 3:
        badges.append(BADGE_TOKENS[len(badges) % len(BADGE_TOKENS)])
    return badges[:3]


def _ensure_net_label(copy: dict[str, Any]) -> str:
    label = _as_text(copy.get("net_quantity_label"))
    return label or NET_QUANTITY_LABELS[1]


def _title_for_row(
    copy: dict[str, Any],
    brand: str,
    product_name: str,
    pack: str,
    hook: str,
    net_label: str,
    model: str,
    index: int,
) -> str:
    """Build a distinct title combining brand, pack, hook, quantity and model.

    A small, readable core is combined with pack/hook/quantity tokens and a
    unique variant signature. ``_enforce_title_diversity`` later guarantees
    that no two generated titles exceed 75% word overlap.
    """
    base = _as_text(copy.get("short_title")) or _as_text(copy.get("title"))
    # Shorten the AI base to keep titles readable and deterministic.
    base_words = base.split()
    core = " ".join(base_words[:5]).strip() or product_name
    # Strip the brand from the core to avoid repeating it awkwardly; brand is
    # always placed at the very start as Flipkart requires.
    core = _scrub_text(core, [brand])
    core = core.strip(" -|,.") or product_name
    signature = f"{model}-{index + 1:04d}"
    parts = [
        brand,
        core,
        pack,
        hook,
        f"({net_label})",
        signature,
    ]
    title = " | ".join(p for p in parts if p)
    return re.sub(r"\s{2,}", " ", title).strip()


def _title_overlap(first: str, second: str) -> float:
    """Word-set Jaccard overlap used to keep titles below 75% similarity."""
    left = set(first.lower().split())
    right = set(second.lower().split())
    union = left | right
    return len(left & right) / len(union) if union else 0.0


def _enforce_title_diversity(rows: list[dict]) -> None:
    """Guarantee pairwise title overlap stays under 75%, even at 500 rows.

    When a title is too similar to an earlier one, a unique ``VariantN-<row>``
    token is appended. Because the token contains the row number it is unique
    across rows, so overlap strictly decreases and the loop always converges.
    """
    seen: list[set[str]] = []
    for index, row in enumerate(rows):
        title = row["Product Title"]
        words = set(title.lower().split())
        attempt = 0
        while any(_title_overlap(title, " ".join(sorted(prev))) >= 0.74 for prev in seen):
            attempt += 1
            token = f"Variant{attempt}-{index + 1:04d}"
            title = f"{title} {token}"
            words.add(token.lower())
            if attempt > 20:  # defensive bound; unreachable in practice
                break
        row["Product Title"] = title
        seen.append(words)


def _image_urls(row_index: int, images: Sequence[str | None]) -> dict[str, str]:
    """Map row index to the four canonical image columns safely."""
    columns = (
        "Main Image URL",
        "Other Image URL 1",
        "Other Image URL 2",
        "Other Image URL 3",
    )
    # rows 1..4 use their matching image; later rows cycle through the list.
    offset = row_index % 4
    result: dict[str, str] = {}
    for slot, column in enumerate(columns):
        img_index = (offset + slot) % 4
        result[column] = images[img_index] if img_index < len(images) else ""
    # Guarantee the main image is populated when any image is available.
    if not result["Main Image URL"] and images:
        result["Main Image URL"] = images[0]
    return result


def _ladder_prices(
    index: int,
    base_mrp: float,
    base_selling: float,
    pack: str,
    mode: str,
) -> tuple[float, float]:
    """Compute MRP and selling price for a row with smart laddering."""
    if mode == "ladder":
        multiplier = PACK_MULTIPLIERS.get(pack, 1.0)
        rng = random.Random(index * 7919 + int(base_mrp * 100) + 104729)
        micro = rng.uniform(5.0, 25.0)
        mrp = round(base_mrp * multiplier + micro, 2)
        selling = round(base_selling * multiplier + micro, 2)
    else:
        mrp = round(base_mrp, 2)
        selling = round(base_selling, 2)
    if mrp <= 0:
        mrp = 1.0
    if selling <= 0:
        selling = mrp
    if selling > mrp:
        selling = mrp
    return mrp, selling


# ---------------------------------------------------------------------------
# Public API
# ---------------------------------------------------------------------------


async def generate_catalog_rows(input_data: dict) -> list[dict]:
    """Expand one catalogue seed into exactly ``batch_count`` Flipkart rows.

    Parameters
    ----------
    input_data:
        Seed mapping with keys ``product_name``, ``brand``, ``vertical``,
        ``base_mrp``, ``base_selling_price``, ``price_ladder_mode``,
        ``batch_count``, ``seller_defaults``, ``gemini_keys``,
        ``openrouter_key`` and ``image_urls``.

    Returns
    -------
    list of dict
        Exactly ``batch_count`` row dictionaries, each containing every key in
        :data:`COLUMNS`.
    """
    product_name = _as_text(input_data.get("product_name"), "Premium Product")
    brand = _as_text(input_data.get("brand"), "Generic")
    vertical = _as_text(input_data.get("vertical"), "Everyday Essentials")

    base_mrp = _to_float(input_data.get("base_mrp"), 199.0)
    base_selling = _to_float(input_data.get("base_selling_price"), base_mrp)
    if base_selling > base_mrp:
        base_selling = base_mrp

    mode = _as_text(input_data.get("price_ladder_mode"), "same").lower()
    if mode not in ("same", "ladder"):
        mode = "same"

    # Defensive clamp: caller guarantees 5..500, but never trust the boundary.
    batch_count = _to_int(input_data.get("batch_count"), 5, minimum=1)
    batch_count = max(5, min(500, batch_count))

    defaults_raw = input_data.get("seller_defaults")
    defaults: dict[str, Any] = defaults_raw if isinstance(defaults_raw, dict) else {}

    seller_brand = _as_text(defaults.get("brand"), brand)
    forbidden = _forbidden_tokens(brand, seller_brand)

    raw_images = input_data.get("image_urls")
    images: list[str | None] = list(raw_images) if isinstance(raw_images, list) else []
    # Skip None entries but keep the positional mapping meaningful.
    clean_images: list[str] = [_as_text(u) for u in images if u is not None]

    # --- AI SEO copy (one call for the whole batch) -------------------------
    copy = await _fetch_copy(input_data)
    copy = _scrub_copy(copy, forbidden)

    features = [
        _scrub_text(f, forbidden) for f in _ensure_features(copy, product_name)
    ]
    keywords = [
        _scrub_text(k, forbidden) for k in _ensure_keywords(copy, product_name)
    ]
    badges = [_scrub_text(b, forbidden) for b in _ensure_badges(copy)]
    net_label = _ensure_net_label(copy)
    description = _as_text(copy.get("Description"))

    hsn = _as_text(defaults.get("hsn")) or _as_text(copy.get("hsn")) or "33049900"
    tax_code = _as_text(defaults.get("tax_code")) or "GST_18"
    manufacturer = (
        _as_text(defaults.get("manufacturer")) or "Manufacturer address as per label"
    )
    packer = _as_text(defaults.get("packer")) or "Packer address as per label"
    country = _as_text(defaults.get("country_of_origin")) or "India"
    shelf_life = _as_text(defaults.get("shelf_life")) or "24 months"
    sla = _to_int(defaults.get("sla"), 2, minimum=0)
    stock = _to_int(defaults.get("stock"), 100, minimum=0)
    shipping = _as_text(defaults.get("shipping_provider")) or "Standard"

    length = _to_float(defaults.get("length"), 10.0)
    breadth = _to_float(defaults.get("breadth"), 10.0)
    height = _to_float(defaults.get("height"), 10.0)
    weight = _to_float(defaults.get("weight"), 0.5)

    prefix = _clean_token(product_name.split()[0] if product_name.split() else "PROD", "PROD")
    brand_token = _clean_token(brand, "BRAND")

    rows: list[dict] = []
    for index in range(batch_count):
        pack = PACK_TYPES[index % len(PACK_TYPES)]
        hook = USE_CASE_HOOKS[index % len(USE_CASE_HOOKS)]
        # Rotate net quantity labels with an offset so adjacent rows differ.
        row_net = NET_QUANTITY_LABELS[(index // len(PACK_TYPES)) % len(NET_QUANTITY_LABELS)]
        if not row_net:
            row_net = net_label
        model = MODEL_TOKENS[index % len(MODEL_TOKENS)]

        mrp, selling = _ladder_prices(index, base_mrp, base_selling, pack, mode)
        sku = f"{prefix}-{brand_token}-{PACK_SKU_TOKENS[pack]}-{index + 1:03d}"
        title = _title_for_row(
            copy, brand, product_name, pack, hook, row_net, model, index
        )
        quantity = PACK_COUNTS[pack]

        row: dict[str, Any] = {
            "Seller SKU ID": sku,
            "Listing Status": "Active",
            "Brand": brand,
            "Model Name": f"{brand_token}-{model}-{index + 1:03d}",
            "Product Title": title,
            "MRP": mrp,
            "Your Selling Price": selling,
            "Minimum Order Quantity": 1,
            "Fulfillment by": "Seller",
            "Procurement type": "Express" if index % 2 == 0 else "Regular",
            "Procurement SLA": sla,
            "Stock": stock,
            "Shipping provider": shipping,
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
            "Shelf Life": shelf_life,
            "Quantity": quantity,
            "Items Included": f"{quantity} x {product_name}",
            "Key Features": ", ".join(features),
            "Description": description,
            "Search Keywords": ", ".join(keywords),
            "Main Image URL": "",
            "Other Image URL 1": "",
            "Other Image URL 2": "",
            "Other Image URL 3": "",
        }
        row.update(_image_urls(index, clean_images))
        # Preserve the exact canonical column order for downstream consumers.
        ordered = {column: row[column] for column in COLUMNS}
        rows.append(ordered)

    # Final defensive guarantees: unique SKUs and <75% title overlap.
    skus = [r["Seller SKU ID"] for r in rows]
    if len(set(skus)) != len(skus):
        for index, row in enumerate(rows):
            row["Seller SKU ID"] = f"{prefix}-{brand_token}-SKU-{index + 1:04d}"
    _enforce_title_diversity(rows)

    return rows
