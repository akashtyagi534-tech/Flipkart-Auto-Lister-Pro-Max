/**
 * ListFlow AI - Flipkart bulk listing overlay (userscript).
 *
 * One floating status bar, four steps:
 *   1 blue   - tap Download template (interceptor dormant)
 *   2 amber  - downloaded .xlsx is captured in memory and filled
 *   3 green  - filled File armed; tap Flipkart's Upload filled template
 *   4 done   - file attached; tap Send to QC
 *
 * The listing rows come from the ListFlow backend through the page hash:
 *   https://seller.flipkart.com/#listflow={"s":"https://app","c":"catalogId"}
 *
 * SheetJS is bundled into this file by vite.userscript.config.js.
 */

import { fillWorkbook } from './fill.js';

(function () {
  'use strict';

  const STEPS = {
    0: { color: '#38bdf8', text: 'Loading your ListFlow listings…' },
    1: { color: '#3b82f6', text: '1️⃣ Tap “Download template” on Flipkart' },
    2: { color: '#f59e0b', text: '2️⃣ Filling your template…' },
    3: { color: '#10b981', text: '3️⃣ Ready! Tap “Upload filled template” on Flipkart' },
    4: { color: '#22c55e', text: '🎉 File attached! Tap “Send to QC” on Flipkart' },
  };

  const state = {
    step: 0,
    catalog: null,
    readyFile: null,
    armed: false,
    capturing: false,
    originalName: 'Flipkart_Template.xlsx',
  };

  const recentBlobs = new Map();

  /* ------------------------------------------------------------------ UI */
  const bar = document.createElement('div');
  bar.id = 'listflow-overlay';
  bar.style.cssText = [
    'position:fixed', 'top:10px', 'left:50%', 'transform:translateX(-50%)',
    'z-index:2147483647', 'width:min(720px,calc(100vw - 20px))',
    'background:linear-gradient(135deg,#0b1220,#10233a)',
    'border:1px solid #24344a', 'border-radius:14px',
    'box-shadow:0 14px 40px rgba(0,0,0,.45)', 'color:#e6edf7',
    'font:13px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif',
    'overflow:hidden',
  ].join(';');

  const head = document.createElement('div');
  head.style.cssText = 'display:flex;align-items:center;gap:8px;padding:9px 12px;';
  const brand = document.createElement('span');
  brand.textContent = 'ListFlow AI';
  brand.style.cssText = 'font-weight:800;letter-spacing:.2px;background:linear-gradient(90deg,#3b82f6,#10b981);-webkit-background-clip:text;background-clip:text;color:transparent;';
  const dot = document.createElement('span');
  dot.style.cssText = 'width:8px;height:8px;border-radius:50%;flex:0 0 8px;';
  const label = document.createElement('span');
  label.style.cssText = 'flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;';
  const attachBtn = document.createElement('button');
  attachBtn.type = 'button';
  attachBtn.textContent = 'Attach now';
  attachBtn.style.cssText = 'display:none;border:1px solid #10b981;background:#0f3d2a;color:#bbf7d0;border-radius:8px;padding:4px 9px;font:700 11px system-ui;cursor:pointer;';
  const collapse = document.createElement('button');
  collapse.type = 'button';
  collapse.textContent = '−';
  collapse.style.cssText = 'border:1px solid #35527a;background:transparent;color:#9fb3c8;border-radius:8px;width:24px;height:24px;font:700 14px/1 system-ui;cursor:pointer;';
  head.append(brand, dot, label, attachBtn, collapse);

  const stepsRow = document.createElement('div');
  stepsRow.style.cssText = 'display:grid;grid-template-columns:repeat(4,1fr);gap:4px;padding:0 10px 9px;font-size:10px;color:#7f93ad;';
  ['Download', 'Fill', 'Ready', 'Attached'].forEach((name, index) => {
    const step = document.createElement('div');
    step.dataset.index = String(index + 1);
    step.style.cssText = 'display:flex;align-items:center;gap:4px;';
    const pill = document.createElement('span');
    pill.dataset.dot = '1';
    pill.style.cssText = 'width:6px;height:6px;border-radius:50%;background:#2b3b52;flex:0 0 6px;';
    step.append(pill, document.createTextNode(name));
    stepsRow.appendChild(step);
  });

  bar.append(head, stepsRow);
  document.documentElement.appendChild(bar);

  collapse.addEventListener('click', () => {
    const hidden = stepsRow.style.display === 'none';
    stepsRow.style.display = hidden ? '' : 'none';
    collapse.textContent = hidden ? '−' : '+';
  });

  function render() {
    const config = STEPS[state.step] || STEPS[1];
    dot.style.background = config.color;
    dot.style.boxShadow = `0 0 0 3px ${config.color}33`;
    label.textContent = config.text;
    bar.style.borderColor = config.color;
    attachBtn.style.display = state.armed && state.readyFile ? 'inline-block' : 'none';
    stepsRow.querySelectorAll('[data-index]').forEach((step) => {
      const index = Number(step.dataset.index);
      const pill = step.querySelector('[data-dot]');
      const active = index <= state.step;
      pill.style.background = active ? config.color : '#2b3b52';
      step.style.color = active ? '#dbeafe' : '#7f93ad';
    });
  }

  function setStep(step, text) {
    state.step = step;
    if (text) STEPS[step] = { ...STEPS[step], text };
    render();
  }

  render();

  /* --------------------------------------------------- handoff / catalogue */
  function readHandoff() {
    const sources = [
      location.search.replace(/^\?/, ''),
      location.hash.replace(/^#/, ''),
    ];
    for (const source of sources) {
      if (!source) continue;
      try {
        const params = new URLSearchParams(source);
        const value = params.get('listflow');
        if (!value) continue;
        const data = JSON.parse(value);
        if (data && data.s && (data.c || data.data)) {
          return {
            server: String(data.s).replace(/\/+$/, ''),
            catalog: data.c ? String(data.c) : null,
            payload: data.data || null,
          };
        }
      } catch (error) {
        /* try the next source */
      }
    }
    return null;
  }

  const SERVER_KEY = 'listflow-server-url';

  async function loadCatalogue() {
    const handoff = readHandoff();
    let server = handoff && handoff.server;
    if (!server) {
      try {
        server = localStorage.getItem(SERVER_KEY) || '';
      } catch (error) {
        server = '';
      }
    }
    if (!server) {
      setStep(0, 'Open this page from the ListFlow AI app to load listings');
      return;
    }
    try {
      localStorage.setItem(SERVER_KEY, server);
    } catch (error) { /* private mode */ }

    if (handoff && handoff.payload && Array.isArray(handoff.payload.rows)) {
      state.catalog = handoff.payload;
      bar.title = `${state.catalog.brand || ''} ${state.catalog.product_name || ''}`.trim();
      setStep(1);
      if (!state.catalog.image_urls || state.catalog.image_urls.length === 0) {
        showToast('Offline catalogue: image columns stay empty until photos are hosted.', '#f59e0b');
      }
      return;
    }

    const endpoint = handoff && handoff.catalog
      ? `${server}/api/preview/${handoff.catalog}`
      : `${server}/api/preview/latest`;
    try {
      const response = await fetch(endpoint);
      if (!response.ok) throw new Error(`Server ${response.status}`);
      state.catalog = await response.json();
      bar.title = `${state.catalog.brand || ''} ${state.catalog.product_name || ''}`.trim();
      setStep(1);
      if (!state.catalog.image_urls || state.catalog.image_urls.length === 0) {
        showToast('Warning: no public image URLs. Add an ImgBB key in ListFlow.', '#f59e0b');
      }
    } catch (error) {
      setStep(0, `Could not load listings: ${error.message}`);
    }
  }

  async function captureDownload(blob, filename) {
    if (state.capturing) return;
    if (!state.catalog || !state.catalog.rows || state.catalog.rows.length === 0) {
      showToast('No ListFlow listings loaded. Open this page from the app first.', '#f59e0b');
      return;
    }
    state.capturing = true;
    state.originalName = filename || 'Flipkart_Template.xlsx';
    setStep(2, `2️⃣ Filling ${state.originalName}…`);
    try {
      const buffer = await blob.arrayBuffer();
      state.readyFile = fillWorkbook(buffer, state.originalName, state.catalog).file;
      state.armed = true;
      setStep(3, `3️⃣ ${state.originalName} ready! Tap “Upload filled template” on Flipkart`);
      showToast('Template filled. Tap Flipkart’s Upload filled template button.', '#10b981');
    } catch (error) {
      state.armed = false;
      setStep(1, `Fill failed: ${error.message}. Tap Download template again.`);
      showToast(`Fill failed: ${error.message}`, '#f87171');
    } finally {
      state.capturing = false;
    }
  }

  /* ------------------------------------------------ download interception */
  const originalCreate = URL.createObjectURL.bind(URL);
  URL.createObjectURL = function (object) {
    const url = originalCreate(object);
    try {
      if (object instanceof Blob) recentBlobs.set(url, object);
    } catch (ignored) { /* ignore */ }
    return url;
  };

  function looksLikeTemplate(name, url) {
    const haystack = `${name || ''} ${url || ''}`.toLowerCase();
    if (!/\.xlsx?($|[?#])/i.test(haystack)) return false;
    if (/error|report|failed|failure|log|status/.test(haystack)) return false;
    if (/template|bulk|catalog|listing/.test(haystack)) return true;
    // First spreadsheet after "Download template" is the template itself.
    return state.step === 1 && !state.armed;
  }

  function handleAnchor(anchor) {
    if (!anchor) return;
    const href = anchor.href || '';
    const name = anchor.getAttribute('download') || anchor.download || '';
    if (!looksLikeTemplate(name, href)) return;
    const blob = recentBlobs.get(href);
    if (blob) {
      void captureDownload(blob, name || 'Flipkart_Template.xlsx');
    } else if (href) {
      fetch(href, { credentials: 'include' })
        .then((response) => (response.ok ? response.blob() : null))
        .then((fetched) => {
          if (fetched) void captureDownload(fetched, name || 'Flipkart_Template.xlsx');
        })
        .catch(() => { /* a different download; ignore */ });
    }
  }

  // Some Seller Hub builds fetch the workbook instead of linking it.
  const originalFetch = window.fetch.bind(window);
  window.fetch = async function (...args) {
    const response = await originalFetch(...args);
    try {
      const target = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
      const type = (response.headers.get('content-type') || '').toLowerCase();
      const disposition = response.headers.get('content-disposition') || '';
      const filename = /filename="?([^";]+)"?/i.exec(disposition)?.[1] || '';
      if (
        response.ok
        && /spreadsheet|excel|octet-stream/.test(type)
        && looksLikeTemplate(filename, target)
      ) {
        void response.clone().blob().then((blob) => captureDownload(blob, filename || 'Flipkart_Template.xlsx'));
      }
    } catch (ignored) { /* never break Flipkart's own requests */ }
    return response;
  };

  const originalAnchorClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function (...args) {
    try {
      handleAnchor(this);
    } catch (ignored) { /* ignore */ }
    return originalAnchorClick.apply(this, args);
  };

  document.addEventListener('click', (event) => {
    const anchor = event.target && event.target.closest ? event.target.closest('a[download]') : null;
    if (anchor) handleAnchor(anchor);
  }, true);

  /* --------------------------------------------------- auto file attach */
  function isFileInput(element) {
    return element && element.tagName === 'INPUT' && String(element.type).toLowerCase() === 'file';
  }

  function attachNow(input) {
    if (!state.readyFile || !input) return false;
    state.armed = false; // disarm first so a synchronous upload handler cannot double-fire
    try {
      const transfer = new DataTransfer();
      transfer.items.add(state.readyFile);
      input.files = transfer.files;
      input.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
      input.dispatchEvent(new Event('change', { bubbles: true, composed: true }));
      setStep(4, '🎉 File attached! Tap “Send to QC” on Flipkart');
      showToast('Filled template attached. Send it to QC on Flipkart.', '#22c55e');
      return true;
    } catch (error) {
      state.armed = Boolean(state.readyFile);
      setStep(3, `3️⃣ ${state.originalName} ready! Tap “Upload filled template” on Flipkart`);
      showToast(`Attach failed: ${error.message}`, '#f87171');
      return false;
    }
  }

  attachBtn.addEventListener('click', () => {
    const inputs = Array.from(document.querySelectorAll('input[type="file"]'));
    const target = inputs.find((input) => /xls|excel|spreadsheet/i.test(input.accept || '')) || inputs[inputs.length - 1];
    attachNow(target);
  });

  const originalInputClick = HTMLInputElement.prototype.click;
  HTMLInputElement.prototype.click = function (...args) {
    if (state.armed && state.readyFile && isFileInput(this)) {
      // One-shot: attach, then immediately disarm so it never double-fires.
      attachNow(this);
      return;
    }
    return originalInputClick.apply(this, args);
  };

  // Backup for native taps that never go through HTMLInputElement.click().
  document.addEventListener('click', (event) => {
    const target = event.target;
    if (!state.armed || !state.readyFile || !isFileInput(target)) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    attachNow(target);
  }, true);

  /* ------------------------------------------------------------- toasts */
  let toastTimer = null;
  function showToast(message, color) {
    let toast = document.getElementById('listflow-toast');
    if (!toast) {
      toast = document.createElement('div');
      toast.id = 'listflow-toast';
      toast.style.cssText = [
        'position:fixed', 'bottom:24px', 'left:50%', 'transform:translateX(-50%)',
        'z-index:2147483647', 'max-width:min(560px,calc(100vw - 24px))',
        'padding:10px 14px', 'border-radius:10px', 'font:600 12px/1.4 system-ui',
        'color:#04130a', 'box-shadow:0 12px 32px rgba(0,0,0,.4)',
      ].join(';');
      document.documentElement.appendChild(toast);
    }
    toast.textContent = message;
    toast.style.background = color || '#38bdf8';
    toast.style.display = 'block';
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { toast.style.display = 'none'; }, 7000);
  }

  /* ---------------------------------------------------------------- boot */
  void loadCatalogue();
})();
