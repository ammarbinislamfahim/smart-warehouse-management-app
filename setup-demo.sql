-- Demo setup (Bangladesh BDT / Tk), safe to re-run

CREATE DATABASE IF NOT EXISTS warehouse;
USE warehouse;

CREATE TABLE IF NOT EXISTS warehouses (
  id           VARCHAR(50)  PRIMARY KEY,
  name         VARCHAR(100) NOT NULL,
  address      VARCHAR(200) NOT NULL DEFAULT '',
  manager_name VARCHAR(100) NOT NULL DEFAULT '',
  capacity     INT          NOT NULL DEFAULT 1000,
  active       BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS suppliers (
  id             VARCHAR(50)  PRIMARY KEY,
  name           VARCHAR(100) NOT NULL,
  contact_name   VARCHAR(100) NOT NULL DEFAULT '',
  email          VARCHAR(120) NOT NULL DEFAULT '',
  phone          VARCHAR(40)  NOT NULL DEFAULT '',
  address        VARCHAR(200) NOT NULL DEFAULT '',
  lead_time_days INT          NOT NULL DEFAULT 7,
  notes          VARCHAR(255) NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS products (
  id            VARCHAR(50)   PRIMARY KEY,
  name          VARCHAR(100)  NOT NULL,
  category      VARCHAR(60)   NOT NULL DEFAULT 'General',
  supplier_id   VARCHAR(50)   NULL,
  warehouse_id  VARCHAR(50)   NULL,
  bin_location  VARCHAR(40)   NOT NULL DEFAULT 'A-01-01',
  making_date   DATE          NOT NULL,
  expiry_date   DATE          NOT NULL,
  cost_price    DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  price         DECIMAL(10,2) NOT NULL,
  quantity      INT           NOT NULL DEFAULT 0,
  reorder_level INT           NOT NULL DEFAULT 10,
  unit          VARCHAR(20)   NOT NULL DEFAULT 'pcs',
  CONSTRAINT fk_products_supplier  FOREIGN KEY (supplier_id)  REFERENCES suppliers(id)  ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT fk_products_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id) ON DELETE SET NULL ON UPDATE CASCADE
);

ALTER TABLE products ADD COLUMN IF NOT EXISTS category      VARCHAR(60)   NOT NULL DEFAULT 'General';
ALTER TABLE products ADD COLUMN IF NOT EXISTS supplier_id   VARCHAR(50)   NULL;
ALTER TABLE products ADD COLUMN IF NOT EXISTS warehouse_id  VARCHAR(50)   NULL;
ALTER TABLE products ADD COLUMN IF NOT EXISTS bin_location  VARCHAR(40)   NOT NULL DEFAULT 'A-01-01';
ALTER TABLE products ADD COLUMN IF NOT EXISTS cost_price    DECIMAL(10,2) NOT NULL DEFAULT 0.00;
ALTER TABLE products ADD COLUMN IF NOT EXISTS reorder_level INT           NOT NULL DEFAULT 10;
ALTER TABLE products ADD COLUMN IF NOT EXISTS unit          VARCHAR(20)   NOT NULL DEFAULT 'pcs';

CREATE TABLE IF NOT EXISTS stock_movements (
  id              BIGINT       AUTO_INCREMENT PRIMARY KEY,
  product_id      VARCHAR(50)  NOT NULL,
  warehouse_id    VARCHAR(50)  NULL,
  movement_type   VARCHAR(30)  NOT NULL,
  quantity_delta  INT          NOT NULL,
  quantity_before INT          NOT NULL,
  quantity_after  INT          NOT NULL,
  reference_no    VARCHAR(60)  NOT NULL DEFAULT '',
  reason          VARCHAR(255) NOT NULL DEFAULT '',
  created_by      VARCHAR(60)  NOT NULL DEFAULT 'Operations',
  created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  prev_hash       CHAR(64)     NOT NULL DEFAULT '',
  entry_hash      CHAR(64)     NOT NULL DEFAULT '',
  CONSTRAINT fk_movements_product   FOREIGN KEY (product_id)   REFERENCES products(id)   ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT fk_movements_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id) ON DELETE SET NULL ON UPDATE CASCADE
);

ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS prev_hash  CHAR(64) NOT NULL DEFAULT '';
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS entry_hash CHAR(64) NOT NULL DEFAULT '';

CREATE TABLE IF NOT EXISTS warehouse_orders (
  id            VARCHAR(50)   PRIMARY KEY,
  order_type    VARCHAR(20)   NOT NULL,
  partner_name  VARCHAR(120)  NOT NULL,
  supplier_id   VARCHAR(50)   NULL,
  warehouse_id  VARCHAR(50)   NULL,
  status        VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
  order_date    DATE          NOT NULL,
  expected_date DATE          NOT NULL,
  notes         VARCHAR(255)  NOT NULL DEFAULT '',
  created_at    TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_orders_supplier  FOREIGN KEY (supplier_id)  REFERENCES suppliers(id)  ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT fk_orders_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id) ON DELETE SET NULL ON UPDATE CASCADE
);

CREATE TABLE IF NOT EXISTS warehouse_order_items (
  id         BIGINT        AUTO_INCREMENT PRIMARY KEY,
  order_id   VARCHAR(50)   NOT NULL,
  product_id VARCHAR(50)   NOT NULL,
  quantity   INT           NOT NULL,
  unit_price DECIMAL(10,2) NOT NULL,
  CONSTRAINT fk_order_items_order   FOREIGN KEY (order_id)   REFERENCES warehouse_orders(id) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT fk_order_items_product FOREIGN KEY (product_id) REFERENCES products(id)         ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Optional: configure a dedicated MariaDB/MySQL app account via environment variables
-- CREATE USER IF NOT EXISTS 'warehouse_user'@'localhost' IDENTIFIED BY '<your-password>';
-- GRANT ALL PRIVILEGES ON warehouse.* TO 'warehouse_user'@'localhost';
-- FLUSH PRIVILEGES;

-- Reset demo records in FK order
DELETE FROM warehouse_order_items;
DELETE FROM warehouse_orders;
DELETE FROM stock_movements;
DELETE FROM products;
DELETE FROM suppliers;
DELETE FROM warehouses;

INSERT INTO warehouses (id, name, address, manager_name, capacity, active) VALUES
  ('WH-DHAKA', 'Tejgaon Distribution Hub', '142 Tejgaon Industrial Area, Dhaka', 'Nadia Rahman', 4500, TRUE),
  ('WH-CTG',   'Chattogram Cold Annex',    '18 Patenga Port Rd, Chattogram',     'Tariq Hasan',  1800, TRUE),
  ('WH-GZP',   'Gazipur Overflow Depot',   '95 Tongi Logistics Park, Gazipur',   'Sadia Karim',  2500, TRUE);

INSERT INTO suppliers (id, name, contact_name, email, phone, address, lead_time_days, notes) VALUES
  ('SUP-01', 'Meghna Dairy & Agro',    'Imran Chowdhury', 'orders@meghnadairy.example',  '+880-1711-000142', 'Savar Dairy Zone, Dhaka',       2, 'Chilled dairy and bakery deliveries Tue/Thu'),
  ('SUP-02', 'Padma Imports Ltd.',     'Elena Sultana',   'supply@padmaimports.example', '+880-1819-000198', 'Agrabad Commercial, Chattogram', 7, 'Imported olive oil, pasta, and canned goods'),
  ('SUP-03', 'Sylhet Roast & Tea Co.', 'Tanvir Ahmed',    'wholesale@sylhetroast.example','+880-1912-000174', 'Zindabazar, Sylhet',             4, 'Roasted coffee, tea, and confectionery'),
  ('SUP-04', 'Bengal Dry Staples',     'Farhana Islam',   'dispatch@bengaldry.example',  '+880-1614-000129', 'Narayanganj River Terminal',     5, 'Bulk rice, cooking oil, salt, and pantry');

INSERT INTO products (id, name, category, supplier_id, warehouse_id, bin_location, making_date, expiry_date, cost_price, price, quantity, reorder_level, unit) VALUES
  ('P001', 'whole milk 1l',       'Dairy & Chilled', 'SUP-01', 'WH-CTG',   'C-01-02', DATE_SUB(CURDATE(), INTERVAL 40 DAY), DATE_SUB(CURDATE(), INTERVAL 5 DAY),    72.00,   95.00,  24, 20, 'carton'),
  ('P002', 'greek yogurt 500g',   'Dairy & Chilled', 'SUP-01', 'WH-CTG',   'C-01-05', DATE_SUB(CURDATE(), INTERVAL 60 DAY), DATE_SUB(CURDATE(), INTERVAL 12 DAY),  145.00,  210.00,  18, 15, 'tub'),
  ('P003', 'white bread loaf',    'Bakery',          'SUP-01', 'WH-DHAKA', 'B-02-01', DATE_SUB(CURDATE(), INTERVAL 3 DAY),  DATE_ADD(CURDATE(), INTERVAL 4 DAY),    45.00,   65.00,  60, 25, 'loaf'),
  ('P004', 'farm eggs x12',       'Dairy & Chilled', 'SUP-01', 'WH-CTG',   'C-02-01', DATE_SUB(CURDATE(), INTERVAL 10 DAY), DATE_ADD(CURDATE(), INTERVAL 11 DAY),  132.00,  165.00,  40, 20, 'tray'),
  ('P005', 'cheddar cheese 250g', 'Dairy & Chilled', 'SUP-01', 'WH-CTG',   'C-02-04', DATE_SUB(CURDATE(), INTERVAL 25 DAY), DATE_ADD(CURDATE(), INTERVAL 21 DAY),  310.00,  420.00,  15, 15, 'block'),
  ('P006', 'mango juice 2l',      'Beverages',       'SUP-01', 'WH-CTG',   'C-03-01', DATE_SUB(CURDATE(), INTERVAL 15 DAY), DATE_ADD(CURDATE(), INTERVAL 28 DAY),  155.00,  220.00,   8, 15, 'bottle'),
  ('P007', 'olive oil 750ml',     'Oils & Pantry',   'SUP-02', 'WH-DHAKA', 'A-04-11', DATE_SUB(CURDATE(), INTERVAL 90 DAY), DATE_ADD(CURDATE(), INTERVAL 300 DAY), 980.00, 1350.00,   4, 12, 'bottle'),
  ('P008', 'basmati rice 5kg',    'Dry Goods',       'SUP-04', 'WH-DHAKA', 'A-01-03', DATE_SUB(CURDATE(), INTERVAL 70 DAY), DATE_ADD(CURDATE(), INTERVAL 400 DAY), 820.00, 1050.00,   6, 15, 'bag'),
  ('P009', 'canned tomatoes',     'Oils & Pantry',   'SUP-02', 'WH-GZP',   'D-01-08', DATE_SUB(CURDATE(), INTERVAL 50 DAY), DATE_ADD(CURDATE(), INTERVAL 500 DAY),  85.00,  130.00, 240, 40, 'tin'),
  ('P010', 'pasta penne 1kg',     'Dry Goods',       'SUP-02', 'WH-DHAKA', 'A-02-07', DATE_SUB(CURDATE(), INTERVAL 45 DAY), DATE_ADD(CURDATE(), INTERVAL 450 DAY), 195.00,  280.00, 180, 30, 'pack'),
  ('P011', 'sylhet coffee 1kg',   'Beverages',       'SUP-03', 'WH-DHAKA', 'A-05-02', DATE_SUB(CURDATE(), INTERVAL 30 DAY), DATE_ADD(CURDATE(), INTERVAL 365 DAY), 890.00, 1280.00,  52, 15, 'bag'),
  ('P012', 'dark chocolate 100g', 'Confectionery',   'SUP-03', 'WH-GZP',   'D-02-04', DATE_SUB(CURDATE(), INTERVAL 20 DAY), DATE_ADD(CURDATE(), INTERVAL 240 DAY), 180.00,  260.00, 160, 25, 'bar'),
  ('P013', 'frozen peas 1kg',     'Frozen Foods',    'SUP-04', 'WH-CTG',   'C-04-01', DATE_SUB(CURDATE(), INTERVAL 35 DAY), DATE_ADD(CURDATE(), INTERVAL 330 DAY), 165.00,  240.00,  95, 20, 'pack'),
  ('P014', 'soybean oil 2l',      'Oils & Pantry',   'SUP-04', 'WH-GZP',   'D-03-02', DATE_SUB(CURDATE(), INTERVAL 55 DAY), DATE_ADD(CURDATE(), INTERVAL 280 DAY), 295.00,  365.00,  70, 20, 'bottle'),
  ('P015', 'table salt 1kg',      'Dry Goods',       'SUP-04', 'WH-GZP',   'D-04-06', DATE_SUB(CURDATE(), INTERVAL 80 DAY), DATE_ADD(CURDATE(), INTERVAL 900 DAY),  28.00,   42.00, 300, 50, 'pack');

INSERT INTO warehouse_orders (id, order_type, partner_name, supplier_id, warehouse_id, status, order_date, expected_date, notes) VALUES
  ('PO-2026-101', 'PURCHASE', 'Padma Imports Ltd.',     'SUP-02', 'WH-DHAKA', 'PENDING',   DATE_SUB(CURDATE(), INTERVAL 2 DAY), DATE_ADD(CURDATE(), INTERVAL 3 DAY), 'Restock olive oil and pasta'),
  ('PO-2026-102', 'PURCHASE', 'Bengal Dry Staples',     'SUP-04', 'WH-DHAKA', 'PENDING',   DATE_SUB(CURDATE(), INTERVAL 1 DAY), DATE_ADD(CURDATE(), INTERVAL 5 DAY), 'Urgent basmati rice replenishment'),
  ('SO-2026-201', 'DISPATCH', 'Gulshan Superstore',     NULL,     'WH-DHAKA', 'PENDING',   CURDATE(),                           DATE_ADD(CURDATE(), INTERVAL 1 DAY), 'Morning retail delivery across Zone A & D'),
  ('SO-2026-202', 'DISPATCH', 'Banani Cafe Network',    NULL,     'WH-DHAKA', 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 4 DAY), DATE_SUB(CURDATE(), INTERVAL 3 DAY), 'Delivered on schedule');

INSERT INTO warehouse_order_items (order_id, product_id, quantity, unit_price) VALUES
  ('PO-2026-101', 'P007', 36,  980.00),
  ('PO-2026-101', 'P010', 80,  195.00),
  ('PO-2026-102', 'P008', 50,  820.00),
  ('SO-2026-201', 'P009', 40,  130.00),
  ('SO-2026-201', 'P011', 12, 1280.00),
  ('SO-2026-201', 'P010', 18,  280.00),
  ('SO-2026-201', 'P003', 15,   65.00),
  ('SO-2026-202', 'P011', 15, 1280.00),
  ('SO-2026-202', 'P012', 40,  260.00);

-- Tamper-evident SHA-256 hash chain for seeded stock movements
SET @h0 = REPEAT('0', 64);
SET @h1 = SHA2(CONCAT(@h0, '|P011|RECEIPT|67|0|67|PO-2026-094|Initial batch intake|Nadia Rahman'), 256);
SET @h2 = SHA2(CONCAT(@h1, '|P011|DISPATCH|-15|67|52|SO-2026-202|Fulfilled Banani Cafe Network order|Nadia Rahman'), 256);
SET @h3 = SHA2(CONCAT(@h2, '|P012|DISPATCH|-40|200|160|SO-2026-202|Fulfilled Banani Cafe Network order|Sadia Karim'), 256);
SET @h4 = SHA2(CONCAT(@h3, '|P007|DISPATCH|-8|12|4|SO-2026-198|Dhanmondi restaurant dispatch|Nadia Rahman'), 256);
SET @h5 = SHA2(CONCAT(@h4, '|P008|ADJUSTMENT|-2|8|6|ADJ-0012|Damaged bag during rack move|Tariq Hasan'), 256);
SET @h6 = SHA2(CONCAT(@h5, '|P003|RECEIPT|60|0|60|PO-2026-099|Morning bakery intake|Nadia Rahman'), 256);

INSERT INTO stock_movements (product_id, warehouse_id, movement_type, quantity_delta, quantity_before, quantity_after, reference_no, reason, created_by, created_at, prev_hash, entry_hash) VALUES
  ('P011', 'WH-DHAKA', 'RECEIPT',     67,   0,  67, 'PO-2026-094', 'Initial batch intake',                 'Nadia Rahman', DATE_SUB(NOW(), INTERVAL 7 DAY),  @h0, @h1),
  ('P011', 'WH-DHAKA', 'DISPATCH',   -15,  67,  52, 'SO-2026-202', 'Fulfilled Banani Cafe Network order',  'Nadia Rahman', DATE_SUB(NOW(), INTERVAL 3 DAY),  @h1, @h2),
  ('P012', 'WH-GZP',   'DISPATCH',   -40, 200, 160, 'SO-2026-202', 'Fulfilled Banani Cafe Network order',  'Sadia Karim',  DATE_SUB(NOW(), INTERVAL 3 DAY),  @h2, @h3),
  ('P007', 'WH-DHAKA', 'DISPATCH',    -8,  12,   4, 'SO-2026-198', 'Dhanmondi restaurant dispatch',        'Nadia Rahman', DATE_SUB(NOW(), INTERVAL 2 DAY),  @h3, @h4),
  ('P008', 'WH-DHAKA', 'ADJUSTMENT',  -2,   8,   6, 'ADJ-0012',    'Damaged bag during rack move',         'Tariq Hasan',  DATE_SUB(NOW(), INTERVAL 1 DAY),  @h4, @h5),
  ('P003', 'WH-DHAKA', 'RECEIPT',     60,   0,  60, 'PO-2026-099', 'Morning bakery intake',                'Nadia Rahman', DATE_SUB(NOW(), INTERVAL 12 HOUR),@h5, @h6);

SELECT COUNT(*) AS products_loaded FROM products;
