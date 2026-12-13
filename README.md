# ListFlow AI — Flipkart Bulk Lister

Production-ready, zero-stall bulk listing system:

- **`backend/`** — FastAPI + Playwright service for Railway. Real AI studio photography, permanent `.jpg` hosting, 5–500 unique catalogue rows, official Flipkart template mapping and bulk upload.
- **`src/` + `android/`** — lightweight Capacitor client. Ships with the live Railway URL, auto-connects on launch, falls back to an on-device catalogue generator when the cloud is asleep, and embeds one unified Flipkart Seller browser that auto-fills the downloaded Excel template.

## Architecture

```
Mobile app  ──POST /api/flipkart/sync-cookies──▶  Railway backend
            ──POST /api/jobs/bulk-list──────────▶  (background job)
            ──GET  /api/jobs/{job_id}───────────▶  live 5-stage progress
                                                   │
                          ┌────────────────────────┼─────────────────────────┐
                          ▼                        ▼                         ▼
                   studio_images.py          ai_catalog.py            flipkart_bot.py
                Fal → Gemini → Pillow      Gemini/OpenRouter       Playwright storage state
                ImgBB → catbox → uguu      collision-free SKUs      template download + upload
                          └────────────────────────┼─────────────────────────┘
                                                   ▼
                                          template_mapper.py
                                   official .xls/.xlsx fuzzy column mapping
```

### Five server stages

1. Render four distinct `1200×1200` RGB studio JPEGs (quality 95, Lanczos). Styles: studio hero on pure `#FFFFFF`, 45° editorial on warm stone/wood, benefits infographic, Indian lifestyle scene with bokeh.
2. Host every JPEG permanently: ImgBB → catbox.moe → uguu.se. Unhosted files are still served from `/files/` so the pipeline never stalls.
3. Launch headless Chromium with the saved `storage_state.json`, navigate Seller Hub → Listings → Add Listing → Add Bulk Listings, dismiss modals, detect gated brands and download the official blank template. A canonical blank template is generated locally if Flipkart's download cannot be reached.
4. Build 5–500 QC-safe variations: rotating pack configurations and use-case hooks, unique SKU/model/style codes, <70% pairwise title similarity, per-row bullets/description/keywords, `same`/`ladder` pricing with deterministic ₹5–₹35 micro-steps, strict brand/marketplace scrubbing, and per-listing unique image URLs. Rows are written into the official template while hidden metadata rows are preserved.
5. Upload the filled workbook through Flipkart's bulk upload file input, capture a confirmation screenshot and expose the `.xlsx` for download.

## Deploy to Railway

The production backend is already deployed:

**https://listflow-ai-api-production.up.railway.app** — [`/api/health`](https://listflow-ai-api-production.up.railway.app/api/health) reports Playwright readiness, the preview engine and saved login state. This URL is the built-in default in `src/main.js`, so the app needs no manual connect.

To deploy your own copy:

1. Create a new Railway service from this repo; the root `railway.json` builds `backend/Dockerfile`.
2. The image is `mcr.microsoft.com/playwright/python:v1.48.0-jammy`, so Chromium and its shared libraries are preinstalled. `$PORT` defaults to `8000`.
3. Set a persistent volume at `/app/data` if you want storage state, jobs and outputs to survive redeploys.
4. Open `https://<your-app>/api/health` — it reports Playwright readiness and whether a login session is saved.
5. Change `DEFAULT_SERVER_URL` in `src/main.js` if you want your own instance preconfigured.

## Mobile app

```bash
pnpm install
pnpm run build          # bundles src/ -> dist/
pnpm run cap:sync      # copies dist/ into android/ and installs the native bridge
pnpm run cap:open      # open in Android Studio
```

Launch the app — it auto-connects to the built-in Railway URL and shows **Cloud connected ✓** (or **Offline mode** when the dyno is asleep). The URL box lives inside the **⚙️** sheet; there is nothing to type on first launch.

Save the **Brand & seller profile** once (brand, trademark, GST, HSN, country, stock) and it collapses into a summary pill for every future listing. Add up to six photos, pick **how many listings** you want (5, 10, 25, 50, 100, 200, 500 or a custom 5–500), name the product, enter **MRP (₹)** and **Selling Price (₹)** side by side, then choose **Same Price** or **Smart Price Ladder**. Tap **✨ Generate Smart Listings**:

- **Online:** the backend detects category/colour/fabric, writes SEO copy, hosts photos, expands apparel into S–XXL rows and generates N unique listings with unique SKU, model, title, bullets, description, keywords and four per-listing `.jpg` URLs.
- **Offline:** `src/local-catalog.js` builds the same 5–500 unique rows, SKUs, model codes, bullets, descriptions, keywords and price ladders on the phone. Photos stay attached in the preview but their public URLs stay blank until the cloud is reachable; `Run server auto-list` regenerates online first so Playwright gets hosted images.

The preview shows every ready row with its SKU, model name, size, MRP, selling price and hosted image links. **🚀 Open Flipkart Seller & Auto-Fill** opens the in-app Flipkart browser with a sticky control bar:

- **📋 Auto-Fill Brand / Step** writes your saved brand and clicks Check Brand / Continue.
- **⚡ Auto-Fill Excel Template** captures Flipkart's `.xlsx` download (https, `blob:` or `data:`) through a native `DownloadListener` + JS hook, fills all N rows, and saves `Flipkart_Filled_Catalog.xlsx` into `Downloads/` with a notification. It can also pick an already-downloaded template from storage.
- **← Back** returns to the generator.

The desktop overlay handoff is still available when no native bridge exists; **Run server auto-list** starts the Playwright job instead.

The **⚙️** sheet holds the server URL and the AI keys (5 Gemini, OpenRouter, ImgBB, optional Fal.ai). Flipkart login now lives only inside the unified in-app browser; when it closes, cookies are exported through `FlipkartBridge.getFlipkartCookies()` and synced to `/api/flipkart/sync-cookies` for server auto-list.

Keys and the seller profile live only in the device's `localStorage`. Apparel grouping and progress are real server state — the app polls `GET /api/jobs/{job_id}` every 1.5 s and has no simulated timers.

## API

| Endpoint | Purpose |
| --- | --- |
| `GET /api/health` | Status, Playwright readiness, saved login session |
| `POST /api/preview/generate` | Smart listing: hosts photos, AI/deterministic attributes, apparel S–XXL expansion, returns preview rows + `catalog_id` |
| `GET /api/preview/{catalog_id}` | Stored catalogue, used by the Flipkart overlay handoff |
| `GET /api/preview/latest` | Most recent catalogue, for overlay sessions that already saved the server URL |
| `GET /api/images/variant/{catalog_id}/{row}/{slot}.jpg` | Unique per-listing 1200×1200 image variation, rendered deterministically and cached |
| `POST /api/catalog/{catalog_id}/fill-template` | Upload a blank Flipkart `.xlsx`; returns the filled workbook (optional `rows_json` for offline catalogues) |
| `POST /api/flipkart/sync-cookies` | `{cookies: [...]}` or `"a=b; c=d"` → Playwright storage state + login verification |
| `POST /api/jobs/bulk-list` | Starts background job, returns `job_id` |
| `GET /api/jobs/{job_id}` | Progress, stage logs, studio previews, screenshot URL, filled `.xlsx` URL |
| `GET /files/{name}` | Generated JPEGs, screenshots and workbooks |

`bulk-list` also accepts `mode: "template_only"` with `blank_template_base64` when you already downloaded a blank template yourself, `skip_upload: true` to produce a workbook without contacting Flipkart, and `catalog_rows` to use the smart-preview rows verbatim.

### Smart listings and public images

`/api/preview/generate` accepts `batch_count` (5–500), `base_mrp`, `selling_price` and `price_ladder_mode` (`same` or `ladder`) and returns `rows` (full Flipkart columns), `display_rows` (preview cards), `sizes`, `group_id`, `price_ladder_mode`, `batch_count`, `image_urls`, `variant_base_url` and `detected` attributes. In `same` mode the seller's exact MRP and selling price are used on every row. In `ladder` mode multi-pack rows scale proportionally and each row gets a deterministic ₹5–₹35 micro-step, never above MRP; apparel size rows ladder upward from the selling price. Apparel keywords (shirt, kurti, saree, jeans, dress, top, …) cycle S/M/L/XL/XXL across rows sharing one `Group ID`, so Flipkart groups them as one product.

Photos are uploaded to ImgBB when a key is present, then catbox.moe, then uguu.se. If every external host is unreachable, the backend falls back to its own public `/files/{name}.jpg` URL (`public_base_url`). Every listing then gets four unique per-listing image variations served from `/api/images/variant/...` (frame fill 78–88%, micro offset, palette and lighting differ per row), so 500 listings never share an image hash and no image column is blank when photos were supplied.

## Flipkart overlay (one smart bar)

The **ListFlow AI** userscript lives at `tools/overlay/` and is bundled by `pnpm run build` to `dist/flipkart-overlay.user.js` (SheetJS included). Install it in Tampermonkey/Violentmonkey (desktop Chrome/Firefox, or Kiwi/Firefox on Android) and open `seller.flipkart.com`.

1. **Blue** — “Tap Download template on Flipkart”. Nothing is intercepted yet.
2. **Amber** — the download is captured in memory, the real header row and image columns are located, and values are written into the original workbook kept under its exact filename.
3. **Emerald** — “`<Original_Filename>.xlsx` Ready!” The filled `File` is armed. Tapping Flipkart's Upload filled template attaches it via `DataTransfer` + `input`/`change` events, then disarms so it never double-fires.
4. **Green** — “File attached! Tap Send to QC on Flipkart”.

The fill engine (`tools/overlay/fill.js`) holds all mapping logic, so it is unit-tested in Node independently of the browser. It maps `Model Name`, SKU, title, MRP, selling price, bullets, description, keywords and each row's own `Main Image URL` / `Other Image URL 1..3`. It never creates sheets, never renames them, keeps hidden sheets hidden, and never overwrites instruction rows above the header.

> The overlay is a convenience for desktop/manual runs. The Railway Playwright job is the primary path and also works from the phone. Flipkart's native login WebView is separate from the Capacitor WebView, so app JavaScript cannot inject the overlay into that page — hence the userscript.

## Verification

```bash
python3 -m py_compile backend/*.py      # syntax
python backend/verify_variations.py     # 500-row uniqueness + image variant hashes
python backend/verify_template_fill.py  # 500 rows into a real template
pnpm run test:fill && pnpm run test:local
pnpm run build                          # web bundle
pnpm exec cap sync android              # native sync (needs Android SDK/Java)
cd android && gradle assembleDebug      # APK (CI workflow does this)
```

`backend/main.py` imports heavy modules defensively: a missing optional dependency degrades to a local fallback and is reported in `/api/health` instead of crashing the server.

## Notes

- External generation (Fal.ai, Gemini, ImgBB) requires your own API keys. With no keys, the deterministic Pillow compositor and local file serving still produce all four images and a complete workbook.
- Flipkart changes selectors and gated-category rules frequently. The bot tries multiple URLs/text variants with hard timeouts and always falls back to a canonical blank template so a job can never hang forever; gated brands are surfaced as a warning.
- This tool automates your own Seller Hub account. Use it in line with Flipkart's terms and keep your session cookies private.
