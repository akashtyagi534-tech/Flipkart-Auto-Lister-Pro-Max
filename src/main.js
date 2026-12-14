/**
 * ListFlow AI - mobile client (v2.3.4).
 *
 * Zero-config flow: the app ships with the live Railway URL, auto-connects on
 * launch and only exposes the URL inside Settings. If the server is asleep or
 * unreachable, "Generate Smart Listings" still produces rows, SKUs, SEO copy,
 * apparel sizes and price ladders locally.
 *
 * The Android in-app Flipkart browser captures the official template download,
 * fills it here (server first, SheetJS offline fallback) and hands the finished
 * workbook back to the native layer to save in Downloads.
 *
 * No fake timers: server jobs are polled from real GET /api/jobs responses.
 */

import { buildLocalCatalog } from './local-catalog.js';
import { fillWorkbook, lockTemplateFilename } from '../tools/overlay/fill.js';

const $ = (id) => document.getElementById(id);

const PREF_KEY = 'listflow-prefs-v2';
const DEFAULT_SERVER_URL = 'https://listflow-ai-api-production.up.railway.app';
const MAX_PHOTOS = 6;
const KEY_FIELDS = ['gemini-1', 'gemini-2', 'gemini-3', 'gemini-4', 'gemini-5', 'openrouter-key', 'imgbb-key', 'fal-key'];

const state = {
  prefs: {},
  photos: [],
  preview: null,
  jobId: null,
  poll: null,
  online: false,
  priceMode: 'same',
  batchCount: 5,
};

/* ------------------------------------------------------------------ utils */
function toast(message, kind = '') {
  const el = $('toast');
  el.textContent = message;
  el.className = `toast${kind ? ` ${kind}` : ''}`;
  el.hidden = false;
  clearTimeout(toast._timer);
  toast._timer = setTimeout(() => { el.hidden = true; }, 4400);
}

function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, (ch) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
  })[ch]);
}

function normaliseUrl(value) {
  let url = String(value || '').trim();
  if (!url) return '';
  if (!/^https?:\/\//i.test(url)) url = `https://${url}`;
  return url.replace(/\/+$/, '');
}

function baseUrl() {
  return normaliseUrl($('server-url').value) || DEFAULT_SERVER_URL;
}

function loadPrefs() {
  try {
    state.prefs = JSON.parse(localStorage.getItem(PREF_KEY) || '{}') || {};
  } catch (_) {
    state.prefs = {};
  }
}

function savePrefs() {
  try {
    localStorage.setItem(PREF_KEY, JSON.stringify(state.prefs));
  } catch (_) { /* private mode */ }
}

async function api(path, options = {}) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), options.timeout || 30000);
  try {
    const response = await fetch(`${baseUrl()}${path}`, {
      ...options,
      signal: controller.signal,
      headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    });
    if (!response.ok) {
      const text = await response.text();
      throw new Error(`Server ${response.status}: ${text.slice(0, 220)}`);
    }
    return await response.json();
  } catch (error) {
    if (error.name === 'AbortError') throw new Error('Server took too long to respond');
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

/* --------------------------------------------------------------- connection */
function setConnection(online, note) {
  state.online = online;
  const badge = $('conn-badge');
  badge.textContent = online ? 'Cloud connected ✓' : 'Offline mode';
  badge.className = `badge ${online ? 'badge-online' : 'badge-offline'}`;
  $('health-note').textContent = note;
}

async function connect(options = {}) {
  const { silent = false, timeout = 9000 } = options;
  if (!silent) $('health-note').textContent = 'Checking ListFlow cloud…';
  try {
    const health = await api('/api/health', { timeout });
    setConnection(
      true,
      `Playwright ${health.playwright_ready ? 'ready' : 'off'} · v${health.version || '2.2.0'}`,
    );
    state.prefs.serverUrl = baseUrl();
    savePrefs();
    return health;
  } catch (error) {
    setConnection(false, 'Cloud asleep — local generator ready');
    return null;
  }
}

$('btn-connect').addEventListener('click', async () => {
  const url = normaliseUrl($('server-url').value);
  if (url) {
    state.prefs.serverUrl = url;
    savePrefs();
  }
  const health = await connect();
  toast(health ? 'Connected to ListFlow cloud' : 'Server unreachable — offline mode is active', health ? 'ok' : 'bad');
});
$('server-url').addEventListener('keydown', (event) => { if (event.key === 'Enter') $('btn-connect').click(); });

/* ------------------------------------------------------------------ profile */
function readProfileForm() {
  return {
    brand: $('p-brand').value.trim(),
    trademark: $('p-trademark').value,
    gst: Number($('p-gst').value) || 0,
    hsn: $('p-hsn').value.trim(),
    country: $('p-country').value.trim() || 'India',
    stock: Number($('p-stock').value) || 100,
  };
}

function fillProfileForm(profile) {
  if (!profile) return;
  $('p-brand').value = profile.brand || '';
  $('p-trademark').value = profile.trademark || 'Registered';
  $('p-gst').value = profile.gst ?? 18;
  $('p-hsn').value = profile.hsn || '33049900';
  $('p-country').value = profile.country || 'India';
  $('p-stock').value = profile.stock ?? 100;
}

function renderProfile() {
  const profile = state.prefs.profile;
  const saved = Boolean(profile && profile.brand);
  $('profile-summary').hidden = !saved;
  $('profile-form').hidden = saved;
  $('profile-status').textContent = saved ? 'Saved' : 'Not saved';
  $('profile-status').className = `pill ${saved ? 'pill-green' : 'pill-muted'}`;
  if (saved) {
    $('brand-summary-text').textContent =
      `Brand: ${profile.brand} • GST: ${profile.gst}%${profile.trademark ? ` • ${profile.trademark}` : ''}`;
  }
}

$('btn-save-profile').addEventListener('click', () => {
  const profile = readProfileForm();
  if (!profile.brand) {
    toast('Brand name is required', 'bad');
    $('p-brand').focus();
    return;
  }
  state.prefs.profile = profile;
  state.prefs.listingBrand = profile.brand;
  $('listing-brand').value = profile.brand;
  savePrefs();
  renderProfile();
  toast('Brand profile saved once — reused for every listing', 'ok');
});

$('btn-edit-profile').addEventListener('click', () => {
  fillProfileForm(state.prefs.profile);
  $('profile-summary').hidden = true;
  $('profile-form').hidden = false;
  $('p-brand').focus();
});

function profileOrDefault() {
  return state.prefs.profile || {
    brand: '', trademark: 'Registered', gst: 18, hsn: '33049900',
    country: 'India', stock: 100,
  };
}

function activeBrand() {
  const typed = ($('listing-brand')?.value || '').trim();
  return typed || state.prefs.profile?.brand || 'TAN';
}

/* ------------------------------------------------------------------- photos */
function renderPhotos() {
  $('photo-count').textContent = `${state.photos.length}/${MAX_PHOTOS}`;
  $('thumbs').innerHTML = state.photos.map((src, index) => `
    <div class="thumb">
      <img src="${src}" alt="Product photo ${index + 1}" />
      ${index === 0 ? '<span class="thumb-cover">MAIN</span>' : ''}
      <button class="thumb-del" type="button" data-index="${index}" aria-label="Remove photo">✕</button>
    </div>`).join('');
}

function readPhoto(file) {
  return new Promise((resolve) => {
    const reader = new FileReader();
    reader.onerror = () => resolve(null);
    reader.onload = () => {
      const raw = String(reader.result || '');
      const image = new Image();
      image.onerror = () => resolve(raw || null);
      image.onload = () => {
        try {
          // Keep uploads small; the backend crops every photo to 1200x1200.
          const scale = Math.min(1, 1400 / Math.max(image.width, image.height));
          const canvas = document.createElement('canvas');
          canvas.width = Math.max(1, Math.round(image.width * scale));
          canvas.height = Math.max(1, Math.round(image.height * scale));
          canvas.getContext('2d').drawImage(image, 0, 0, canvas.width, canvas.height);
          resolve(canvas.toDataURL('image/jpeg', 0.9));
        } catch (_) {
          resolve(raw || null);
        }
      };
      image.src = raw;
    };
    reader.readAsDataURL(file);
  });
}

async function addPhotos(files) {
  const images = Array.from(files || []).filter((file) => file.type.startsWith('image/'));
  const room = MAX_PHOTOS - state.photos.length;
  if (room <= 0) {
    toast(`Maximum ${MAX_PHOTOS} photos`, 'bad');
    return;
  }
  if (images.length > room) toast(`Only ${MAX_PHOTOS} photos allowed`, 'bad');
  for (const file of images.slice(0, room)) {
    const data = await readPhoto(file);
    if (data) {
      state.photos.push(data);
      renderPhotos();
    }
  }
}

$('image-input').addEventListener('change', (event) => {
  addPhotos(event.target.files);
  event.target.value = '';
});

$('thumbs').addEventListener('click', (event) => {
  const button = event.target.closest('.thumb-del');
  if (!button) return;
  state.photos.splice(Number(button.dataset.index), 1);
  renderPhotos();
});

const dropzone = $('dropzone');
['dragenter', 'dragover'].forEach((name) => dropzone.addEventListener(name, (event) => {
  event.preventDefault();
  dropzone.classList.add('dragover');
}));
['dragleave', 'drop'].forEach((name) => dropzone.addEventListener(name, (event) => {
  event.preventDefault();
  dropzone.classList.remove('dragover');
}));
dropzone.addEventListener('drop', (event) => addPhotos(event.dataTransfer?.files));

/* ------------------------------------------------------------- price mode */
function clampCount(value) {
  const parsed = Math.round(Number(value));
  if (!Number.isFinite(parsed)) return 5;
  return Math.max(5, Math.min(500, parsed));
}

function setBatchCount(value, persist = true) {
  const count = clampCount(value);
  state.batchCount = count;
  $('batch-count').value = String(count);
  document.querySelectorAll('#count-chips .count-chip').forEach((button) => {
    button.classList.toggle('is-active', Number(button.dataset.count) === count);
  });
  if (persist) {
    state.prefs.batchCount = count;
    savePrefs();
  }
}

$('count-chips').addEventListener('click', (event) => {
  const button = event.target.closest('.count-chip');
  if (button) setBatchCount(button.dataset.count);
});

$('batch-count').addEventListener('change', () => {
  const raw = Math.round(Number($('batch-count').value));
  setBatchCount(raw);
  if (!Number.isFinite(raw) || raw !== state.batchCount) {
    toast(`Count set to ${state.batchCount} (allowed 5–500)`, 'bad');
  }
});

function setPriceMode(mode, persist = true) {
  state.priceMode = mode === 'ladder' ? 'ladder' : 'same';
  document.querySelectorAll('#price-mode .seg-btn').forEach((button) => {
    button.classList.toggle('is-active', button.dataset.mode === state.priceMode);
  });
  if (persist) {
    state.prefs.priceMode = state.priceMode;
    savePrefs();
  }
}

$('price-mode').addEventListener('click', (event) => {
  const button = event.target.closest('.seg-btn');
  if (button) setPriceMode(button.dataset.mode);
});

/* ------------------------------------------------------------- generate flow */
function setSkeleton(visible) {
  const box = $('gen-skeleton');
  box.hidden = !visible;
  if (visible) {
    box.innerHTML = '<div class="skeleton-row"></div><div class="skeleton-row"></div><div class="skeleton-row"></div>';
  }
}

function keyValues() {
  return {
    gemini: KEY_FIELDS.filter((id) => id.startsWith('gemini-')).map((id) => $(id).value.trim()).filter(Boolean),
    openrouter: $('openrouter-key').value.trim(),
    imgbb: $('imgbb-key').value.trim(),
    fal: $('fal-key').value.trim(),
  };
}

function readPrices() {
  const mrp = Number($('mrp').value);
  const selling = Number($('selling-price').value);
  if (!(mrp > 0)) throw new Error('MRP must be greater than zero');
  if (!(selling > 0)) throw new Error('Selling price must be greater than zero');
  if (selling > mrp) throw new Error('Selling price cannot be higher than MRP');
  return { mrp, selling };
}

function previewPayload() {
  const profile = profileOrDefault();
  const keys = keyValues();
  const { mrp, selling } = readPrices();
  const brand = activeBrand();
  return {
    product_name: $('product-name').value.trim(),
    brand,
    vertical: $('vertical').value.trim(),
    base_mrp: mrp,
    selling_price: selling,
    price_ladder_mode: state.priceMode,
    batch_count: state.batchCount,
    images_base64: state.photos,
    gemini_keys: keys.gemini,
    openrouter_key: keys.openrouter || null,
    imgbb_key: keys.imgbb || null,
    public_base_url: baseUrl(),
    display_image: state.photos[0] || '',
    seller_defaults: {
      brand,
      hsn: profile.hsn,
      gst_percent: profile.gst,
      tax_code: `GST_${Math.round(profile.gst)}`,
      country_of_origin: profile.country,
      stock: profile.stock,
      shelf_life: '24 months',
    },
  };
}

function validateGeneration() {
  const productName = $('product-name').value.trim();
  if (!productName) {
    toast('Enter a product name', 'bad');
    $('product-name').focus();
    return false;
  }
  if (state.photos.length === 0) {
    toast('Add at least one product photo', 'bad');
    return false;
  }
  try {
    readPrices();
  } catch (error) {
    toast(error.message, 'bad');
    return false;
  }
  return true;
}

async function generatePreviewOnline(payload) {
  return api('/api/preview/generate', {
    method: 'POST',
    body: JSON.stringify(payload),
    timeout: 180000,
  });
}

function usePreview(result, source) {
  state.preview = result;
  renderPreview(result);
  const count = result.rows.length;
  if (source === 'local') {
    toast(`Offline preview ready · ${count} row${count > 1 ? 's' : ''}`, 'ok');
    $('gen-status').textContent = result.hosting_warning;
  } else {
    toast(`Generated ${count} listing row${count > 1 ? 's' : ''}`, 'ok');
    $('gen-status').textContent = result.hosting_warning || 'Listings ready. Open Flipkart to fill the template.';
  }
}

$('btn-generate').addEventListener('click', async () => {
  if (!validateGeneration()) return;

  let payload;
  try {
    payload = previewPayload();
  } catch (error) {
    toast(error.message, 'bad');
    return;
  }

  $('btn-generate').disabled = true;
  setSkeleton(true);
  $('preview-card').hidden = true;
  $('gen-status').textContent =
    `Creating ${state.batchCount} unique listings & unique .jpg photo links…`;

  let result = null;
  try {
    result = await generatePreviewOnline(payload);
    setConnection(true, `Playwright ready · v${result.version || '2.2.0'}`);
  } catch (error) {
    // Local fallback keeps the app useful while Railway cold-starts or is down.
    setConnection(false, 'Cloud asleep — local generator ready');
    result = buildLocalCatalog(payload);
    $('gen-status').textContent = 'Cloud unreachable — listings generated on this phone.';
  } finally {
    setSkeleton(false);
    $('btn-generate').disabled = false;
  }

  usePreview(result, result.local ? 'local' : 'server');
});

function renderPreview(result) {
  $('preview-card').hidden = false;
  $('preview-count').textContent = `${result.rows.length} row${result.rows.length > 1 ? 's' : ''}`;
  const detected = result.detected || {};
  const mode = result.price_ladder_mode === 'ladder' ? 'Smart ladder' : 'Same price';
  $('preview-meta').textContent =
    `${detected.category || 'Catalogue'} · ${detected.color || '—'} · ${detected.fabric || '—'}` +
    (result.apparel ? ` · Group ${result.group_id}` : '') +
    ` · ${mode} · ${result.rows.length} unique${result.local ? ' · Offline' : ''}`;

  $('size-chips').innerHTML = (result.sizes || [])
    .map((size) => `<span class="size-chip">${escapeHtml(size)}</span>`)
    .join('');

  $('preview-rows').innerHTML = (result.display_rows || []).map((row) => {
    const images = Array.isArray(row.images) ? row.images.filter(Boolean) : [];
    const imageLinks = images.length
      ? images.map((url, index) => `
          <a class="pr-img-link" href="${escapeHtml(url)}" target="_blank" rel="noopener"
             title="${escapeHtml(url)}">${index === 0 ? 'MAIN' : index} .jpg</a>`).join('')
      : '<span class="pr-img-missing">Images upload when cloud reconnects</span>';
    return `
    <li class="preview-row">
      <img src="${escapeHtml(row.image || '')}" alt="" onerror="this.style.visibility='hidden'" />
      <div class="pr-body">
        <p class="pr-title">${escapeHtml(row.title)}</p>
        <p class="pr-meta">${escapeHtml(row.sku)}${row.model ? ` · ${escapeHtml(row.model)}` : ''}${row.size && row.size !== '—' ? ` · Size ${escapeHtml(row.size)}` : ''} · Stock ${escapeHtml(row.stock)}</p>
        <p class="pr-price-line">MRP ₹${escapeHtml(row.mrp)} → <strong>₹${escapeHtml(row.price)}</strong></p>
        <p class="pr-images">${imageLinks}</p>
      </div>
    </li>`;
  }).join('');

  $('preview-card').scrollIntoView({ behavior: 'smooth', block: 'start' });
}

/* ------------------------------------------------- in-app flipkart browser */
let activeCatalog = null;
let exactOriginalTemplateFilename = null;

function overlayHandoffUrl(preview) {
  const handoff = preview.local
    ? {
        s: baseUrl(),
        data: {
          catalog_id: preview.catalog_id,
          product_name: preview.product_name,
          brand: preview.brand,
          detected: preview.detected,
          sizes: preview.sizes,
          group_id: preview.group_id,
          image_urls: preview.image_urls || [],
          rows: preview.rows,
          price_ladder_mode: preview.price_ladder_mode,
        },
      }
    : { s: baseUrl(), c: preview.catalog_id };
  const packed = encodeURIComponent(JSON.stringify(handoff));
  return `https://seller.flipkart.com/?listflow=${packed}#listflow=${packed}`;
}

$('btn-open-flipkart').addEventListener('click', () => {
  if (!state.preview) return;
  activeCatalog = state.preview;
  const bridge = nativeBridge();
  if (bridge && typeof bridge.openFlipkartSeller === 'function') {
    try {
      bridge.openFlipkartSeller(JSON.stringify({
        catalog_id: activeCatalog.catalog_id,
        brand: activeBrand(),
        row_count: activeCatalog.rows.length,
      }));
      return;
    } catch (error) {
      toast(`Could not open the in-app browser: ${error.message}`, 'bad');
      return;
    }
  }
  // Desktop/web fallback: hand the catalogue to the userscript overlay.
  try {
    window.open(overlayHandoffUrl(activeCatalog), '_blank', 'noopener');
    toast('Flipkart opened. The desktop overlay will fill the template.', 'ok');
  } catch (error) {
    toast(`Could not open Flipkart: ${error.message}`, 'bad');
  }
});

/* ------------------------------------------------- template auto-fill */
function base64ToBytes(base64) {
  const raw = String(base64 || '').replace(/^data:[^,]*,/, '');
  const binary = atob(raw);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) {
    bytes[index] = binary.charCodeAt(index);
  }
  return bytes;
}

function bytesToBase64(bytes) {
  let binary = '';
  const chunk = 0x8000;
  for (let index = 0; index < bytes.length; index += chunk) {
    binary += String.fromCharCode.apply(null, bytes.subarray(index, index + chunk));
  }
  return btoa(binary);
}

async function fillTemplateOnServer(bytes, name, catalog) {
  const form = new FormData();
  form.append('template', new Blob([bytes]), name || 'Flipkart_Template.xlsx');
  form.append('rows_json', JSON.stringify(catalog.rows));
  form.append('filename', name || 'Flipkart_Template.xlsx');
  const response = await fetch(
    `${baseUrl()}/api/catalog/${encodeURIComponent(catalog.catalog_id)}/fill-template`,
    { method: 'POST', body: form },
  );
  if (!response.ok) {
    const detail = await response.text();
    throw new Error(`Server ${response.status}: ${detail.slice(0, 180)}`);
  }
  return response.blob();
}

function fillTemplateOffline(bytes, name, catalog) {
  const result = fillWorkbook(bytes.buffer, name || 'Flipkart_Template.xlsx', {
    rows: catalog.rows,
    image_urls: catalog.image_urls || [],
  });
  return result.file;
}

async function handleCapturedTemplate(detail) {
  const catalog = activeCatalog || state.preview;
  const bridge = nativeBridge();
  if (!catalog || !detail || !detail.base64) {
    bridge?.setBrowserStatus?.('❌ No template data received');
    return;
  }
  const name = lockTemplateFilename(detail.name || 'Flipkart_Template.xlsx');
  exactOriginalTemplateFilename = name;
  try {
    bridge?.setBrowserStatus?.(`🔒 Locked Template Name: ${name}`);
  } catch (_) { /* status is optional */ }
  try {
    bridge?.setBrowserStatus?.(`Filling ${catalog.rows.length} unique listings…`);
    const bytes = base64ToBytes(detail.base64);
    let filled;
    try {
      filled = await fillTemplateOnServer(bytes, name, catalog);
    } catch (serverError) {
      filled = fillTemplateOffline(bytes, name, catalog);
      toast('Cloud unavailable — template filled on this phone', '');
    }
    const base64 = bytesToBase64(new Uint8Array(await filled.arrayBuffer()));
    if (bridge && typeof bridge.saveFilledTemplate === 'function') {
      // Keep Flipkart's exact downloaded filename: it rejects renamed templates.
      bridge.saveFilledTemplate(base64, exactOriginalTemplateFilename || name);
    } else {
      const url = URL.createObjectURL(filled);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = name;
      anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 5000);
    }
    toast(`Filled ${catalog.rows.length} rows into the Flipkart template`, 'ok');
  } catch (error) {
    bridge?.setBrowserStatus?.(`❌ Fill failed: ${error.message}`);
    toast(`Template fill failed: ${error.message}`, 'bad');
  }
}

window.addEventListener('listflow-template-captured', (event) => {
  void handleCapturedTemplate(event.detail);
});

/* --------------------------------------------------------- server auto-list */
$('btn-server-list').addEventListener('click', async () => {
  if (!state.preview) return;
  const profile = profileOrDefault();
  const brand = activeBrand();
  if (!state.online && !(await connect())) {
    toast('Server auto-list needs the cloud. Offline preview still works.', 'bad');
    return;
  }

  let preview = state.preview;
  // A local preview has no public image URLs; regenerate online first so the
  // Playwright job gets hosted photos.
  if (preview.local) {
    try {
      preview = await generatePreviewOnline(previewPayload());
      usePreview(preview, 'server');
    } catch (error) {
      toast(`Could not host photos: ${error.message}`, 'bad');
      return;
    }
  }

  const keys = keyValues();
  const first = preview.rows[0] || {};
  const payload = {
    product_name: $('product-name').value.trim() || preview.product_name,
    brand,
    vertical: $('vertical').value.trim() || preview.detected?.category || '',
    base_mrp: Number(first.MRP) || Number($('mrp').value) || 1,
    base_selling_price: Number(first['Your Selling Price']) || Number($('selling-price').value) || 1,
    price_ladder_mode: state.priceMode,
    batch_count: Math.max(5, preview.rows.length),
    image_base64: state.photos[0] || null,
    image_urls: preview.image_urls,
    public_base_url: baseUrl(),
    gemini_keys: keys.gemini,
    openrouter_key: keys.openrouter || null,
    fal_key: keys.fal || null,
    imgbb_key: keys.imgbb || null,
    seller_defaults: {
      brand,
      hsn: profile.hsn,
      gst_percent: profile.gst,
      tax_code: `GST_${Math.round(profile.gst)}`,
      country_of_origin: profile.country,
      stock: profile.stock,
    },
    catalog_rows: preview.rows,
    mode: 'full',
  };
  try {
    const started = await api('/api/jobs/bulk-list', {
      method: 'POST',
      body: JSON.stringify(payload),
      timeout: 30000,
    });
    state.jobId = started.job_id;
    $('job-status').hidden = false;
    $('job-bar').style.width = '2%';
    $('job-log').textContent = `Job ${state.jobId} queued`;
    toast('Server auto-list started', 'ok');
    startPolling();
  } catch (error) {
    toast(error.message, 'bad');
  }
});

function startPolling() {
  if (state.poll) clearInterval(state.poll);
  pollJob();
  state.poll = setInterval(pollJob, 1500);
}

async function pollJob() {
  if (!state.jobId) return;
  try {
    const job = await api(`/api/jobs/${state.jobId}`, { timeout: 12000 });
    $('job-bar').style.width = `${Math.max(2, job.progress || 0)}%`;
    $('job-log').textContent = job.error
      ? `Failed: ${job.error}`
      : `${job.progress || 0}% · ${job.stage_name || job.status}`;
    if (job.status === 'completed' || job.status === 'failed') {
      clearInterval(state.poll);
      state.poll = null;
      toast(
        job.status === 'completed' ? 'Server auto-list completed' : `Job failed: ${job.error || 'unknown'}`,
        job.status === 'completed' ? 'ok' : 'bad',
      );
    }
  } catch (error) {
    $('job-log').textContent = `Polling: ${error.message}`;
  }
}

/* ------------------------------------------------------------- settings sheet */
function openSheet() {
  $('settings-sheet').hidden = false;
  document.body.style.overflow = 'hidden';
}
function closeSheet() {
  $('settings-sheet').hidden = true;
  document.body.style.overflow = '';
}

$('btn-settings').addEventListener('click', openSheet);
$('btn-status-settings').addEventListener('click', openSheet);
$('sheet-close').addEventListener('click', closeSheet);
$('settings-sheet').addEventListener('click', (event) => {
  if (event.target === $('settings-sheet')) closeSheet();
});

$('btn-save-keys').addEventListener('click', () => {
  const keys = keyValues();
  state.prefs.keys = { ...keys };
  state.prefs.serverUrl = baseUrl();
  savePrefs();
  toast('AI keys saved on this device', 'ok');
  closeSheet();
});

/* ------------------------------------------------------- flipkart session */
function nativeBridge() {
  const bridge = window.FlipkartBridge;
  if (!bridge) return null;
  const usable = typeof bridge.openFlipkartSeller === 'function'
    || typeof bridge.openFlipkartLogin === 'function'
    || typeof bridge.saveFilledTemplate === 'function';
  return usable ? bridge : null;
}

async function pushCookies(payload) {
  let cookies;
  try {
    cookies = typeof payload === 'string' ? JSON.parse(payload) : payload;
  } catch (_) {
    cookies = null;
  }
  // Closing the browser without logging in is normal: stay quiet.
  if (!Array.isArray(cookies) || cookies.length === 0) return;
  if (!(await connect())) return;
  try {
    const result = await api('/api/flipkart/sync-cookies', {
      method: 'POST',
      body: JSON.stringify({ cookies, verify: true }),
      timeout: 150000,
    });
    if (result.logged_in) {
      toast(`Flipkart session synced · ${result.cookie_count} cookies`, 'ok');
    }
    $('health-note').textContent = result.message;
  } catch (_) {
    // Cookie sync is a background convenience; the in-app browser still works.
  }
}

window.addEventListener('flipkart-cookies-ready', (event) => {
  void pushCookies(event.detail);
});

/* ------------------------------------------------------------------- boot */
function boot() {
  loadPrefs();
  const prefs = state.prefs;

  const storedServer = normaliseUrl(prefs.serverUrl) || DEFAULT_SERVER_URL;
  $('server-url').value = storedServer;
  if (storedServer !== normaliseUrl(prefs.serverUrl)) {
    prefs.serverUrl = storedServer;
    savePrefs();
  }

  if (prefs.productName) $('product-name').value = prefs.productName;
  if (prefs.mrp) $('mrp').value = prefs.mrp;
  if (prefs.sellingPrice) $('selling-price').value = prefs.sellingPrice;
  if (prefs.vertical) $('vertical').value = prefs.vertical;
  $('listing-brand').value = prefs.listingBrand || prefs.profile?.brand || 'TAN';
  setPriceMode(prefs.priceMode === 'ladder' ? 'ladder' : 'same', false);
  setBatchCount(prefs.batchCount ?? 5, false);

  fillProfileForm(prefs.profile);
  renderProfile();

  $('listing-brand').addEventListener('change', () => {
    const brand = activeBrand();
    $('listing-brand').value = brand;
    state.prefs.listingBrand = brand;
    savePrefs();
    toast(`Brand for Flipkart auto-fill: ${brand}`, 'ok');
  });

  if (prefs.keys) {
    (prefs.keys.gemini || []).forEach((value, index) => {
      const el = $(`gemini-${index + 1}`);
      if (el) el.value = value;
    });
    if ($('openrouter-key')) $('openrouter-key').value = prefs.keys.openrouter || '';
    if ($('imgbb-key')) $('imgbb-key').value = prefs.keys.imgbb || '';
    if ($('fal-key')) $('fal-key').value = prefs.keys.fal || '';
  }

  ['product-name', 'mrp', 'selling-price', 'vertical'].forEach((id) => {
    $(id).addEventListener('change', () => {
      state.prefs.productName = $('product-name').value.trim();
      state.prefs.mrp = $('mrp').value;
      state.prefs.sellingPrice = $('selling-price').value;
      state.prefs.vertical = $('vertical').value.trim();
      savePrefs();
    });
  });

  // Zero-config: always probe the built-in Railway URL on launch.
  connect({ silent: true, timeout: 7000 });
}

boot();
