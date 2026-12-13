/**
 * On-device catalogue generator.
 *
 * Used by the mobile app when the Railway backend is unreachable (cold start,
 * sleeping dyno, no internet). It mirrors the backend's smart-preview output so
 * rows, SKUs, model codes, titles, bullets, descriptions, keywords, apparel
 * sizes and price ladders still work for 5-500 listings; only public image
 * hosting needs the server, so image columns stay empty offline and the preview
 * uses the picked photos as local thumbnails.
 */

const SIZE_CHART = ['S', 'M', 'L', 'XL', 'XXL'];
const APPAREL_KEYWORDS = [
  'shirt', 't-shirt', 'tshirt', 'tee', 'kurti', 'kurta', 'dress', 'jeans',
  'saree', 'top', 'trouser', 'pant', 'skirt', 'jacket', 'hoodie',
  'sweatshirt', 'blouse', 'legging', 'co-ord', 'coord', 'gown', 'suit',
  'apparel', 'clothing', 'fashion', 'ethnic', 'western wear',
];
const COLORS = [
  'black', 'white', 'blue', 'navy', 'red', 'maroon', 'green', 'olive',
  'yellow', 'mustard', 'pink', 'peach', 'purple', 'lavender', 'grey', 'gray',
  'brown', 'beige', 'cream', 'orange', 'gold', 'silver', 'teal', 'turquoise',
];
const FABRICS = [
  'cotton', 'silk', 'denim', 'polyester', 'linen', 'rayon', 'georgette',
  'chiffon', 'wool', 'leather', 'net', 'velvet', 'satin', 'crepe', 'khadi',
];

const PACKS = [
  'Single Unit', 'Pack of 2', 'Pack of 3',
  'Combo Set of 4', 'Family Value Pack of 5', 'Mega Saver Pack',
];
const PACK_MULTIPLIERS = [1, 1.9, 2.75, 3.5, 4.2, 5];
const PACK_COUNTS = [1, 2, 3, 4, 5, 6];
const PACK_TAGS = ['SNG', 'P2', 'P3', 'C4', 'F5', 'MS6'];
const HOOKS = [
  'Daily Wear', 'Festive Edition', 'Travel Friendly',
  'Premium Gift Pack', 'All-Season Comfort', 'Office & Casual',
];
const FINISHES = ['Matte', 'Gloss', 'Satin', 'Textured', 'Soft Touch', 'Studio'];
const NETS = ['100 ml', '200 ml', '250 g', '500 g', '1 Unit', '2 Units'];
const MODEL_WORDS = ['Classic', 'Prime', 'Elite', 'Nova', 'Pro', 'Max', 'Plus', 'Lite'];
const CARE = [
  'Machine wash cold', 'Gentle hand wash', 'Wipe with a soft cloth',
  'Do not bleach', 'Air dry in shade', 'Iron on low heat',
];
const LEADS = [
  'Premium', 'Stylish', 'Durable', 'Comfortable',
  'Everyday', 'Gift-ready', 'Skin-friendly', 'Travel-ready',
];
const OPENERS = ['Presenting', 'Meet', 'Discover', 'Upgrade to', 'Choose', 'Explore'];

export const CANONICAL_COLUMNS = [
  'Seller SKU ID', 'Listing Status', 'Brand', 'Model Name', 'Product Title',
  'MRP', 'Your Selling Price', 'Minimum Order Quantity', 'Fulfillment by',
  'Procurement type', 'Procurement SLA', 'Stock', 'Shipping provider',
  'Local/Zonal/National handling fee', 'Length', 'Breadth', 'Height', 'Weight',
  'HSN', 'Luxury Cess', 'Tax Code', 'Country Of Origin', 'Manufacturer Details',
  'Packer Details', 'Shelf Life', 'Quantity', 'Items Included', 'Key Features',
  'Description', 'Search Keywords', 'Main Image URL', 'Other Image URL 1',
  'Other Image URL 2', 'Other Image URL 3',
];

function text(value, fallback = '') {
  const result = String(value ?? '').trim();
  return result || fallback;
}

function number(value, fallback) {
  const parsed = Number(value);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback;
}

function clampCount(value) {
  const parsed = Math.round(Number(value));
  if (!Number.isFinite(parsed)) return 5;
  return Math.max(5, Math.min(500, parsed));
}

function hasWord(haystack, needle) {
  return new RegExp(`(?<![a-z0-9])${needle.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?![a-z0-9])`).test(haystack);
}

function token(value, fallback, limit = 10) {
  const cleaned = String(value || '').replace(/[^A-Za-z0-9]/g, '').toUpperCase();
  return cleaned.slice(0, limit) || fallback;
}

function clean(value, banned) {
  let result = String(value ?? '');
  for (const item of banned) {
    if (item) result = result.replace(new RegExp(item.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'gi'), 'the product');
  }
  return result.replace(/\s{2,}/g, ' ').trim();
}

function detect(productName, vertical) {
  const haystack = `${productName} ${vertical}`.toLowerCase();
  const apparel = APPAREL_KEYWORDS.some((keyword) => hasWord(haystack, keyword));
  const color = COLORS.find((item) => hasWord(haystack, item)) || 'Multicolour';
  const fabric = FABRICS.find((item) => hasWord(haystack, item)) || (apparel ? 'Cotton' : 'Standard');
  const title = (word) => word.charAt(0).toUpperCase() + word.slice(1);
  return {
    category: text(vertical) || (apparel ? 'Clothing' : 'Home & Kitchen'),
    color: title(color),
    fabric: title(fabric),
    material: title(fabric),
    apparel,
    pattern: 'Solid',
    fit: apparel ? 'Regular' : 'Standard',
  };
}

function fallbackCopy(productName, brand, detected, banned) {
  const bullets = [
    `Premium quality ${productName.toLowerCase()} designed for everyday use`,
    `Attractive ${detected.color.toLowerCase()} finish with a ${detected.fabric.toLowerCase()} feel`,
    'Lightweight, durable and easy to maintain',
    'Skin friendly materials with neat stitching and finish',
    'Ready to gift packaging and consistent quality checks',
    'Suitable for daily wear, travel and gifting',
  ];
  const description =
    `Presenting the ${productName} from ${brand}. Crafted with care for customers who ` +
    `value comfort and durability. It features a ${detected.color.toLowerCase()} shade and a ` +
    `${detected.fabric.toLowerCase()} finish, making it a versatile choice for everyday use. ` +
    'Every unit is quality checked before dispatch.';
  const keywords = [
    productName, detected.color, detected.fabric, detected.category,
    'premium', 'daily use', 'gift', 'quality', 'comfortable', 'durable',
    'trendy', 'best seller',
  ];
  return {
    title: `${brand} ${productName}`.trim(),
    bullets: bullets.map((item) => clean(item, banned)),
    description: clean(description, banned),
    keywords: keywords.map((item) => clean(item, banned)),
  };
}

function variation(index) {
  const packIndex = index % PACKS.length;
  const block = Math.floor(index / PACKS.length);
  const modelWord = MODEL_WORDS[(index * 3) % MODEL_WORDS.length];
  const letter = String.fromCharCode(65 + (index % 26));
  const styleCode = `${modelWord.slice(0, 2).toUpperCase()}${letter}`;
  return {
    pack: PACKS[packIndex],
    packCount: PACK_COUNTS[packIndex],
    packTag: PACK_TAGS[packIndex],
    hook: HOOKS[(index + block) % HOOKS.length],
    finish: FINISHES[(index * 5 + block) % FINISHES.length],
    net: NETS[block % NETS.length],
    styleCode,
    model: `LF-${styleCode}-${String(index + 1).padStart(3, '0')}`,
  };
}

function rowPrices(index, baseMrp, sellingPrice, pack, mode, apparel) {
  const mrp = Math.max(1, Math.round(number(baseMrp, 999)));
  const selling = Math.min(mrp, Math.max(1, Math.round(number(sellingPrice, Math.round(mrp * 0.65)))));
  if (mode !== 'ladder') return { mrp, price: selling };

  const micro = 5 + ((index * 17 + mrp * 100 + selling * 100) % 31);
  if (apparel) {
    const step = Math.max(10, Math.round(selling * 0.03));
    return { mrp, price: Math.min(mrp, selling + (index % 5) * step + micro) };
  }
  const multiplier = PACK_MULTIPLIERS[PACKS.indexOf(pack)] || 1;
  const rowMrp = Math.round(mrp * multiplier + micro);
  return { mrp: rowMrp, price: Math.min(rowMrp, Math.round(selling * multiplier + micro)) };
}

function buildTitle(brand, core, size, v) {
  const tail = [
    size ? `${size} Size` : '',
    v.pack,
    v.hook,
    size ? '' : `(${v.net})`,
    v.model,
  ].filter(Boolean);
  const fixed = [brand, ...tail].filter(Boolean).join(' | ');
  const budget = Math.max(24, 120 - fixed.length - 3);
  const shortCore = String(core || 'Premium Product').slice(0, budget).replace(/[ ,\-|]+$/, '');
  return [brand, shortCore, ...tail].filter(Boolean).join(' | ').slice(0, 120).replace(/[ |,-]+$/, '');
}

function wordSet(value) {
  return new Set(String(value || '').toLowerCase().match(/[a-z0-9]+/g) || []);
}

function overlap(left, right) {
  const union = new Set([...left, ...right]);
  let shared = 0;
  for (const word of left) if (right.has(word)) shared += 1;
  return union.size ? shared / union.size : 0;
}

function enforceTitleDiversity(rows) {
  const seen = [];
  rows.forEach((row, index) => {
    let title = row['Product Title'];
    const words = wordSet(title);
    let attempt = 0;
    while (seen.some((previous) => overlap(words, previous) >= 0.70)) {
      attempt += 1;
      const suffix = `V${index + 1}E${attempt}`;
      title = `${title} ${suffix}`;
      words.add(suffix.toLowerCase());
      if (attempt >= 40) break;
    }
    row['Product Title'] = title;
    seen.push(words);
  });
}

function varyCopy(index, v, size, baseBullets, baseDescription, baseKeywords, productName) {
  let bullets = baseBullets.filter(Boolean);
  if (!bullets.length) {
    bullets = [
      `Premium quality ${productName.toLowerCase()} for everyday use`,
      'Lightweight, durable and easy to maintain',
      'Quality checked before dispatch',
    ];
  }
  const offset = index % bullets.length;
  bullets = [...bullets.slice(offset), ...bullets.slice(0, offset)];
  while (bullets.length < 6) {
    bullets.push(`Thoughtful ${productName.toLowerCase()} design for comfortable everyday use`);
  }
  bullets = bullets.slice(0, 6);
  bullets[5] = `${CARE[index % CARE.length]} · ${v.pack} ${v.hook} (${size || v.net}) · ${v.model}`;
  bullets[0] = `${LEADS[index % LEADS.length]}: ${bullets[0]}`;

  const description = (
    `${text(baseDescription, `Presenting the ${productName}.`)} ` +
    `${OPENERS[index % OPENERS.length]} the ${v.pack.toLowerCase()} in a ${v.finish.toLowerCase()} finish, ` +
    `ideal for ${v.hook.toLowerCase()} and packed as ${size ? `${size} size` : v.net}. ` +
    `Style ${v.model} is quality checked before dispatch.`
  ).replace(/\s{2,}/g, ' ').trim();

  let keywords = baseKeywords.filter(Boolean);
  if (keywords.length) {
    const kOffset = index % keywords.length;
    keywords = [...keywords.slice(kOffset), ...keywords.slice(0, kOffset)];
  }
  keywords = [
    ...keywords.slice(0, 8), v.pack, v.hook, v.finish, size || v.net,
    v.model, `${v.packCount} unit pack`,
  ];
  return { bullets, description, keywords };
}

/**
 * Price a row set from explicit MRP/selling price.
 * `same` repeats the price; `ladder` steps up per size and never exceeds MRP.
 */
export function priceVariants(baseMrp, sellingPrice, count, mode) {
  const mrp = Math.max(1, Math.round(number(baseMrp, 999)));
  const selling = Math.min(mrp, Math.max(1, Math.round(number(sellingPrice, Math.round(mrp * 0.65)))));
  const step = Math.max(10, Math.round(selling * 0.03));
  const prices = [];
  for (let index = 0; index < count; index += 1) {
    const price = mode === 'ladder' ? Math.min(mrp, selling + index * step) : selling;
    prices.push({ mrp, price });
  }
  return prices;
}

export function buildLocalCatalog(input = {}) {
  const productName = text(input.product_name, 'Premium Product');
  const brand = text(input.brand, 'Generic');
  const vertical = text(input.vertical);
  const defaults = input.seller_defaults || {};
  const detected = detect(productName, vertical);
  const banned = [brand, 'Flipkart', 'Amazon', 'Meesho'];
  const batchCount = clampCount(input.batch_count);

  const copy = fallbackCopy(productName, brand, detected, banned);
  const sizes = detected.apparel ? [...SIZE_CHART] : [];
  const mode = input.price_ladder_mode === 'ladder' ? 'ladder' : 'same';

  const catalogId = `local${Date.now().toString(16)}${Math.random().toString(16).slice(2, 8)}`;
  const groupId = `GRP-${catalogId.slice(0, 10).toUpperCase()}`;
  const brandToken = token(brand, 'BRAND');
  const category = token(vertical, detected.apparel ? 'APRL' : 'HOME', 4);
  const core = copy.title.replace(new RegExp(brand.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'gi'), '').trim()
    || productName;

  const stock = Math.round(number(defaults.stock, 100));
  const gst = Math.round(number(defaults.gst_percent ?? defaults.gst, 18));
  const hsn = text(defaults.hsn, detected.apparel ? '61091000' : '33049900');
  const country = text(defaults.country_of_origin, 'India');
  const displayImage = text(input.display_image);

  const rows = [];
  for (let index = 0; index < batchCount; index += 1) {
    const v = variation(index);
    const size = sizes.length ? sizes[index % sizes.length] : '';
    const price = rowPrices(index, input.base_mrp, input.selling_price, v.pack, mode, Boolean(sizes.length));
    const sku = `${brandToken}-${category}-${v.packTag}-${v.styleCode}-${String(index + 1).padStart(3, '0')}`;
    const title = buildTitle(brand, core, size, v);
    const rowCopy = varyCopy(
      index, v, size, copy.bullets, copy.description, copy.keywords, productName,
    );

    const row = {
      'Seller SKU ID': sku,
      'Listing Status': 'Active',
      Brand: brand,
      'Model Name': v.model,
      'Product Title': title,
      MRP: price.mrp,
      'Your Selling Price': price.price,
      'Minimum Order Quantity': 1,
      'Fulfillment by': 'Seller',
      'Procurement type': index % 2 === 0 ? 'Express' : 'Regular',
      'Procurement SLA': 2,
      Stock: stock,
      'Shipping provider': 'Standard',
      'Local/Zonal/National handling fee': 0,
      Length: number(defaults.length, 25),
      Breadth: number(defaults.breadth, 20),
      Height: number(defaults.height, 5),
      Weight: number(defaults.weight, 0.5),
      HSN: hsn,
      'Luxury Cess': 0,
      'Tax Code': `GST_${gst}`,
      'Country Of Origin': country,
      'Manufacturer Details': text(defaults.manufacturer, 'Manufacturer details as per label'),
      'Packer Details': text(defaults.packer, 'Packer details as per label'),
      'Shelf Life': text(defaults.shelf_life, '24 months'),
      Quantity: v.packCount,
      'Items Included': `${v.packCount} x ${productName}`,
      'Key Features': rowCopy.bullets.map((item) => clean(item, banned)).join(', '),
      Description: clean(rowCopy.description, banned),
      'Search Keywords': rowCopy.keywords.map((item) => clean(item, banned)).join(', '),
      'Main Image URL': '',
      'Other Image URL 1': '',
      'Other Image URL 2': '',
      'Other Image URL 3': '',
      Size: size,
      'Group ID': groupId,
      Color: detected.color,
      Fabric: detected.fabric,
      Material: detected.material,
      Pattern: detected.pattern,
      Fit: detected.fit,
      Type: detected.category,
    };
    const ordered = {};
    for (const column of CANONICAL_COLUMNS) ordered[column] = row[column];
    for (const [key, value] of Object.entries(row)) if (!(key in ordered)) ordered[key] = value;
    rows.push(ordered);
  }

  enforceTitleDiversity(rows);

  return {
    catalog_id: catalogId,
    created_at: Date.now(),
    local: true,
    batch_count: rows.length,
    product_name: productName,
    brand,
    detected,
    seo: {
      title: rows[0]['Product Title'],
      bullets: rows[0]['Key Features'].split(', '),
      description: rows[0].Description,
      keywords: rows[0]['Search Keywords'].split(', '),
    },
    apparel: detected.apparel,
    sizes,
    group_id: groupId,
    price_ladder_mode: mode,
    image_urls: [],
    rows,
    display_rows: rows.map((row) => ({
      sku: row['Seller SKU ID'],
      model: row['Model Name'],
      title: row['Product Title'],
      size: row.Size || '—',
      mrp: row.MRP,
      price: row['Your Selling Price'],
      stock: row.Stock,
      image: displayImage,
      images: [],
    })),
    hosting_warning: 'Offline preview: photos upload automatically when the Railway server reconnects.',
  };
}
