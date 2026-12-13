/**
 * Flipkart Auto-Lister Pro Max - mobile client.
 *
 * All heavy work (AI studio, template mapping, Playwright upload) happens on
 * the Railway backend. This file only collects inputs, starts a job and polls
 * real server progress. There are no DOM auto-click loops and no fake
 * countdown timers anywhere in this client.
 */

const $ = (id) => document.getElementById(id);

const PREF_KEY = 'fal-promax-prefs-v1';
const KEY_FIELDS = [
  'gemini-1', 'gemini-2', 'gemini-3', 'gemini-4', 'gemini-5',
  'openrouter-key', 'imgbb-key', 'fal-key',
];
const DEFAULTS_FIELDS = [
  'd-brand', 'd-hsn', 'd-tax', 'd-shelf', 'd-manufacturer', 'd-packer',
  'd-weight', 'd-stock', 'd-length', 'd-breadth', 'd-height', 'd-sla',
];
const PREF_FIELDS = [
  'server-url', 'product-name', 'brand', 'vertical', 'mrp', 'selling',
  ...KEY_FIELDS, ...DEFAULTS_FIELDS,
];
const ORIGINAL_CTA = '🚀 Generate Studio Photos & Auto-List on Flipkart';

let ladderMode = 'same';
let batchCount = 20;
let imageDataUrl = null;
let activeJobId = null;
let pollHandle = null;
let renderedImageCount = 0;
let xlsxUrl = null;
let xlsxName = 'FLIPKART_BULK_FILLED.xlsx';

/* ------------------------------------------------------------------ utils */
function esc(value) {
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

function setStatus(el, text, kind = '') {
  el.textContent = text;
  el.className = `status-line${kind ? ` ${kind}` : ''}`;
}

function setConnection(online, note) {
  const badge = $('conn-badge');
  badge.textContent = online ? 'Connected ✓' : 'Offline';
  badge.className = `badge ${online ? 'badge-online' : 'badge-offline'}`;
  $('health-note').textContent = note;
}

function savePrefs() {
  const prefs = { ladderMode, batchCount };
  for (const id of PREF_FIELDS) {
    if ($(id)) prefs[id] = $(id).value;
  }
  try {
    localStorage.setItem(PREF_KEY, JSON.stringify(prefs));
  } catch (_) { /* private mode - settings simply are not persisted */ }
}

function restorePrefs() {
  let prefs = {};
  try {
    prefs = JSON.parse(localStorage.getItem(PREF_KEY) || '{}');
  } catch (_) { /* ignore corrupt storage */ }
  for (const id of PREF_FIELDS) {
    if (prefs[id] != null && $(id)) $(id).value = prefs[id];
  }
  setLadder(prefs.ladderMode || 'same');
  setBatch(prefs.batchCount || 20);
}

async function api(path, options = {}) {
  const url = `${baseUrl()}${path}`;
  if (!baseUrl()) throw new Error('Set the Railway server URL first');
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), options.timeout || 25000);
  try {
    const response = await fetch(url, {
      ...options,
      signal: controller.signal,
      headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    });
    if (!response.ok) {
      const text = await response.text();
      throw new Error(`Server ${response.status}: ${text.slice(0, 240)}`);
    }
    return await response.json();
  } catch (error) {
    if (error.name === 'AbortError') throw new Error('Server did not respond in time');
    throw error;
  } finally {
    clearTimeout(timeout);
  }
}

/* ------------------------------------------------------------- connection */
async function connect() {
  if (!baseUrl()) {
    setConnection(false, 'Enter your Railway URL');
    return null;
  }
  $('health-note').textContent = 'Checking…';
  try {
    const health = await api('/api/health', { timeout: 9000 });
    setConnection(
      true,
      `Playwright ${health.playwright_ready ? 'ready' : 'missing'} · session ${health.login_session_valid ? 'saved' : 'not saved'}`,
    );
    savePrefs();
    return health;
  } catch (error) {
    setConnection(false, error.message);
    return null;
  }
}

$('btn-connect').addEventListener('click', connect);
$('server-url').addEventListener('change', savePrefs);
$('server-url').addEventListener('keydown', (event) => {
  if (event.key === 'Enter') connect();
});

/* ------------------------------------------------------- 1-tap session sync */
$('btn-sync-login').addEventListener('click', () => {
  const bridge = window.FlipkartBridge;
  if (!bridge || typeof bridge.openFlipkartLogin !== 'function') {
    setStatus($('sync-status'), 'Native bridge unavailable here — use the installed Android app for 1-tap sync.', 'bad');
    return;
  }
  setStatus($('sync-status'), 'Secure window opened. Log in on Flipkart, then tap “Save & Sync Session to Server”.');
  bridge.openFlipkartLogin();
});

window.addEventListener('flipkart-cookies-ready', async (event) => {
  let cookies = event.detail;
  if (typeof cookies === 'string') {
    try {
      cookies = JSON.parse(cookies);
    } catch (_) {
      cookies = [];
    }
  }
  if (!Array.isArray(cookies) || cookies.length === 0) {
    setStatus($('sync-status'), 'No Flipkart cookies were found. Log in first, then sync again.', 'bad');
    return;
  }
  setStatus($('sync-status'), `Received ${cookies.length} cookies — verifying on server…`);
  try {
    const result = await api('/api/flipkart/sync-cookies', {
      method: 'POST',
      body: JSON.stringify({ cookies, verify: true }),
      timeout: 45000,
    });
    setStatus(
      $('sync-status'),
      result.message,
      result.logged_in ? 'ok' : 'bad',
    );
    connect();
  } catch (error) {
    setStatus($('sync-status'), `Sync failed: ${error.message}`, 'bad');
  }
});

/* --------------------------------------------------------------- controls */
function setLadder(mode) {
  ladderMode = mode === 'ladder' ? 'ladder' : 'same';
  document.querySelectorAll('#ladder-toggle .seg').forEach((button) => {
    button.classList.toggle('active', button.dataset.mode === ladderMode);
  });
}

function setBatch(count) {
  const value = Number(count);
  batchCount = Number.isFinite(value) ? Math.max(5, Math.min(500, value)) : 20;
  document.querySelectorAll('.batch-chip').forEach((button) => {
    button.classList.toggle('active', Number(button.dataset.count) === batchCount);
  });
  $('batch-count-label').textContent = String(batchCount);
}

document.querySelectorAll('#ladder-toggle .seg').forEach((button) => {
  button.addEventListener('click', () => {
    setLadder(button.dataset.mode);
    savePrefs();
  });
});

document.querySelectorAll('.batch-chip').forEach((button) => {
  button.addEventListener('click', () => {
    setBatch(button.dataset.count);
    savePrefs();
  });
});

$('image-file').addEventListener('change', (event) => {
  const file = event.target.files && event.target.files[0];
  if (!file) return;
  const reader = new FileReader();
  reader.onload = () => {
    imageDataUrl = String(reader.result);
    $('image-preview-img').src = imageDataUrl;
    $('image-preview').hidden = false;
  };
  reader.readAsDataURL(file);
});

$('btn-clear-image').addEventListener('click', () => {
  imageDataUrl = null;
  $('image-file').value = '';
  $('image-preview').hidden = true;
});

document.addEventListener('input', (event) => {
  if (PREF_FIELDS.includes(event.target.id)) savePrefs();
});

/* --------------------------------------------------------------- job start */
function collectDefaults() {
  return {
    brand: $('d-brand').value.trim() || $('brand').value.trim(),
    hsn: $('d-hsn').value.trim(),
    tax_code: $('d-tax').value.trim(),
    manufacturer: $('d-manufacturer').value.trim(),
    packer: $('d-packer').value.trim(),
    weight: Number($('d-weight').value),
    length: Number($('d-length').value),
    breadth: Number($('d-breadth').value),
    height: Number($('d-height').value),
    sla: Number($('d-sla').value),
    stock: Number($('d-stock').value),
    shelf_life: $('d-shelf').value.trim(),
  };
}

function collectPayload() {
  const geminiKeys = KEY_FIELDS.filter((id) => id.startsWith('gemini-'))
    .map((id) => $(id).value.trim())
    .filter(Boolean);
  return {
    product_name: $('product-name').value.trim(),
    brand: $('brand').value.trim(),
    vertical: $('vertical').value.trim() || 'Home & Kitchen',
    base_mrp: Number($('mrp').value),
    base_selling_price: Number($('selling').value),
    price_ladder_mode: ladderMode,
    batch_count: batchCount,
    image_base64: imageDataUrl,
    gemini_keys: geminiKeys,
    openrouter_key: $('openrouter-key').value.trim() || null,
    fal_key: $('fal-key').value.trim() || null,
    imgbb_key: $('imgbb-key').value.trim() || null,
    seller_defaults: collectDefaults(),
    mode: 'full',
  };
}

$('cta').addEventListener('click', async () => {
  $('cta-error').textContent = '';
  const health = await connect();
  if (!health) {
    $('cta-error').textContent = 'Connect to a Railway server before starting a job.';
    return;
  }

  const payload = collectPayload();
  if (!payload.product_name) {
    $('cta-error').textContent = 'Enter a product name.';
    return;
  }
  if (!(payload.base_mrp > 0) || !(payload.base_selling_price > 0)) {
    $('cta-error').textContent = 'MRP and selling price must be greater than zero.';
    return;
  }
  if (payload.base_selling_price > payload.base_mrp) {
    $('cta-error').textContent = 'Selling price cannot exceed MRP.';
    return;
  }

  $('cta').disabled = true;
  $('cta').textContent = 'Queuing job on server…';
  try {
    const response = await api('/api/jobs/bulk-list', {
      method: 'POST',
      body: JSON.stringify(payload),
      timeout: 30000,
    });
    activeJobId = response.job_id;
    renderedImageCount = 0;
    xlsxUrl = null;
    xlsxName = 'FLIPKART_BULK_FILLED.xlsx';
    $('progress-card').hidden = false;
    $('results').hidden = true;
    $('image-grid').innerHTML = '';
    $('log-list').innerHTML = '';
    $('progress-pct').textContent = '0%';
    $('progress-bar').style.width = '0%';
    $('job-state').textContent = `Job ${activeJobId} queued`;
    document.querySelectorAll('#stage-list li').forEach((li) => {
      li.classList.remove('active', 'done');
    });
    $('cta').scrollIntoView({ behavior: 'smooth', block: 'center' });
    startPolling();
  } catch (error) {
    $('cta-error').textContent = error.message;
  } finally {
    $('cta').disabled = false;
    $('cta').textContent = ORIGINAL_CTA;
  }
});

/* ----------------------------------------------------------- live progress */
function startPolling() {
  if (pollHandle) clearInterval(pollHandle);
  pollOnce();
  pollHandle = setInterval(pollOnce, 1500);
}

async function pollOnce() {
  if (!activeJobId) return;
  try {
    const job = await api(`/api/jobs/${activeJobId}`, { timeout: 12000 });
    renderJob(job);
    if (job.status === 'completed' || job.status === 'failed') {
      clearInterval(pollHandle);
      pollHandle = null;
    }
  } catch (error) {
    $('job-state').textContent = `Polling error: ${error.message}`;
  }
}

function renderJob(job) {
  const progress = Math.max(0, Math.min(100, Number(job.progress) || 0));
  $('progress-pct').textContent = `${progress}%`;
  $('progress-bar').style.width = `${progress}%`;

  document.querySelectorAll('#stage-list li').forEach((li) => {
    const stage = Number(li.dataset.stage);
    li.classList.toggle('done', stage < Number(job.stage));
    li.classList.toggle('active', stage === Number(job.stage) && job.status !== 'completed');
  });

  const stateText = job.error
    ? `Failed: ${job.error}`
    : `${job.status} · ${job.stage_name || 'Queued'}`;
  $('job-state').textContent = stateText;

  $('log-list').innerHTML = (job.logs || [])
    .map((line) => `<li>${esc(line)}</li>`)
    .join('');

  const images = job.studio_images || [];
  if (images.length !== renderedImageCount) {
    $('image-grid').innerHTML = images.map((img) => `
      <div class="image-card" data-url="${esc(img.url || '')}">
        <img src="${esc(img.url || '')}" alt="${esc(img.style)}" loading="lazy" />
        <span class="style-name">${esc(img.style)} · ${esc(img.source || '')}</span>
        <div class="img-actions">
          <button class="btn btn-ghost" type="button" data-act="copy">Copy URL</button>
          <button class="btn btn-ghost" type="button" data-act="download">Download</button>
        </div>
      </div>`).join('');
    renderedImageCount = images.length;
  }

  xlsxUrl = job.filled_xlsx_url || null;
  const originalName = String(job.original_template_name || '').trim();
  if (originalName) {
    const clean = originalName.replace(/[^A-Za-z0-9._-]/g, '_');
    xlsxName = /\.xlsx?$/i.test(clean) ? clean : `${clean}.xlsx`;
  }
  $('download-xlsx').disabled = !xlsxUrl;
  $('result-count').textContent = `${job.rows_generated || 0} rows`;
  $('upload-status').textContent = job.upload_status
    ? `Upload: ${job.upload_status}${job.upload_message ? ` — ${job.upload_message}` : ''}`
    : '';

  const warning = $('warning-box');
  warning.hidden = !job.warning;
  if (job.warning) warning.textContent = job.warning;

  if (job.status === 'completed' || job.status === 'failed') {
    $('results').hidden = false;
  }
}

/* ---------------------------------------------------------- result actions */
$('image-grid').addEventListener('click', async (event) => {
  const button = event.target.closest('button[data-act]');
  if (!button) return;
  const url = button.closest('.image-card').dataset.url;
  if (!url) return;

  if (button.dataset.act === 'copy') {
    try {
      await navigator.clipboard.writeText(url);
      button.textContent = 'Copied ✓';
    } catch (_) {
      const helper = document.createElement('textarea');
      helper.value = url;
      document.body.appendChild(helper);
      helper.select();
      document.execCommand('copy');
      helper.remove();
      button.textContent = 'Copied ✓';
    }
    setTimeout(() => { button.textContent = 'Copy URL'; }, 1400);
  } else {
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = url.split('/').pop().split('?')[0] || 'studio.jpg';
    anchor.target = '_blank';
    anchor.rel = 'noopener';
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
  }
});

$('download-xlsx').addEventListener('click', () => {
  if (!xlsxUrl) return;
  const anchor = document.createElement('a');
  anchor.href = xlsxUrl;
  anchor.download = xlsxName;
  anchor.target = '_blank';
  anchor.rel = 'noopener';
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
});

/* ------------------------------------------------------------------- boot */
restorePrefs();
if ($('server-url').value) connect();
