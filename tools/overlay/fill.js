/**
 * Flipkart official template filler (SheetJS).
 *
 * Kept separate from the overlay UI so it can be unit-tested in Node.
 * The function never appends sheets or renames the workbook: it finds the real
 * header row, writes values into the existing cells, preserves the instruction
 * rows Flipkart hides above the header and leaves every other sheet untouched.
 */

import * as XLSX from 'xlsx';

const RULES = [
  [['seller sku', 'seller sku id', 'sku id'], 'Seller SKU ID'],
  [['listing status'], 'Listing Status'],
  [['brand', 'brand name'], 'Brand'],
  [['model name', 'model'], 'Model Name'],
  [['product title', 'title', 'product name'], 'Product Title'],
  [['mrp', 'maximum retail price'], 'MRP'],
  [['your selling price', 'selling price', 'price'], 'Your Selling Price'],
  [['minimum order quantity', 'moq'], 'Minimum Order Quantity'],
  [['fulfillment by', 'fulfilment by'], 'Fulfillment by'],
  [['procurement type'], 'Procurement type'],
  [['procurement sla', 'sla'], 'Procurement SLA'],
  [['stock', 'inventory'], 'Stock'],
  [['shipping provider'], 'Shipping provider'],
  [['handling fee'], 'Local/Zonal/National handling fee'],
  [['length'], 'Length'],
  [['breadth', 'width'], 'Breadth'],
  [['height'], 'Height'],
  [['weight'], 'Weight'],
  [['hsn'], 'HSN'],
  [['luxury cess'], 'Luxury Cess'],
  [['tax code'], 'Tax Code'],
  [['country of origin'], 'Country Of Origin'],
  [['manufacturer'], 'Manufacturer Details'],
  [['packer'], 'Packer Details'],
  [['shelf life'], 'Shelf Life'],
  [['quantity'], 'Quantity'],
  [['items included'], 'Items Included'],
  [['key features', 'features'], 'Key Features'],
  [['description'], 'Description'],
  [['search keywords', 'keywords'], 'Search Keywords'],
  [['group id', 'groupid'], 'Group ID'],
  [['size'], 'Size'],
  [['color', 'colour'], 'Color'],
  [['fabric'], 'Fabric'],
  [['material'], 'Material'],
  [['pattern'], 'Pattern'],
  [['fit'], 'Fit'],
  [['type'], 'Type'],
  [['sleeve'], 'Sleeve Length'],
];

// Checked after RULES so "image url" never shadows "other image url".
const IMAGE_KEYS = [
  ['other image url 1', 'Other Image URL 1'],
  ['other image url 2', 'Other Image URL 2'],
  ['other image url 3', 'Other Image URL 3'],
  ['other image url 4', 'Other Image URL 4'],
  ['other image url 5', 'Other Image URL 5'],
  ['other image url 6', 'Other Image URL 6'],
  ['main image', 'Main Image URL'],
  ['image url 1', 'Other Image URL 1'],
  ['image url 2', 'Other Image URL 2'],
  ['image url 3', 'Other Image URL 3'],
  ['image url 4', 'Other Image URL 4'],
  ['image url 5', 'Other Image URL 5'],
  ['image url 6', 'Other Image URL 6'],
];

const HEADER_HINTS = [
  'seller sku', 'sku id', 'brand', 'product title', 'mrp', 'selling price',
  'main image', 'stock', 'hsn', 'description',
];

/**
 * Lock the exact Flipkart template filename.
 *
 * Strips download duplicate suffixes (` (1)`, `-1`) and a `filled_` prefix
 * while keeping every other character of the original name intact.
 */
export function lockTemplateFilename(name) {
  let value = String(name || '').replace(/\\/g, '/').split('/').pop().trim();
  if (!value) return 'Flipkart_Template.xlsx';
  value = value.replace(/^filled[_\-\s]*/i, '');
  value = value.replace(/\s*\(\d+\)(?=\.[A-Za-z0-9]+$)/g, '');
  value = value.replace(/-\d+(?=\.[A-Za-z0-9]+$)/g, '');
  value = value.replace(/\s{2,}/g, ' ').trim();
  if (!/\.[A-Za-z0-9]+$/.test(value)) value += '.xlsx';
  return value || 'Flipkart_Template.xlsx';
}

function isImageKey(key) {
  return key === 'Main Image URL' || String(key || '').startsWith('Other Image URL');
}

const BRAND_FIELD_TEXT = /check for the brand|enter brand name|brand name/i;
const NON_BRAND_FIELD_TEXT = /google drive|drive folder|folder link|catalog link|paste.*link/i;

/**
 * Strictly decide whether a field's own label/placeholder is the Step-2 brand
 * input. Catalog link boxes on Step 3 must never receive the brand value.
 */
export function isBrandFieldText(value) {
  const text = normalize(value);
  if (!text) return false;
  if (NON_BRAND_FIELD_TEXT.test(text)) return false;
  return BRAND_FIELD_TEXT.test(text);
}

export function normalize(value) {
  return String(value || '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
}

export function headerKey(header) {
  const value = normalize(header);
  if (!value) return null;
  for (const [needles, key] of RULES) {
    if (needles.some((needle) => value === needle || value.includes(needle))) return key;
  }
  for (const [needle, key] of IMAGE_KEYS) {
    if (value.includes(needle)) return key;
  }
  if (value.includes('image')) return 'Other Image URL 1';
  return null;
}

export function scoreRow(row) {
  const joined = normalize((row || []).join(' '));
  return HEADER_HINTS.reduce((score, hint) => score + (joined.includes(hint) ? 1 : 0), 0);
}

export function findHeader(matrix) {
  let best = 0;
  let bestScore = -1;
  const limit = Math.min(30, matrix.length);
  for (let r = 0; r < limit; r += 1) {
    const score = scoreRow(matrix[r]);
    if (score > bestScore) {
      bestScore = score;
      best = r;
    }
  }
  return best;
}

function isHiddenSheet(workbook, name) {
  const meta = (workbook.Workbook && workbook.Workbook.Sheets) || [];
  const index = workbook.SheetNames.indexOf(name);
  const sheet = meta[index] || {};
  return Number(sheet.Hidden) === 1 || Number(sheet.Hidden) === 2;
}

export function pickSheet(workbook) {
  const names = workbook.SheetNames || [];
  const visible = names.filter((name) => !isHiddenSheet(workbook, name));
  const candidates = visible.length ? visible : names;

  let best = candidates[0];
  let bestScore = -1;
  for (const name of candidates) {
    const sheet = workbook.Sheets[name];
    if (!sheet) continue;
    const matrix = XLSX.utils.sheet_to_json(sheet, { header: 1, defval: '', blankrows: true });
    const score = scoreRow(matrix[findHeader(matrix)] || []);
    if (score > bestScore) {
      bestScore = score;
      best = name;
    }
  }
  return best;
}

/**
 * @param {ArrayBuffer} arrayBuffer original downloaded workbook bytes
 * @param {string} originalName exact filename Flipkart served
 * @param {{rows: object[], image_urls?: string[]}} catalog
 * @returns {{file: File, sheetName: string, headerRow: number, headers: string[], written: number[]}}
 */
export function fillWorkbook(arrayBuffer, originalName, catalog) {
  const workbook = XLSX.read(arrayBuffer, {
    type: 'array',
    cellStyles: true,
    cellFormula: true,
    bookVBA: true,
  });
  const sheetName = pickSheet(workbook);
  const sheet = workbook.Sheets[sheetName];
  if (!sheet) throw new Error('Workbook has no sheets');

  const matrix = XLSX.utils.sheet_to_json(sheet, { header: 1, defval: '', blankrows: true });
  const headerRow = findHeader(matrix);
  const headers = matrix[headerRow] || [];

  const mapping = new Map();
  const used = new Set();
  headers.forEach((header, index) => {
    const key = headerKey(header);
    if (!key) return;
    // Repeated image columns are legitimate; repeated text columns are not.
    if (!isImageKey(key) && used.has(key)) return;
    used.add(key);
    mapping.set(index, key);
  });
  if (mapping.size === 0) {
    throw new Error('Could not recognise Flipkart template headers');
  }

  const imageUrls = (catalog.image_urls || []).filter((url) => /^https?:\/\//i.test(url));
  const rows = Array.isArray(catalog.rows) ? catalog.rows : [];
  let rowIndex = headerRow + 1;
  const written = [];

  for (const item of rows) {
    // Data always starts directly under the header: Flipkart's instruction
    // rows live above it and are therefore never touched.
    let imageCursor = 0;
    for (const [colIndex, key] of mapping.entries()) {
      let value;
      if (isImageKey(key)) {
        // Per-listing unique image URLs win over the catalogue-level masters.
        value = item[key] || imageUrls[imageCursor] || '';
        imageCursor += 1;
      } else {
        value = item[key];
      }
      if (value === undefined || value === null || value === '') continue;
      const address = XLSX.utils.encode_cell({ r: rowIndex, c: colIndex });
      const previous = sheet[address] || {};
      sheet[address] = {
        t: typeof value === 'number' ? 'n' : 's',
        v: value,
        s: previous.s,
        z: previous.z,
      };
    }
    written.push(rowIndex);
    rowIndex += 1;
  }

  // Clear Flipkart's leftover sample rows below the block we just wrote.
  const limit = Math.max(matrix.length, rowIndex) + 2;
  for (let r = rowIndex; r < limit; r += 1) {
    if (!matrix[r]) continue;
    for (const colIndex of mapping.keys()) {
      const address = XLSX.utils.encode_cell({ r, c: colIndex });
      if (sheet[address]) {
        delete sheet[address].v;
        delete sheet[address].w;
      }
    }
  }

  const range = XLSX.utils.decode_range(sheet['!ref'] || 'A1:A1');
  range.e.r = Math.max(range.e.r, written.length ? written[written.length - 1] : headerRow);
  range.e.c = Math.max(range.e.c, headers.length - 1);
  sheet['!ref'] = XLSX.utils.encode_range(range);

  const output = XLSX.write(workbook, {
    bookType: 'xlsx',
    type: 'array',
    cellStyles: true,
    compression: true,
    bookVBA: true,
  });

  const safeName = /\.xlsx$/i.test(originalName || '')
    ? originalName
    : `${originalName || 'Flipkart_Template'}.xlsx`;

  return {
    file: new File([output], safeName, {
      type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      lastModified: Date.now(),
    }),
    sheetName,
    headerRow,
    headers,
    written,
  };
}
