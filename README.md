# Flipkart Auto-Lister Pro Max

Production-ready, zero-stall bulk listing system:

- **`backend/`** — FastAPI + Playwright service for Railway. Real AI studio photography, permanent `.jpg` hosting, 5–500 unique catalogue rows, official Flipkart template mapping and bulk upload.
- **`src/` + `android/`** — lightweight Capacitor client. 1-tap Flipkart session sync through a native WebView bridge, live server-progress polling, no DOM auto-clicking and no fake timers on the phone.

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
4. Build 5–500 QC-safe variations (pack types, hooks, net-quantity labels, <75% title overlap, collision-free SKUs, `same`/`ladder` pricing, strict brand/marketplace scrubbing) and write them into the official template, preserving hidden metadata rows.
5. Upload the filled workbook through Flipkart's bulk upload file input, capture a confirmation screenshot and expose the `.xlsx` for download.

## Deploy to Railway

1. Create a new Railway service from this repo; Railway detects `backend/Dockerfile` via `backend/railway.json`.
2. The image is `mcr.microsoft.com/playwright/python:v1.48.0-jammy`, so Chromium and its shared libraries are preinstalled. `$PORT` defaults to `8000`.
3. Set a persistent volume at `/app/data` if you want storage state, jobs and outputs to survive redeploys.
4. Open `https://<your-app>/api/health` — it reports Playwright readiness and whether a login session is saved.

## Mobile app

```bash
pnpm install
pnpm run build          # bundles src/ -> dist/
pnpm run cap:sync      # copies dist/ into android/ and installs the native bridge
pnpm run cap:open      # open in Android Studio
```

Enter the Railway URL at the top, tap **Connect**, then use **1-Tap Login & Sync Flipkart Session**. The native login window loads `seller.flipkart.com` with desktop UA; **Save & Sync Session to Server** exports cookies through `FlipkartBridge.getFlipkartCookies()` and POSTs them to the backend.

Keys (5 Gemini, OpenRouter, ImgBB, optional Fal.ai) and seller defaults live only in the device's `localStorage`. The app polls `GET /api/jobs/{job_id}` every 1.5 s — there are no simulated countdowns.

## API

| Endpoint | Purpose |
| --- | --- |
| `GET /api/health` | Status, Playwright readiness, saved login session |
| `POST /api/flipkart/sync-cookies` | `{cookies: [...]}` or `"a=b; c=d"` → Playwright storage state + login verification |
| `POST /api/jobs/bulk-list` | Starts background job, returns `job_id` |
| `GET /api/jobs/{job_id}` | Progress, stage logs, studio previews, screenshot URL, filled `.xlsx` URL |
| `GET /files/{name}` | Generated JPEGs, screenshots and workbooks |

`bulk-list` also accepts `mode: "template_only"` with `blank_template_base64` when you already downloaded a blank template yourself, and `skip_upload: true` to produce a workbook without contacting Flipkart.

## Optional manual upload fallback (safe)

The server-side Playwright upload is the primary path. If you prefer to attach the workbook yourself, the filled download keeps the original Flipkart template filename (e.g. `Flipkart_Listing_Template.xlsx`) so it is easy to recognise.

On a desktop browser only, you can install [`tools/flipkart-manual-attach.user.js`](tools/flipkart-manual-attach.user.js) in Tampermonkey/Violentmonkey and open `seller.flipkart.com`. It adds an **“📎 Attach filled .xlsx”** button beside Flipkart's own file input. You pick the workbook; the script places it into that input and then stops. It never patches `HTMLInputElement.prototype.click`, never auto-clicks Flipkart's Upload button and never runs retry timers — you press Upload yourself.

This helper is intentionally **not** part of the Capacitor app: the Flipkart login runs in a separate native WebView, so app JavaScript cannot script that page. That is exactly why the mapping and upload happen on the Railway backend.

## Verification

```bash
python3 -m py_compile backend/*.py      # syntax
pnpm run build                          # web bundle
pnpm exec cap sync android              # native sync (needs Android SDK/Java)
cd android && gradle assembleDebug      # APK (CI workflow does this)
```

`backend/main.py` imports heavy modules defensively: a missing optional dependency degrades to a local fallback and is reported in `/api/health` instead of crashing the server.

## Notes

- External generation (Fal.ai, Gemini, ImgBB) requires your own API keys. With no keys, the deterministic Pillow compositor and local file serving still produce all four images and a complete workbook.
- Flipkart changes selectors and gated-category rules frequently. The bot tries multiple URLs/text variants with hard timeouts and always falls back to a canonical blank template so a job can never hang forever; gated brands are surfaced as a warning.
- This tool automates your own Seller Hub account. Use it in line with Flipkart's terms and keep your session cookies private.
