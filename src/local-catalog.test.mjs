/**
 * Node test for the on-device catalogue fallback.
 * Run: node src/local-catalog.test.mjs
 */
import assert from 'node:assert/strict';
import { buildLocalCatalog, priceVariants } from './local-catalog.js';

assert.deepEqual(
  priceVariants(1499, 399, 3, 'same').map((item) => item.price),
  [399, 399, 399],
);
assert.deepEqual(
  priceVariants(1499, 399, 3, 'ladder').map((item) => item.price),
  [399, 411, 423],
);
assert.deepEqual(
  priceVariants(100, 95, 5, 'ladder').map((item) => item.price),
  [95, 100, 100, 100, 100],
  'ladder never exceeds MRP',
);

function worstOverlap(rows) {
  const sets = rows.map((row) => new Set(String(row['Product Title']).toLowerCase().match(/[a-z0-9]+/g) || []));
  let worst = 0;
  for (let i = 0; i < sets.length; i += 1) {
    for (let j = i + 1; j < sets.length; j += 1) {
      const union = new Set([...sets[i], ...sets[j]]);
      let shared = 0;
      for (const word of sets[i]) if (sets[j].has(word)) shared += 1;
      worst = Math.max(worst, shared / union.size);
    }
  }
  return worst;
}

const apparel = buildLocalCatalog({
  product_name: 'Cotton Printed Kurti',
  brand: 'Aura',
  vertical: 'Clothing',
  base_mrp: 1499,
  selling_price: 399,
  price_ladder_mode: 'same',
  display_image: 'data:image/jpeg;base64,AAAA',
  seller_defaults: { hsn: '61091000', stock: 50, gst_percent: 5, country_of_origin: 'India' },
});

assert.equal(apparel.apparel, true);
assert.deepEqual(apparel.sizes, ['S', 'M', 'L', 'XL', 'XXL']);
assert.equal(apparel.rows.length, 5);
assert.equal(apparel.batch_count, 5);
assert.equal(new Set(apparel.rows.map((row) => row['Group ID'])).size, 1);
assert.equal(new Set(apparel.rows.map((row) => row['Seller SKU ID'])).size, 5);
assert.equal(new Set(apparel.rows.map((row) => row['Model Name'])).size, 5);
assert.ok(apparel.rows.every((row) => row.MRP === 1499));
assert.ok(apparel.rows.every((row) => row['Your Selling Price'] === 399));
assert.ok(apparel.rows.every((row) => row['Product Title'].length <= 120));
assert.ok(apparel.rows.every((row) => ['S', 'M', 'L', 'XL', 'XXL'].includes(row.Size)));
assert.ok(apparel.seo.bullets.length >= 6);
assert.equal(apparel.rows[0].HSN, '61091000');
assert.equal(apparel.rows[0].Stock, 50);
assert.equal(apparel.rows[0]['Tax Code'], 'GST_5');
assert.equal(apparel.display_rows[0].image, 'data:image/jpeg;base64,AAAA');
assert.equal(apparel.rows[0]['Main Image URL'], '', 'offline rows leave image columns blank');
assert.equal(apparel.local, true);

const ladder = buildLocalCatalog({
  product_name: 'Cotton Printed Kurti',
  brand: 'Aura',
  base_mrp: 1499,
  selling_price: 399,
  price_ladder_mode: 'ladder',
});
assert.equal(ladder.rows.length, 5);
assert.equal(ladder.price_ladder_mode, 'ladder');
assert.ok(ladder.rows.every((row) => row['Your Selling Price'] <= row.MRP));
assert.ok(new Set(ladder.rows.map((row) => row['Your Selling Price'])).size > 1);

const plain = buildLocalCatalog({
  product_name: 'Stainless Steel Water Bottle',
  brand: 'Hydro',
  vertical: 'Home & Kitchen',
  base_mrp: 599,
  selling_price: 349,
});
assert.equal(plain.apparel, false);
assert.equal(plain.rows.length, 5);
assert.ok(plain.rows.every((row) => row.Size === ''));
assert.ok(plain.rows.every((row) => row['Your Selling Price'] <= row.MRP));
assert.equal(plain.detected.category, 'Home & Kitchen');

const big = buildLocalCatalog({
  product_name: 'Cotton Printed Kurti',
  brand: 'Aura',
  vertical: 'Clothing',
  base_mrp: 1499,
  selling_price: 399,
  price_ladder_mode: 'ladder',
  batch_count: 500,
});
assert.equal(big.rows.length, 500);
for (const field of ['Seller SKU ID', 'Model Name', 'Product Title', 'Key Features', 'Description', 'Search Keywords']) {
  assert.equal(new Set(big.rows.map((row) => row[field])).size, 500, `${field} must be unique`);
}
assert.ok(worstOverlap(big.rows) < 0.70, 'pairwise title similarity stays below 70%');
assert.ok(big.rows.every((row) => row['Your Selling Price'] <= row.MRP));

assert.equal(buildLocalCatalog({ product_name: 'X', brand: 'Y', batch_count: 1 }).rows.length, 5);
assert.equal(buildLocalCatalog({ product_name: 'X', brand: 'Y', batch_count: 9999 }).rows.length, 500);

console.log(
  'LOCAL_OK',
  apparel.rows.length,
  'sizes ·',
  apparel.rows[0]['Seller SKU ID'],
  '· 500 rows unique · worst title overlap',
  worstOverlap(big.rows).toFixed(3),
);
