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

-- Optional: create a dedicated MariaDB/MySQL app account with your chosen password
-- CREATE USER IF NOT EXISTS 'warehouse_user'@'localhost' IDENTIFIED BY '<your-password>';
-- GRANT ALL PRIVILEGES ON warehouse.* TO 'warehouse_user'@'localhost';
-- FLUSH PRIVILEGES;
