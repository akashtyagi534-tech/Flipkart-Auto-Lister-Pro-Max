import { defineConfig } from 'vite';

const METADATA = `// ==UserScript==
// @name         ListFlow AI - Flipkart Bulk Listing Overlay
// @namespace    https://github.com/akashtyagi534-tech/Flipkart-Auto-Lister-Pro-Max
// @version      2.3.4
// @description  Fills Flipkart's official bulk template with ListFlow listings and attaches it on demand.
// @match        https://seller.flipkart.com/*
// @grant        none
// @run-at       document-idle
// ==/UserScript==

`;

/**
 * Vite's lib mode drops `output.banner` in some versions, so prepend the
 * userscript metadata block to the generated chunk directly.
 */
function userscriptBanner() {
  return {
    name: 'userscript-banner',
    generateBundle(_options, bundle) {
      for (const file of Object.values(bundle)) {
        if (file.type === 'chunk' && file.fileName.endsWith('.user.js')) {
          file.code = METADATA + file.code;
        }
      }
    },
  };
}

export default defineConfig({
  plugins: [userscriptBanner()],
  build: {
    lib: {
      entry: 'tools/overlay/entry.js',
      name: 'ListFlowOverlay',
      formats: ['iife'],
      fileName: () => 'flipkart-overlay.user.js',
    },
    outDir: 'src/public',
    emptyOutDir: false,
    minify: false,
    sourcemap: false,
  },
});
