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
assert.equal(new Set(apparel.rows.map((row) => row['Group ID'])).size, 1);
assert.equal(new Set(apparel.rows.map((row) => row['Seller SKU ID'])).size, 5);
assert.ok(apparel.rows.every((row) => row.MRP === 1499));
assert.ok(apparel.rows.every((row) => row['Your Selling Price'] === 399));
assert.ok(apparel.rows.every((row) => row['Product Title'].length <= 120));
assert.ok(apparel.rows.every((row) => ['S', 'M', 'L', 'XL', 'XXL'].includes(row.Size)));
assert.equal(apparel.seo.bullets.length, 6);
assert.ok(apparel.rows.every((row) => row['Key Features'].includes('Premium quality')));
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
assert.deepEqual(
  ladder.rows.map((row) => row['Your Selling Price']),
  [399, 411, 423, 435, 447],
);
assert.equal(ladder.price_ladder_mode, 'ladder');

const plain = buildLocalCatalog({
  product_name: 'Stainless Steel Water Bottle',
  brand: 'Hydro',
  vertical: 'Home & Kitchen',
  base_mrp: 599,
  selling_price: 349,
});
assert.equal(plain.apparel, false);
assert.equal(plain.rows.length, 1);
assert.equal(plain.rows[0].Size, '');
assert.equal(plain.rows[0]['Your Selling Price'], 349);
assert.equal(plain.detected.category, 'Home & Kitchen');

console.log('LOCAL_OK', apparel.rows.length, 'sizes ·', apparel.rows[0]['Seller SKU ID'], '· ladder', ladder.rows.map((r) => r['Your Selling Price']).join('/'));
