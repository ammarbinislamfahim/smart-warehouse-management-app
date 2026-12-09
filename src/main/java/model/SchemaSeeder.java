package model;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

import model.StockMovement.MovementType;

/**
 * Builds the schema and demo dataset on first use. Covers embedded H2 (MySQL
 * compatibility mode) for the offline desktop app, and Postgres for the hosted
 * central server, which also starts out empty.
 */
public final class SchemaSeeder {

    private SchemaSeeder() {
    }

    public static void initializeIfEmpty(Connection c) throws SQLException {
        initializeIfEmpty(c, false);
    }

    public static void initializeIfEmpty(Connection c, boolean postgres) throws SQLException {
        createSchema(c, postgres);
        try (var st = c.createStatement();
             var rs = st.executeQuery("SELECT COUNT(*) FROM products")) {
            if (rs.next() && rs.getInt(1) > 0) {
                return;
            }
        }
        boolean oldAutoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
            seedWarehouses(c);
            seedSuppliers(c);
            seedProducts(c);
            seedOrders(c);
            seedOrderItems(c);
            seedMovements(c);
            c.commit();
        } catch (SQLException ex) {
            c.rollback();
            throw ex;
        } finally {
            c.setAutoCommit(oldAutoCommit);
        }
    }

    private static void createSchema(Connection c, boolean postgres) throws SQLException {
        // Only difference between the two dialects here is how they spell auto-increment.
        String autoId = postgres ? "BIGSERIAL PRIMARY KEY" : "BIGINT AUTO_INCREMENT PRIMARY KEY";
        try (Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS warehouses (
                      id           VARCHAR(50)  PRIMARY KEY,
                      name         VARCHAR(100) NOT NULL,
                      address      VARCHAR(200) NOT NULL DEFAULT '',
                      manager_name VARCHAR(100) NOT NULL DEFAULT '',
                      capacity     INT          NOT NULL DEFAULT 1000,
                      active       BOOLEAN      NOT NULL DEFAULT TRUE
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS suppliers (
                      id             VARCHAR(50)  PRIMARY KEY,
                      name           VARCHAR(100) NOT NULL,
                      contact_name   VARCHAR(100) NOT NULL DEFAULT '',
                      email          VARCHAR(120) NOT NULL DEFAULT '',
                      phone          VARCHAR(40)  NOT NULL DEFAULT '',
                      address        VARCHAR(200) NOT NULL DEFAULT '',
                      lead_time_days INT          NOT NULL DEFAULT 7,
                      notes          VARCHAR(255) NOT NULL DEFAULT ''
                    )""");
            st.execute("""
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
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS stock_movements (
                      id              %s,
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
                    )""".formatted(autoId));
            st.execute("""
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
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS warehouse_order_items (
                      id         %s,
                      order_id   VARCHAR(50)   NOT NULL,
                      product_id VARCHAR(50)   NOT NULL,
                      quantity   INT           NOT NULL,
                      unit_price DECIMAL(10,2) NOT NULL,
                      CONSTRAINT fk_order_items_order   FOREIGN KEY (order_id)   REFERENCES warehouse_orders(id) ON DELETE CASCADE ON UPDATE CASCADE,
                      CONSTRAINT fk_order_items_product FOREIGN KEY (product_id) REFERENCES products(id)         ON DELETE RESTRICT ON UPDATE CASCADE
                    )""".formatted(autoId));
        }
        ensureSyncTables(c);
        ensureAuthTables(c);
    }

    /**
     * Remembers which offline operations have already been applied, so a phone that
     * retries a push after losing signal cannot record the same movement twice.
     * Same SQL works on MySQL, H2 and Postgres, so no dialect flag is needed.
     */
    public static void ensureSyncTables(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS sync_applied_ops (
                      op_id      VARCHAR(60)  PRIMARY KEY,
                      device_id  VARCHAR(80)  NOT NULL DEFAULT '',
                      op_kind    VARCHAR(40)  NOT NULL DEFAULT '',
                      applied_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )""");
        }
    }

    /**
     * The accounts people sign in with and the sessions handed out to their
     * devices. Whichever server owns this database decides who may sign in, so
     * the website, the desktop app and the phone all obey the same user list.
     */
    public static void ensureAuthTables(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                      username      VARCHAR(40)  PRIMARY KEY,
                      password_hash VARCHAR(255) NOT NULL,
                      full_name     VARCHAR(100) NOT NULL DEFAULT '',
                      role          VARCHAR(20)  NOT NULL DEFAULT 'STAFF',
                      active        BOOLEAN      NOT NULL DEFAULT TRUE,
                      created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      last_login_at TIMESTAMP    NULL
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS auth_sessions (
                      token      VARCHAR(64)  PRIMARY KEY,
                      username   VARCHAR(40)  NOT NULL,
                      device_id  VARCHAR(80)  NOT NULL DEFAULT '',
                      created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      expires_at TIMESTAMP    NOT NULL,
                      CONSTRAINT fk_sessions_user FOREIGN KEY (username) REFERENCES users(username) ON DELETE CASCADE ON UPDATE CASCADE
                    )""");
        }
    }

    private static void seedWarehouses(Connection c) throws SQLException {
        var sql = "INSERT INTO warehouses (id, name, address, manager_name, capacity, active) VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            addWh(ps, "WH-DHAKA", "Tejgaon Distribution Hub", "142 Tejgaon Industrial Area, Dhaka", "Nadia Rahman", 4500);
            addWh(ps, "WH-CTG", "Chattogram Cold Annex", "18 Patenga Port Rd, Chattogram", "Tariq Hasan", 1800);
            addWh(ps, "WH-GZP", "Gazipur Overflow Depot", "95 Tongi Logistics Park, Gazipur", "Sadia Karim", 2500);
        }
    }

    private static void addWh(PreparedStatement ps, String id, String name, String addr, String mgr, int cap)
            throws SQLException {
        ps.setString(1, id);
        ps.setString(2, name);
        ps.setString(3, addr);
        ps.setString(4, mgr);
        ps.setInt(5, cap);
        ps.setBoolean(6, true);
        ps.executeUpdate();
    }

    private static void seedSuppliers(Connection c) throws SQLException {
        var sql = "INSERT INTO suppliers (id, name, contact_name, email, phone, address, lead_time_days, notes) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            addSup(ps, "SUP-01", "Meghna Dairy & Agro", "Imran Chowdhury", "orders@meghnadairy.example", "+880-1711-000142", "Savar Dairy Zone, Dhaka", 2, "Chilled dairy and bakery deliveries Tue/Thu");
            addSup(ps, "SUP-02", "Padma Imports Ltd.", "Elena Sultana", "supply@padmaimports.example", "+880-1819-000198", "Agrabad Commercial, Chattogram", 7, "Imported olive oil, pasta, and canned goods");
            addSup(ps, "SUP-03", "Sylhet Roast & Tea Co.", "Tanvir Ahmed", "wholesale@sylhetroast.example", "+880-1912-000174", "Zindabazar, Sylhet", 4, "Roasted coffee, tea, and confectionery");
            addSup(ps, "SUP-04", "Bengal Dry Staples", "Farhana Islam", "dispatch@bengaldry.example", "+880-1614-000129", "Narayanganj River Terminal", 5, "Bulk rice, cooking oil, salt, and pantry");
        }
    }

    private static void addSup(PreparedStatement ps, String id, String name, String contact, String email,
                               String phone, String addr, int lead, String notes) throws SQLException {
        ps.setString(1, id);
        ps.setString(2, name);
        ps.setString(3, contact);
        ps.setString(4, email);
        ps.setString(5, phone);
        ps.setString(6, addr);
        ps.setInt(7, lead);
        ps.setString(8, notes);
        ps.executeUpdate();
    }

    private static void seedProducts(Connection c) throws SQLException {
        LocalDate today = LocalDate.now();
        var sql = """
                INSERT INTO products (id, name, category, supplier_id, warehouse_id, bin_location,
                making_date, expiry_date, cost_price, price, quantity, reorder_level, unit)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            addProd(ps, "P001", "whole milk 1l", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-01-02", today.minusDays(40), today.minusDays(5), "72.00", "95.00", 24, 20, "carton");
            addProd(ps, "P002", "greek yogurt 500g", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-01-05", today.minusDays(60), today.minusDays(12), "145.00", "210.00", 18, 15, "tub");
            addProd(ps, "P003", "white bread loaf", "Bakery", "SUP-01", "WH-DHAKA", "B-02-01", today.minusDays(3), today.plusDays(4), "45.00", "65.00", 60, 25, "loaf");
            addProd(ps, "P004", "farm eggs x12", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-02-01", today.minusDays(10), today.plusDays(11), "132.00", "165.00", 40, 20, "tray");
            addProd(ps, "P005", "cheddar cheese 250g", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-02-04", today.minusDays(25), today.plusDays(21), "310.00", "420.00", 15, 15, "block");
            addProd(ps, "P006", "mango juice 2l", "Beverages", "SUP-01", "WH-CTG", "C-03-01", today.minusDays(15), today.plusDays(28), "155.00", "220.00", 8, 15, "bottle");
            addProd(ps, "P007", "olive oil 750ml", "Oils & Pantry", "SUP-02", "WH-DHAKA", "A-04-11", today.minusDays(90), today.plusDays(300), "980.00", "1350.00", 4, 12, "bottle");
            addProd(ps, "P008", "basmati rice 5kg", "Dry Goods", "SUP-04", "WH-DHAKA", "A-01-03", today.minusDays(70), today.plusDays(400), "820.00", "1050.00", 6, 15, "bag");
            addProd(ps, "P009", "canned tomatoes", "Oils & Pantry", "SUP-02", "WH-GZP", "D-01-08", today.minusDays(50), today.plusDays(500), "85.00", "130.00", 240, 40, "tin");
            addProd(ps, "P010", "pasta penne 1kg", "Dry Goods", "SUP-02", "WH-DHAKA", "A-02-07", today.minusDays(45), today.plusDays(450), "195.00", "280.00", 180, 30, "pack");
            addProd(ps, "P011", "sylhet coffee 1kg", "Beverages", "SUP-03", "WH-DHAKA", "A-05-02", today.minusDays(30), today.plusDays(365), "890.00", "1280.00", 52, 15, "bag");
            addProd(ps, "P012", "dark chocolate 100g", "Confectionery", "SUP-03", "WH-GZP", "D-02-04", today.minusDays(20), today.plusDays(240), "180.00", "260.00", 160, 25, "bar");
            addProd(ps, "P013", "frozen peas 1kg", "Frozen Foods", "SUP-04", "WH-CTG", "C-04-01", today.minusDays(35), today.plusDays(330), "165.00", "240.00", 95, 20, "pack");
            addProd(ps, "P014", "soybean oil 2l", "Oils & Pantry", "SUP-04", "WH-GZP", "D-03-02", today.minusDays(55), today.plusDays(280), "295.00", "365.00", 70, 20, "bottle");
            addProd(ps, "P015", "table salt 1kg", "Dry Goods", "SUP-04", "WH-GZP", "D-04-06", today.minusDays(80), today.plusDays(900), "28.00", "42.00", 300, 50, "pack");
        }
    }

    private static void addProd(PreparedStatement ps, String id, String name, String cat, String supId,
                                String whId, String bin, LocalDate make, LocalDate exp, String cost, String price,
                                int qty, int reorder, String unit) throws SQLException {
        ps.setString(1, id);
        ps.setString(2, name);
        ps.setString(3, cat);
        ps.setString(4, supId);
        ps.setString(5, whId);
        ps.setString(6, bin);
        ps.setDate(7, Date.valueOf(make));
        ps.setDate(8, Date.valueOf(exp));
        ps.setBigDecimal(9, new BigDecimal(cost));
        ps.setBigDecimal(10, new BigDecimal(price));
        ps.setInt(11, qty);
        ps.setInt(12, reorder);
        ps.setString(13, unit);
        ps.executeUpdate();
    }

    private static void seedOrders(Connection c) throws SQLException {
        LocalDate today = LocalDate.now();
        var sql = """
                INSERT INTO warehouse_orders (id, order_type, partner_name, supplier_id, warehouse_id,
                status, order_date, expected_date, notes) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            addOrd(ps, "PO-2026-101", "PURCHASE", "Padma Imports Ltd.", "SUP-02", "WH-DHAKA", "PENDING", today.minusDays(2), today.plusDays(3), "Restock olive oil and pasta");
            addOrd(ps, "PO-2026-102", "PURCHASE", "Bengal Dry Staples", "SUP-04", "WH-DHAKA", "PENDING", today.minusDays(1), today.plusDays(5), "Urgent basmati rice replenishment");
            addOrd(ps, "SO-2026-201", "DISPATCH", "Gulshan Superstore", null, "WH-DHAKA", "PENDING", today, today.plusDays(1), "Morning retail delivery across Zone A & D");
            addOrd(ps, "SO-2026-202", "DISPATCH", "Banani Cafe Network", null, "WH-DHAKA", "COMPLETED", today.minusDays(4), today.minusDays(3), "Delivered on schedule");
        }
    }

    private static void addOrd(PreparedStatement ps, String id, String type, String partner, String supId,
                               String whId, String status, LocalDate ordDate, LocalDate expDate, String notes)
            throws SQLException {
        ps.setString(1, id);
        ps.setString(2, type);
        ps.setString(3, partner);
        if (supId == null) {
            ps.setNull(4, java.sql.Types.VARCHAR);
        } else {
            ps.setString(4, supId);
        }
        ps.setString(5, whId);
        ps.setString(6, status);
        ps.setDate(7, Date.valueOf(ordDate));
        ps.setDate(8, Date.valueOf(expDate));
        ps.setString(9, notes);
        ps.executeUpdate();
    }

    private static void seedOrderItems(Connection c) throws SQLException {
        var sql = "INSERT INTO warehouse_order_items (order_id, product_id, quantity, unit_price) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            addItem(ps, "PO-2026-101", "P007", 36, "980.00");
            addItem(ps, "PO-2026-101", "P010", 80, "195.00");
            addItem(ps, "PO-2026-102", "P008", 50, "820.00");
            addItem(ps, "SO-2026-201", "P009", 40, "130.00");
            addItem(ps, "SO-2026-201", "P011", 12, "1280.00");
            addItem(ps, "SO-2026-201", "P010", 18, "280.00");
            addItem(ps, "SO-2026-201", "P003", 15, "65.00");
            addItem(ps, "SO-2026-202", "P011", 15, "1280.00");
            addItem(ps, "SO-2026-202", "P012", 40, "260.00");
        }
    }

    private static void addItem(PreparedStatement ps, String ordId, String prodId, int qty, String price)
            throws SQLException {
        ps.setString(1, ordId);
        ps.setString(2, prodId);
        ps.setInt(3, qty);
        ps.setBigDecimal(4, new BigDecimal(price));
        ps.executeUpdate();
    }

    private static void seedMovements(Connection c) throws SQLException {
        LocalDateTime now = LocalDateTime.now();
        var sql = """
                INSERT INTO stock_movements (product_id, warehouse_id, movement_type, quantity_delta,
                quantity_before, quantity_after, reference_no, reason, created_by, created_at, prev_hash, entry_hash)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        String prev = StockMovementModel.GENESIS_HASH;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            prev = addMove(ps, prev, "P011", "WH-DHAKA", MovementType.RECEIPT, 67, 0, 67, "PO-2026-094", "Initial batch intake", "Nadia Rahman", now.minusDays(7));
            prev = addMove(ps, prev, "P011", "WH-DHAKA", MovementType.DISPATCH, -15, 67, 52, "SO-2026-202", "Fulfilled Banani Cafe Network order", "Nadia Rahman", now.minusDays(3));
            prev = addMove(ps, prev, "P012", "WH-GZP", MovementType.DISPATCH, -40, 200, 160, "SO-2026-202", "Fulfilled Banani Cafe Network order", "Sadia Karim", now.minusDays(3));
            prev = addMove(ps, prev, "P007", "WH-DHAKA", MovementType.DISPATCH, -8, 12, 4, "SO-2026-198", "Dhanmondi restaurant dispatch", "Nadia Rahman", now.minusDays(2));
            prev = addMove(ps, prev, "P008", "WH-DHAKA", MovementType.ADJUSTMENT, -2, 8, 6, "ADJ-0012", "Damaged bag during rack move", "Tariq Hasan", now.minusDays(1));
            addMove(ps, prev, "P003", "WH-DHAKA", MovementType.RECEIPT, 60, 0, 60, "PO-2026-099", "Morning bakery intake", "Nadia Rahman", now.minusHours(12));
        }
    }

    private static String addMove(PreparedStatement ps, String prevHash, String sku, String whId,
                                  MovementType type, int delta, int before, int after, String ref,
                                  String reason, String operator, LocalDateTime when) throws SQLException {
        String hash = StockMovementModel.computeEntryHash(prevHash, sku, type, delta, before, after, ref, reason, operator);
        ps.setString(1, sku);
        ps.setString(2, whId);
        ps.setString(3, type.name());
        ps.setInt(4, delta);
        ps.setInt(5, before);
        ps.setInt(6, after);
        ps.setString(7, ref);
        ps.setString(8, reason);
        ps.setString(9, operator);
        ps.setTimestamp(10, Timestamp.valueOf(when));
        ps.setString(11, prevHash);
        ps.setString(12, hash);
        ps.executeUpdate();
        return hash;
    }
}
