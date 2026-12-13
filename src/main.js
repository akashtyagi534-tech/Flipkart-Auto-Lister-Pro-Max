/**
 * ListFlow AI - mobile client.
 *
 * Flow: save profile once -> add photos -> Generate Smart Listings (backend AI
 * detects category/colour/fabric and expands apparel sizes) -> preview rows ->
 * open Flipkart with a catalog handoff for the overlay, or run server auto-list.
 *
 * All slow work happens on Railway. There are no fake timers or WebView loops.
 */

const $ = (id) => document.getElementById(id);

const PREF_KEY = 'listflow-prefs-v2';
const MAX_PHOTOS = 6;
const KEY_FIELDS = ['gemini-1', 'gemini-2', 'gemini-3', 'gemini-4', 'gemini-5', 'openrouter-key', 'imgbb-key', 'fal-key'];
const PROFILE_FIELDS = ['p-brand', 'p-trademark', 'p-gst', 'p-hsn', 'p-country', 'p-stock', 'p-margin'];

const state = {
  prefs: {},
  photos: [],
  preview: null,
  jobId: null,
  poll: null,
};

/* ------------------------------------------------------------------ utils */
function toast(message, kind = '') {
  const el = $('toast');
  el.textContent = message;
  el.className = `toast${kind ? ` ${kind}` : ''}`;
  el.hidden = false;
  clearTimeout(toast._timer);
  toast._timer = setTimeout(() => { el.hidden = true; }, 4200);
}

function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, (ch) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
  })[ch]);
}

function baseUrl() {
  let value = ($('server-url').value || '').trim();
  if (!value) return '';
  if (!/^https?:\/\//i.test(value)) value = `https://${value}`;
  return value.replace(/\/+$/, '');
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
  if (!baseUrl()) throw new Error('Connect your Railway server first');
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
  const badge = $('conn-badge');
  badge.textContent = online ? 'Connected ✓' : 'Offline';
  badge.className = `badge ${online ? 'badge-online' : 'badge-offline'}`;
  $('health-note').textContent = note;
}

async function connect() {
  if (!baseUrl()) {
    setConnection(false, 'Enter your Railway server URL');
    return null;
  }
  $('health-note').textContent = 'Checking server…';
  try {
    const health = await api('/api/health', { timeout: 9000 });
    setConnection(true, `Playwright ${health.playwright_ready ? 'ready' : 'off'} · preview ${health.modules?.catalog_preview ? 'ready' : 'off'}`);
    state.prefs.serverUrl = $('server-url').value.trim();
    savePrefs();
    return health;
  } catch (error) {
    setConnection(false, error.message);
    return null;
  }
}

$('btn-connect').addEventListener('click', connect);
$('server-url').addEventListener('keydown', (event) => { if (event.key === 'Enter') connect(); });

/* ------------------------------------------------------------------ profile */
function readProfileForm() {
  return {
    brand: $('p-brand').value.trim(),
    trademark: $('p-trademark').value,
    gst: Number($('p-gst').value) || 0,
    hsn: $('p-hsn').value.trim(),
    country: $('p-country').value.trim() || 'India',
    stock: Number($('p-stock').value) || 100,
    margin: Number($('p-margin').value) || 35,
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
  $('p-margin').value = profile.margin ?? 35;
  $('p-margin-value').textContent = `${$('p-margin').value}%`;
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

$('p-margin').addEventListener('input', () => {
  $('p-margin-value').textContent = `${$('p-margin').value}%`;
});

function profileOrDefault() {
  return state.prefs.profile || {
    brand: '', trademark: 'Registered', gst: 18, hsn: '33049900',
    country: 'India', stock: 100, margin: 35,
  };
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
          // Keep uploads small without visible quality loss; the backend crops
          // every photo to a 1200x1200 studio frame anyway.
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

$('btn-generate').addEventListener('click', async () => {
  if (!(await connect())) {
    toast('Connect your Railway server first', 'bad');
    return;
  }
  const productName = $('product-name').value.trim();
  if (!productName) {
    toast('Enter a product name', 'bad');
    $('product-name').focus();
    return;
  }
  if (state.photos.length === 0) {
    toast('Add at least one product photo', 'bad');
    return;
  }
  const mrp = Number($('mrp').value);
  if (!(mrp > 0)) {
    toast('MRP must be greater than zero', 'bad');
    return;
  }

  const profile = profileOrDefault();
  if (!profile.brand) {
    toast('Save your brand profile first — it is reused for every listing', 'bad');
    $('profile-card').scrollIntoView({ behavior: 'smooth', block: 'start' });
    $('p-brand').focus();
    return;
  }
  const keys = keyValues();
  const payload = {
    product_name: productName,
    brand: profile.brand || '',
    vertical: $('vertical').value.trim(),
    base_mrp: mrp,
    margin_percent: profile.margin,
    images_base64: state.photos,
    gemini_keys: keys.gemini,
    openrouter_key: keys.openrouter || null,
    imgbb_key: keys.imgbb || null,
    public_base_url: baseUrl(),
    seller_defaults: {
      brand: profile.brand || '',
      hsn: profile.hsn,
      gst_percent: profile.gst,
      tax_code: `GST_${Math.round(profile.gst)}`,
      country_of_origin: profile.country,
      stock: profile.stock,
      shelf_life: '24 months',
    },
  };

  $('btn-generate').disabled = true;
  $('gen-status').textContent = 'Hosting photos and generating smart listings…';
  setSkeleton(true);
  $('preview-card').hidden = true;
  try {
    const result = await api('/api/preview/generate', {
      method: 'POST',
      body: JSON.stringify(payload),
      timeout: 180000,
    });
    state.preview = result;
    renderPreview(result);
    toast(`Generated ${result.rows.length} listing row${result.rows.length > 1 ? 's' : ''}`, 'ok');
    $('gen-status').textContent = result.hosting_warning || 'Listings ready. Open Flipkart to fill the template.';
  } catch (error) {
    toast(error.message, 'bad');
    $('gen-status').textContent = 'Generation failed — see toast for details.';
  } finally {
    setSkeleton(false);
    $('btn-generate').disabled = false;
  }
});

function renderPreview(result) {
  $('preview-card').hidden = false;
  $('preview-count').textContent = `${result.rows.length} row${result.rows.length > 1 ? 's' : ''}`;
  const detected = result.detected || {};
  $('preview-meta').textContent =
    `${detected.category || 'Catalogue'} · ${detected.color || '—'} · ${detected.fabric || '—'}` +
    (result.apparel ? ` · Group ${result.group_id}` : '');

  $('size-chips').innerHTML = (result.sizes || [])
    .map((size) => `<span class="size-chip">${escapeHtml(size)}</span>`)
    .join('');

  $('preview-rows').innerHTML = (result.display_rows || []).map((row) => `
    <li class="preview-row">
      <img src="${escapeHtml(row.image || '')}" alt="" onerror="this.style.visibility='hidden'" />
      <div class="pr-body">
        <p class="pr-title">${escapeHtml(row.title)}</p>
        <p class="pr-meta">${escapeHtml(row.sku)}${row.size && row.size !== '—' ? ` · Size ${escapeHtml(row.size)}` : ''} · Stock ${escapeHtml(row.stock)}</p>
      </div>
      <span class="pr-price">₹${escapeHtml(row.price)}</span>
    </li>`).join('');

  $('preview-card').scrollIntoView({ behavior: 'smooth', block: 'start' });
}

/* --------------------------------------------------------- open flipkart */
async function openExternal(url) {
  const capacitor = window.Capacitor;
  if (capacitor && capacitor.Plugins && capacitor.Plugins.Browser && capacitor.Plugins.Browser.open) {
    await capacitor.Plugins.Browser.open({ url });
    return;
  }
  window.open(url, '_blank', 'noopener');
}

$('btn-open-flipkart').addEventListener('click', async () => {
  if (!state.preview) return;
  const handoff = { s: baseUrl(), c: state.preview.catalog_id };
  const packed = encodeURIComponent(JSON.stringify(handoff));
  const url = `https://seller.flipkart.com/?listflow=${packed}#listflow=${packed}`;
  try {
    await openExternal(url);
    toast('Flipkart opened. The overlay will fill & attach your template.', 'ok');
  } catch (error) {
    toast(`Could not open Flipkart: ${error.message}`, 'bad');
  }
});

/* --------------------------------------------------------- server auto-list */
$('btn-server-list').addEventListener('click', async () => {
  if (!state.preview) return;
  if (!(await connect())) {
    toast('Connect your Railway server first', 'bad');
    return;
  }
  const profile = profileOrDefault();
  if (!profile.brand) {
    toast('Save your brand profile first — it is reused for every listing', 'bad');
    $('profile-card').scrollIntoView({ behavior: 'smooth', block: 'start' });
    $('p-brand').focus();
    return;
  }
  const keys = keyValues();
  const first = state.preview.rows[0] || {};
  const payload = {
    product_name: $('product-name').value.trim() || state.preview.product_name,
    brand: profile.brand || state.preview.brand || '',
    vertical: $('vertical').value.trim() || state.preview.detected?.category || '',
    base_mrp: Number(first.MRP) || Number($('mrp').value) || 999,
    base_selling_price: Number(first['Your Selling Price']) || Number($('mrp').value) || 999,
    price_ladder_mode: 'same',
    batch_count: Math.max(5, state.preview.rows.length),
    image_base64: state.photos[0] || null,
    image_urls: state.preview.image_urls,
    gemini_keys: keys.gemini,
    openrouter_key: keys.openrouter || null,
    fal_key: keys.fal || null,
    imgbb_key: keys.imgbb || null,
    seller_defaults: {
      brand: profile.brand || '',
      hsn: profile.hsn,
      gst_percent: profile.gst,
      tax_code: `GST_${Math.round(profile.gst)}`,
      country_of_origin: profile.country,
      stock: profile.stock,
    },
    catalog_rows: state.preview.rows,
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
$('sheet-close').addEventListener('click', closeSheet);
$('settings-sheet').addEventListener('click', (event) => {
  if (event.target === $('settings-sheet')) closeSheet();
});

$('btn-save-keys').addEventListener('click', () => {
  const keys = keyValues();
  state.prefs.keys = { ...keys };
  savePrefs();
  toast('AI keys saved on this device', 'ok');
  closeSheet();
});

/* ------------------------------------------------------- flipkart session */
function nativeBridge() {
  const bridge = window.FlipkartBridge;
  return bridge && typeof bridge.openFlipkartLogin === 'function' ? bridge : null;
}

async function pushCookies(payload) {
  const cookies = typeof payload === 'string' ? JSON.parse(payload) : payload;
  if (!Array.isArray(cookies) || cookies.length === 0) {
    toast('No Flipkart cookies found — open Flipkart, log in, then sync again', 'bad');
    return;
  }
  if (!(await connect())) {
    toast('Connect your Railway server before syncing cookies', 'bad');
    return;
  }
  try {
    const result = await api('/api/flipkart/sync-cookies', {
      method: 'POST',
      body: JSON.stringify({ cookies, verify: true }),
      timeout: 150000,
    });
    toast(
      result.logged_in
        ? `Session verified · ${result.cookie_count} cookies synced`
        : `Cookies saved (${result.cookie_count}) · ${result.message}`,
      result.logged_in ? 'ok' : '',
    );
    $('health-note').textContent = result.message;
  } catch (error) {
    toast(error.message, 'bad');
  }
}

window.addEventListener('flipkart-cookies-ready', (event) => {
  void pushCookies(event.detail);
});

$('btn-sync-session').addEventListener('click', () => {
  const bridge = nativeBridge();
  if (!bridge) {
    toast('Open the Android app to use the native Flipkart login and cookie sync.', 'bad');
    return;
  }
  toast('Log in to Flipkart, then tap “Save & Sync Session to Server”');
  try {
    bridge.openFlipkartLogin();
  } catch (error) {
    toast(`Could not open Flipkart login: ${error.message}`, 'bad');
  }
});

/* ------------------------------------------------------------------- boot */
function boot() {
  loadPrefs();
  const prefs = state.prefs;

  if (prefs.serverUrl) $('server-url').value = prefs.serverUrl;
  if (prefs.productName) $('product-name').value = prefs.productName;
  if (prefs.mrp) $('mrp').value = prefs.mrp;
  if (prefs.vertical) $('vertical').value = prefs.vertical;

  fillProfileForm(prefs.profile);
  renderProfile();

  if (prefs.keys) {
    (prefs.keys.gemini || []).forEach((value, index) => {
      const el = $(`gemini-${index + 1}`);
      if (el) el.value = value;
    });
    if ($('openrouter-key')) $('openrouter-key').value = prefs.keys.openrouter || '';
    if ($('imgbb-key')) $('imgbb-key').value = prefs.keys.imgbb || '';
    if ($('fal-key')) $('fal-key').value = prefs.keys.fal || '';
  }

  ['product-name', 'mrp', 'vertical'].forEach((id) => {
    $(id).addEventListener('change', () => {
      state.prefs.productName = $('product-name').value.trim();
      state.prefs.mrp = $('mrp').value;
      state.prefs.vertical = $('vertical').value.trim();
      savePrefs();
    });
  });

  if (prefs.serverUrl) connect();
}

boot();
