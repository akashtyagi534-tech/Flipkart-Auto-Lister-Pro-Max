/**
 * Node test for the Flipkart template filler.
 * Run: node tools/overlay/fill.test.mjs
 */
import assert from 'node:assert/strict';
import * as XLSX from 'xlsx';
import { fillWorkbook, findHeader, headerKey, isBrandFieldText, lockTemplateFilename } from './fill.js';

const HEADERS = [
  'Seller SKU ID', 'Product Title', 'Brand', 'MRP', 'Your Selling Price',
  'Main Image URL', 'Image URL 1', 'Other Image URL 1', 'Size', 'Group ID', 'HSN', 'Description',
];

function buildTemplate() {
  const workbook = XLSX.utils.book_new();

  const listing = XLSX.utils.aoa_to_sheet([
    ['Do not edit this row — mandatory instructions from Flipkart'],
    [],
    HEADERS,
    ['Example Row', 'Example title', 'Example brand', 1, 1, 'https://example.com/a.jpg', '', '', '', '', '', ''],
  ]);
  listing['!rows'] = [{ hidden: true }, {}, {}, {}];
  XLSX.utils.book_append_sheet(workbook, listing, 'Listings');

  XLSX.utils.book_append_sheet(workbook, XLSX.utils.aoa_to_sheet([['Help'], ['Fill Listings only']]), 'Help');
  workbook.Workbook = { Sheets: [{ Hidden: 0 }, { Hidden: 1 }] };
  return XLSX.write(workbook, { bookType: 'xlsx', type: 'array' });
}

assert.equal(headerKey(HEADERS[0]), 'Seller SKU ID');
assert.equal(headerKey(HEADERS[5]), 'Main Image URL');
assert.equal(headerKey(HEADERS[6]), 'Other Image URL 1');
assert.equal(headerKey(HEADERS[7]), 'Other Image URL 1');
assert.equal(headerKey('Country Of Origin'), 'Country Of Origin');
assert.equal(headerKey('Colour'), 'Color');
assert.equal(headerKey('Image URL 4'), 'Other Image URL 4');
assert.equal(findHeader([['random'], ['more'], HEADERS]), 2);

assert.equal(isBrandFieldText('Check for the Brand you want to sell'), true);
assert.equal(isBrandFieldText('Enter Brand Name'), true);
assert.equal(isBrandFieldText('Paste Google drive folder link'), false);
assert.equal(isBrandFieldText('Catalog Link'), false);
assert.equal(isBrandFieldText('Brand'), false, 'generic brand labels stay untouched');

assert.equal(lockTemplateFilename('catalog_123 (1).xlsx'), 'catalog_123.xlsx');
assert.equal(lockTemplateFilename('catalog_123 (7).xlsx'), 'catalog_123.xlsx');
assert.equal(lockTemplateFilename('filled_catalog_123-1.xlsx'), 'catalog_123.xlsx');
assert.equal(lockTemplateFilename('/storage/emulated/0/Download/C_toner_HP.xlsx'), 'C_toner_HP.xlsx');
assert.equal(lockTemplateFilename('Flipkart_Template (2).xlsx'), 'Flipkart_Template.xlsx');
assert.equal(lockTemplateFilename(''), 'Flipkart_Template.xlsx');

const rows = ['S', 'M', 'L', 'XL', 'XXL'].map((size, index) => ({
  'Seller SKU ID': `KUR-AURA-${size}-00${index + 1}`,
  'Product Title': `Aura Cotton Kurti ${size} Size | Blue Cotton`,
  Brand: 'Aura',
  MRP: 1299 + index,
  'Your Selling Price': 799 + index,
  'Main Image URL': `https://cdn.example.com/row-${index}-main.jpg`,
  Size: size,
  'Group ID': 'GRP-ABC123',
  HSN: '61091000',
  Description: 'Premium cotton kurti.',
}));

const result = fillWorkbook(buildTemplate(), 'Flipkart_Bulk_Listing_Template.xlsx', {
  rows,
  image_urls: [
    'https://cdn.example.com/main.jpg',
    'https://cdn.example.com/two.jpg',
    'https://cdn.example.com/three.jpg',
  ],
});

assert.equal(result.file.name, 'Flipkart_Bulk_Listing_Template.xlsx');
assert.equal(result.headerRow, 2);
assert.equal(result.written.length, 5);
assert.equal(result.written[0], 3);
assert.equal(result.written[4], 7);

const output = XLSX.read(await result.file.arrayBuffer(), { type: 'array', cellStyles: true });
assert.deepEqual(output.SheetNames, ['Listings', 'Help']);
assert.equal(Number(output.Workbook.Sheets[1].Hidden), 1, 'hidden sheet stays hidden');
assert.equal(output.Sheets.Listings['!rows']?.[0]?.hidden, true, 'hidden instruction row stays hidden');

const matrix = XLSX.utils.sheet_to_json(output.Sheets.Listings, { header: 1, defval: '', blankrows: true });
assert.match(String(matrix[0][0]), /Do not edit this row/);
assert.deepEqual(matrix[2].slice(0, 8), HEADERS.slice(0, 8));
assert.equal(matrix[3][0], rows[0]['Seller SKU ID'], 'sample row replaced');
assert.equal(matrix[7][0], rows[4]['Seller SKU ID']);
assert.equal(matrix[7][8], 'XXL');
assert.equal(matrix[7][9], 'GRP-ABC123');
assert.equal(matrix[3][5], 'https://cdn.example.com/row-0-main.jpg', 'per-row image wins');
assert.equal(matrix[3][6], 'https://cdn.example.com/two.jpg');
assert.equal(matrix[3][7], 'https://cdn.example.com/three.jpg');
assert.equal(typeof matrix[3][3], 'number', 'MRP stays numeric');
assert.equal(matrix[3][10], '61091000', 'HSN stays text');

// A template without instructions still fills from row 2.
const simple = XLSX.utils.book_new();
XLSX.utils.book_append_sheet(simple, XLSX.utils.aoa_to_sheet([HEADERS]), 'Sheet1');
const simpleResult = fillWorkbook(
  XLSX.write(simple, { bookType: 'xlsx', type: 'array' }),
  'simple.xlsx',
  { rows: [rows[0]], image_urls: [] },
);
assert.equal(simpleResult.written[0], 1);

// Per-listing image URLs are preserved for every row, even when a
// catalogue-level master list is also supplied.
const perRow = rows.map((row, index) => ({
  ...row,
  'Main Image URL': `https://cdn.example.com/${index}-main.jpg`,
  'Other Image URL 1': `https://cdn.example.com/${index}-one.jpg`,
  'Other Image URL 2': `https://cdn.example.com/${index}-two.jpg`,
  'Other Image URL 3': `https://cdn.example.com/${index}-three.jpg`,
}));
const perRowResult = fillWorkbook(buildTemplate(), 'per-row.xlsx', {
  rows: perRow,
  image_urls: ['https://cdn.example.com/master.jpg'],
});
const perRowBook = XLSX.read(await perRowResult.file.arrayBuffer(), { type: 'array' });
const perRowMatrix = XLSX.utils.sheet_to_json(perRowBook.Sheets.Listings, {
  header: 1, defval: '', blankrows: true,
});
assert.equal(perRowMatrix[3][5], 'https://cdn.example.com/0-main.jpg');
assert.equal(perRowMatrix[7][5], 'https://cdn.example.com/4-main.jpg');
assert.equal(perRowMatrix[7][6], 'https://cdn.example.com/4-one.jpg');

console.log('FILL_OK', result.written.length, 'rows ·', result.file.name, '· sheet', result.sheetName);
