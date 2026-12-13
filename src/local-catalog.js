/**
 * On-device catalogue generator.
 *
 * Used by the mobile app when the Railway backend is unreachable (cold start,
 * sleeping dyno, no internet). It mirrors the backend's smart-preview output so
 * rows, SKUs, apparel sizes and price ladders still work; only public image
 * hosting needs the server, so image columns stay empty and the preview uses
 * the picked photos as local thumbnails.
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

  const copy = fallbackCopy(productName, brand, detected, banned);
  const sizes = detected.apparel ? [...SIZE_CHART] : [];
  const variants = sizes.length ? sizes : [''];
  const mode = input.price_ladder_mode === 'ladder' ? 'ladder' : 'same';
  const prices = priceVariants(input.base_mrp, input.selling_price, variants.length, mode);

  const catalogId = `local${Date.now().toString(16)}${Math.random().toString(16).slice(2, 8)}`;
  const groupId = `GRP-${catalogId.slice(0, 10).toUpperCase()}`;
  const prefix = token(productName.split(/\s+/)[0], 'PROD');
  const brandToken = token(brand, 'BRAND');

  const stock = Math.round(number(defaults.stock, 100));
  const gst = Math.round(number(defaults.gst_percent ?? defaults.gst, 18));
  const hsn = text(defaults.hsn, detected.apparel ? '61091000' : '33049900');
  const country = text(defaults.country_of_origin, 'India');
  const displayImage = text(input.display_image);

  const baseTitle = clean(copy.title, banned + [brand]).trim() || productName;
  const rows = variants.map((size, index) => {
    const price = prices[index];
    const coreBase = `${brand} ${baseTitle}`.trim();
    const core = size ? `${coreBase} ${size} Size` : coreBase;
    const decor = ` | ${detected.color} ${detected.fabric}`;
    const budget = 120 - decor.length;
    const title = `${core.length > budget ? core.slice(0, Math.max(budget, 20)).replace(/[ ,\-|]+$/, '') : core}${decor}`;

    const row = {
      'Seller SKU ID': `${prefix}-${brandToken}${size ? `-${size}` : `-${String(index + 1).padStart(2, '0')}`}-${String(index + 1).padStart(3, '0')}`,
      'Listing Status': 'Active',
      Brand: brand,
      'Model Name': `${brandToken}-${detected.color.slice(0, 8).toUpperCase()}-${String(index + 1).padStart(3, '0')}`,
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
      Quantity: 1,
      'Items Included': `1 x ${productName}`,
      'Key Features': copy.bullets.join(', '),
      Description: copy.description,
      'Search Keywords': copy.keywords.join(', '),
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
    return ordered;
  });

  return {
    catalog_id: catalogId,
    created_at: Date.now(),
    local: true,
    product_name: productName,
    brand,
    detected,
    seo: {
      title: rows[0]['Product Title'],
      bullets: copy.bullets,
      description: copy.description,
      keywords: copy.keywords,
    },
    apparel: detected.apparel,
    sizes,
    group_id: groupId,
    price_ladder_mode: mode,
    image_urls: [],
    rows,
    display_rows: rows.map((row) => ({
      sku: row['Seller SKU ID'],
      title: row['Product Title'],
      size: row.Size || '—',
      mrp: row.MRP,
      price: row['Your Selling Price'],
      stock: row.Stock,
      image: displayImage,
    })),
    hosting_warning: 'Offline preview: photos upload automatically when the Railway server reconnects.',
  };
}
