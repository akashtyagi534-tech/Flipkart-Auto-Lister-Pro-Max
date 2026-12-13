// ==UserScript==
// @name         Flipkart Auto-Lister Pro Max - Manual Filled Template Attacher
// @namespace    https://github.com/akashtyagi534-tech/Flipkart-Auto-Lister-Pro-Max
// @version      1.0.0
// @description  Optional fallback: pick the filled .xlsx downloaded from the Railway backend and attach it to Flipkart's bulk-upload field. No prototype patching, no auto-clicking, no timers.
// @match        https://seller.flipkart.com/*
// @grant        none
// @run-at       document-idle
// ==/UserScript==

/*
 * SAFE ADAPTATION of the earlier auto-attach snippet.
 *
 * Removed deliberately:
 *   - HTMLInputElement.prototype.click monkey patch (intercepted every file
 *     picker on the page and could attach the wrong file)
 *   - automatic "attach then continue" behaviour / fake countdowns
 *   - client-side XLSX rewriting (header mapping is done server-side by
 *     backend/template_mapper.py, which preserves hidden metadata rows)
 *
 * Kept:
 *   - user picks the already-filled workbook from a real file picker
 *   - the chosen File is placed into Flipkart's own file input via DataTransfer
 *   - change/input events are dispatched so React/Angular forms notice it
 *
 * This script NEVER clicks Flipkart's Upload button. The human does that.
 * It is opt-in: install only in a desktop browser (Tampermonkey/Violentmonkey)
 * if you want to upload a filled workbook manually. The Capacitor app does not
 * need it - the Railway backend performs the upload itself.
 */
(function () {
  'use strict';

  var FILE_INPUT_SELECTORS = [
    'input[type="file"]',
    'input[name*="file" i]',
    'input[accept*="xls" i]',
    'input[accept*="excel" i]'
  ];
  var BANNER_ID = 'fal-manual-attach-banner';
  var decorated = new WeakSet();

  function banner(message, kind) {
    var box = document.getElementById(BANNER_ID);
    if (!box) {
      box = document.createElement('div');
      box.id = BANNER_ID;
      box.style.cssText = [
        'position:fixed', 'top:12px', 'right:12px', 'z-index:2147483647',
        'max-width:360px', 'padding:12px 14px', 'border-radius:10px',
        'font:13px/1.45 system-ui,sans-serif', 'box-shadow:0 8px 28px rgba(0,0,0,.35)'
      ].join(';');
      document.body.appendChild(box);
    }
    var ok = kind === 'ok';
    var bad = kind === 'error';
    box.style.background = ok ? '#0f3d25' : bad ? '#4a1417' : '#13233a';
    box.style.color = ok ? '#bbf7d0' : bad ? '#fecaca' : '#e6edf7';
    box.style.border = '1px solid ' + (ok ? '#22c55e' : bad ? '#f87171' : '#38bdf8');
    box.textContent = message;
  }

  function findFileInputs() {
    var found = [];
    FILE_INPUT_SELECTORS.forEach(function (selector) {
      try {
        Array.prototype.forEach.call(document.querySelectorAll(selector), function (el) {
          if (found.indexOf(el) === -1) found.push(el);
        });
      } catch (ignored) { /* unsupported selector in an old browser */ }
    });
    return found;
  }

  function attachFromFile(input) {
    // A separate, visible-to-the-browser file input opened from a real tap.
    // No page-wide prototype patching and no interception of other pickers.
    var chooser = document.createElement('input');
    chooser.type = 'file';
    chooser.accept = '.xlsx,.xls,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';
    chooser.style.display = 'none';
    chooser.addEventListener('change', function () {
      var file = chooser.files && chooser.files[0];
      if (!file) return;
      if (!/\.(xlsx|xls)$/i.test(file.name)) {
        banner('Please choose the filled .xlsx workbook downloaded from your server.', 'error');
        return;
      }
      try {
        var transfer = new DataTransfer();
        transfer.items.add(file);
        input.files = transfer.files;
        input.dispatchEvent(new Event('change', { bubbles: true }));
        input.dispatchEvent(new Event('input', { bubbles: true }));
        banner('Attached ' + file.name + '. Now tap Flipkart\'s own Upload button to send it for QC.', 'ok');
      } catch (error) {
        banner('Could not attach the file: ' + error.message, 'error');
      }
      chooser.remove();
    }, { once: true });
    document.body.appendChild(chooser);
    chooser.click();
    // Clean up if the user cancels the picker.
    setTimeout(function () { if (chooser.isConnected) chooser.remove(); }, 60000);
  }

  function decorate(input) {
    if (decorated.has(input)) return;
    decorated.add(input);
    var button = document.createElement('button');
    button.type = 'button';
    button.textContent = '📎 Attach filled .xlsx';
    button.title = 'Manually choose the workbook filled by your Railway backend';
    button.style.cssText = [
      'display:block', 'margin:8px 0', 'padding:8px 12px', 'cursor:pointer',
      'border:1px solid #38bdf8', 'border-radius:8px', 'background:#13233a',
      'color:#e6edf7', 'font:600 12px/1.3 system-ui,sans-serif'
    ].join(';');
    button.addEventListener('click', function (event) {
      event.preventDefault();
      event.stopPropagation();
      attachFromFile(input);
    });
    if (input.parentNode) input.parentNode.insertBefore(button, input.nextSibling);
  }

  function scan() { findFileInputs().forEach(decorate); }

  scan();
  if (typeof MutationObserver !== 'undefined') {
    new MutationObserver(scan).observe(document.body || document.documentElement, {
      childList: true, subtree: true
    });
  }
})();
