package com.example.warehouse.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import com.example.warehouse.model.Order;
import com.example.warehouse.model.OrderItem;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement;
import com.example.warehouse.model.StockMovement.MovementType;
import com.example.warehouse.model.Supplier;
import com.example.warehouse.model.WarehouseLocation;

/**
 * Local SQLite schema manager and deterministic demo dataset seeder for standalone Android operation.
 */
public class WarehouseDbHelper extends SQLiteOpenHelper {
    public static final String DB_NAME = "warehouse_local.db";
    // v2 added the outbox table for offline writes.
    public static final int DB_VERSION = 2;
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public WarehouseDbHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("""
                CREATE TABLE warehouses (
                  id TEXT PRIMARY KEY,
                  name TEXT NOT NULL,
                  address TEXT NOT NULL DEFAULT '',
                  manager_name TEXT NOT NULL DEFAULT '',
                  capacity INTEGER NOT NULL DEFAULT 1000,
                  active INTEGER NOT NULL DEFAULT 1
                )""");

        db.execSQL("""
                CREATE TABLE suppliers (
                  id TEXT PRIMARY KEY,
                  name TEXT NOT NULL,
                  contact_name TEXT NOT NULL DEFAULT '',
                  email TEXT NOT NULL DEFAULT '',
                  phone TEXT NOT NULL DEFAULT '',
                  address TEXT NOT NULL DEFAULT '',
                  lead_time_days INTEGER NOT NULL DEFAULT 7,
                  notes TEXT NOT NULL DEFAULT ''
                )""");

        db.execSQL("""
                CREATE TABLE products (
                  id TEXT PRIMARY KEY,
                  name TEXT NOT NULL,
                  category TEXT NOT NULL DEFAULT 'General',
                  supplier_id TEXT NULL REFERENCES suppliers(id) ON DELETE SET NULL ON UPDATE CASCADE,
                  warehouse_id TEXT NULL REFERENCES warehouses(id) ON DELETE SET NULL ON UPDATE CASCADE,
                  bin_location TEXT NOT NULL DEFAULT 'A-01-01',
                  making_date TEXT NOT NULL,
                  expiry_date TEXT NOT NULL,
                  cost_price TEXT NOT NULL DEFAULT '0.00',
                  price TEXT NOT NULL,
                  quantity INTEGER NOT NULL DEFAULT 0,
                  reorder_level INTEGER NOT NULL DEFAULT 10,
                  unit TEXT NOT NULL DEFAULT 'pcs'
                )""");

        db.execSQL("""
                CREATE TABLE stock_movements (
                  id INTEGER PRIMARY KEY AUTOINCREMENT,
                  product_id TEXT NOT NULL REFERENCES products(id) ON DELETE CASCADE ON UPDATE CASCADE,
                  warehouse_id TEXT NULL REFERENCES warehouses(id) ON DELETE SET NULL ON UPDATE CASCADE,
                  movement_type TEXT NOT NULL,
                  quantity_delta INTEGER NOT NULL,
                  quantity_before INTEGER NOT NULL,
                  quantity_after INTEGER NOT NULL,
                  reference_no TEXT NOT NULL DEFAULT '',
                  reason TEXT NOT NULL DEFAULT '',
                  created_by TEXT NOT NULL DEFAULT 'Operations',
                  created_at TEXT NOT NULL,
                  prev_hash TEXT NOT NULL DEFAULT '',
                  entry_hash TEXT NOT NULL DEFAULT ''
                )""");

        db.execSQL("""
                CREATE TABLE warehouse_orders (
                  id TEXT PRIMARY KEY,
                  order_type TEXT NOT NULL,
                  partner_name TEXT NOT NULL,
                  supplier_id TEXT NULL REFERENCES suppliers(id) ON DELETE SET NULL ON UPDATE CASCADE,
                  warehouse_id TEXT NULL REFERENCES warehouses(id) ON DELETE SET NULL ON UPDATE CASCADE,
                  status TEXT NOT NULL DEFAULT 'PENDING',
                  order_date TEXT NOT NULL,
                  expected_date TEXT NOT NULL,
                  notes TEXT NOT NULL DEFAULT ''
                )""");

        db.execSQL("""
                CREATE TABLE warehouse_order_items (
                  id INTEGER PRIMARY KEY AUTOINCREMENT,
                  order_id TEXT NOT NULL REFERENCES warehouse_orders(id) ON DELETE CASCADE ON UPDATE CASCADE,
                  product_id TEXT NOT NULL REFERENCES products(id) ON DELETE RESTRICT ON UPDATE CASCADE,
                  quantity INTEGER NOT NULL,
                  unit_price TEXT NOT NULL
                )""");

        createOutboxTable(db);
        seedDemoRecords(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Must come first: resetDemoData clears the outbox, so the table has to exist.
        createOutboxTable(db);
        resetDemoData(db);
    }

    /**
     * Changes made on this phone that the server has not accepted yet.
     * No foreign keys on purpose: a queued op may mention a record the local
     * database does not have, and losing the queue is worse than a loose
     * reference.
     */
    private void createOutboxTable(SQLiteDatabase db) {
        db.execSQL("""
                CREATE TABLE IF NOT EXISTS outbox (
                  op_id TEXT PRIMARY KEY,
                  kind TEXT NOT NULL,
                  payload TEXT NOT NULL,
                  created_at INTEGER NOT NULL,
                  attempts INTEGER NOT NULL DEFAULT 0
                )""");
    }

    public void resetDemoData() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            resetDemoData(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void resetDemoData(SQLiteDatabase db) {
        db.delete("warehouse_order_items", null, null);
        db.delete("warehouse_orders", null, null);
        db.delete("stock_movements", null, null);
        db.delete("products", null, null);
        db.delete("suppliers", null, null);
        db.delete("warehouses", null, null);
        // Queued ops describe data that no longer exists, so drop them too.
        db.delete("outbox", null, null);
        seedDemoRecords(db);
    }

    /**
     * Atomically replaces local cached tables with a full snapshot from the laptop server.
     */
    public void replaceAllFromSnapshot(RemoteWarehouseClient.Snapshot snap) {
        if (snap == null) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("warehouse_order_items", null, null);
            db.delete("warehouse_orders", null, null);
            db.delete("stock_movements", null, null);
            db.delete("products", null, null);
            db.delete("suppliers", null, null);
            db.delete("warehouses", null, null);

            for (WarehouseLocation w : snap.warehouses()) {
                insertWh(db, w.id(), w.name(), w.address(), w.managerName(), w.capacity(), w.active());
            }
            for (Supplier s : snap.suppliers()) {
                insertSup(db, s.id(), s.name(), s.contactName(), s.email(), s.phone(), s.address(), s.leadTimeDays(), s.notes());
            }
            for (Product p : snap.products()) {
                ContentValues cv = new ContentValues();
                cv.put("id", p.id());
                cv.put("name", p.name());
                cv.put("category", p.category());
                if (p.supplierId() == null) cv.putNull("supplier_id"); else cv.put("supplier_id", p.supplierId());
                if (p.warehouseId() == null) cv.putNull("warehouse_id"); else cv.put("warehouse_id", p.warehouseId());
                cv.put("bin_location", p.binLocation());
                cv.put("making_date", p.makingDate().toString());
                cv.put("expiry_date", p.expiryDate().toString());
                cv.put("cost_price", p.costPrice().toPlainString());
                cv.put("price", p.price().toPlainString());
                cv.put("quantity", p.quantity());
                cv.put("reorder_level", p.reorderLevel());
                cv.put("unit", p.unit());
                db.insertOrThrow("products", null, cv);
            }
            for (Order o : snap.orders()) {
                insertOrder(db, o.id(), o.type().name(), o.partnerName(), o.supplierId(), o.warehouseId(),
                        o.status().name(), o.orderDate(), o.expectedDate(), o.notes());
                for (OrderItem item : o.items()) {
                    insertOrderItem(db, o.id(), item.productId(), item.quantity(), item.unitPrice().toPlainString());
                }
            }
            for (StockMovement m : snap.movements()) {
                ContentValues cv = new ContentValues();
                if (m.id() > 0) {
                    cv.put("id", m.id());
                }
                cv.put("product_id", m.productId());
                if (m.warehouseId() == null) cv.putNull("warehouse_id"); else cv.put("warehouse_id", m.warehouseId());
                cv.put("movement_type", m.type().name());
                cv.put("quantity_delta", m.quantityDelta());
                cv.put("quantity_before", m.quantityBefore());
                cv.put("quantity_after", m.quantityAfter());
                cv.put("reference_no", m.referenceNo());
                cv.put("reason", m.reason());
                cv.put("created_by", m.createdBy());
                cv.put("created_at", TS_FMT.format(m.createdAt() != null ? m.createdAt() : LocalDateTime.now()));
                cv.put("prev_hash", m.prevHash());
                cv.put("entry_hash", m.entryHash());
                db.insertOrThrow("stock_movements", null, cv);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void seedDemoRecords(SQLiteDatabase db) {
        insertWh(db, "WH-DHAKA", "Tejgaon Distribution Hub", "142 Tejgaon Industrial Area, Dhaka", "Nadia Rahman", 4500, true);
        insertWh(db, "WH-CTG", "Chattogram Cold Annex", "18 Patenga Port Rd, Chattogram", "Tariq Hasan", 1800, true);
        insertWh(db, "WH-GZP", "Gazipur Overflow Depot", "95 Tongi Logistics Park, Gazipur", "Sadia Karim", 2500, true);

        insertSup(db, "SUP-01", "Meghna Dairy & Agro", "Imran Chowdhury", "orders@meghnadairy.example", "+880-1711-000142", "Savar Dairy Zone, Dhaka", 2, "Chilled dairy and bakery deliveries Tue/Thu");
        insertSup(db, "SUP-02", "Padma Imports Ltd.", "Elena Sultana", "supply@padmaimports.example", "+880-1819-000198", "Agrabad Commercial, Chattogram", 7, "Imported olive oil, pasta, and canned goods");
        insertSup(db, "SUP-03", "Sylhet Roast & Tea Co.", "Tanvir Ahmed", "wholesale@sylhetroast.example", "+880-1912-000174", "Zindabazar, Sylhet", 4, "Roasted coffee, tea, and confectionery");
        insertSup(db, "SUP-04", "Bengal Dry Staples", "Farhana Islam", "dispatch@bengaldry.example", "+880-1614-000129", "Narayanganj River Terminal", 5, "Bulk rice, cooking oil, salt, and pantry");

        LocalDate today = LocalDate.now();
        insertProd(db, "P001", "whole milk 1l", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-01-02", today.minusDays(40), today.minusDays(5), "72.00", "95.00", 24, 20, "carton");
        insertProd(db, "P002", "greek yogurt 500g", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-01-05", today.minusDays(60), today.minusDays(12), "145.00", "210.00", 18, 15, "tub");
        insertProd(db, "P003", "white bread loaf", "Bakery", "SUP-01", "WH-DHAKA", "B-02-01", today.minusDays(3), today.plusDays(4), "45.00", "65.00", 60, 25, "loaf");
        insertProd(db, "P004", "farm eggs x12", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-02-01", today.minusDays(10), today.plusDays(11), "132.00", "165.00", 40, 20, "tray");
        insertProd(db, "P005", "cheddar cheese 250g", "Dairy & Chilled", "SUP-01", "WH-CTG", "C-02-04", today.minusDays(25), today.plusDays(21), "310.00", "420.00", 15, 15, "block");
        insertProd(db, "P006", "mango juice 2l", "Beverages", "SUP-01", "WH-CTG", "C-03-01", today.minusDays(15), today.plusDays(28), "155.00", "220.00", 8, 15, "bottle");
        insertProd(db, "P007", "olive oil 750ml", "Oils & Pantry", "SUP-02", "WH-DHAKA", "A-04-11", today.minusDays(90), today.plusDays(300), "980.00", "1350.00", 4, 12, "bottle");
        insertProd(db, "P008", "basmati rice 5kg", "Dry Goods", "SUP-04", "WH-DHAKA", "A-01-03", today.minusDays(70), today.plusDays(400), "820.00", "1050.00", 6, 15, "bag");
        insertProd(db, "P009", "canned tomatoes", "Oils & Pantry", "SUP-02", "WH-GZP", "D-01-08", today.minusDays(50), today.plusDays(500), "85.00", "130.00", 240, 40, "tin");
        insertProd(db, "P010", "pasta penne 1kg", "Dry Goods", "SUP-02", "WH-DHAKA", "A-02-07", today.minusDays(45), today.plusDays(450), "195.00", "280.00", 180, 30, "pack");
        insertProd(db, "P011", "sylhet coffee 1kg", "Beverages", "SUP-03", "WH-DHAKA", "A-05-02", today.minusDays(30), today.plusDays(365), "890.00", "1280.00", 52, 15, "bag");
        insertProd(db, "P012", "dark chocolate 100g", "Confectionery", "SUP-03", "WH-GZP", "D-02-04", today.minusDays(20), today.plusDays(240), "180.00", "260.00", 160, 25, "bar");
        insertProd(db, "P013", "frozen peas 1kg", "Frozen Foods", "SUP-04", "WH-CTG", "C-04-01", today.minusDays(35), today.plusDays(330), "165.00", "240.00", 95, 20, "pack");
        insertProd(db, "P014", "soybean oil 2l", "Oils & Pantry", "SUP-04", "WH-GZP", "D-03-02", today.minusDays(55), today.plusDays(280), "295.00", "365.00", 70, 20, "bottle");
        insertProd(db, "P015", "table salt 1kg", "Dry Goods", "SUP-04", "WH-GZP", "D-04-06", today.minusDays(80), today.plusDays(900), "28.00", "42.00", 300, 50, "pack");

        insertOrder(db, "PO-2026-101", "PURCHASE", "Padma Imports Ltd.", "SUP-02", "WH-DHAKA", "PENDING", today.minusDays(2), today.plusDays(3), "Restock olive oil and pasta");
        insertOrder(db, "PO-2026-102", "PURCHASE", "Bengal Dry Staples", "SUP-04", "WH-DHAKA", "PENDING", today.minusDays(1), today.plusDays(5), "Urgent basmati rice replenishment");
        insertOrder(db, "SO-2026-201", "DISPATCH", "Gulshan Superstore", null, "WH-DHAKA", "PENDING", today, today.plusDays(1), "Morning retail delivery across Zone A & D");
        insertOrder(db, "SO-2026-202", "DISPATCH", "Banani Cafe Network", null, "WH-DHAKA", "COMPLETED", today.minusDays(4), today.minusDays(3), "Delivered on schedule");

        insertOrderItem(db, "PO-2026-101", "P007", 36, "980.00");
        insertOrderItem(db, "PO-2026-101", "P010", 80, "195.00");
        insertOrderItem(db, "PO-2026-102", "P008", 50, "820.00");
        insertOrderItem(db, "SO-2026-201", "P009", 40, "130.00");
        insertOrderItem(db, "SO-2026-201", "P011", 12, "1280.00");
        insertOrderItem(db, "SO-2026-201", "P010", 18, "280.00");
        insertOrderItem(db, "SO-2026-201", "P003", 15, "65.00");
        insertOrderItem(db, "SO-2026-202", "P011", 15, "1280.00");
        insertOrderItem(db, "SO-2026-202", "P012", 40, "260.00");

        LocalDateTime now = LocalDateTime.now();
        String prev = HashChain.GENESIS_HASH;
        prev = insertMove(db, prev, "P011", "WH-DHAKA", MovementType.RECEIPT, 67, 0, 67, "PO-2026-094", "Initial batch intake", "Nadia Rahman", now.minusDays(7));
        prev = insertMove(db, prev, "P011", "WH-DHAKA", MovementType.DISPATCH, -15, 67, 52, "SO-2026-202", "Fulfilled Banani Cafe Network order", "Nadia Rahman", now.minusDays(3));
        prev = insertMove(db, prev, "P012", "WH-GZP", MovementType.DISPATCH, -40, 200, 160, "SO-2026-202", "Fulfilled Banani Cafe Network order", "Sadia Karim", now.minusDays(3));
        prev = insertMove(db, prev, "P007", "WH-DHAKA", MovementType.DISPATCH, -8, 12, 4, "SO-2026-198", "Dhanmondi restaurant dispatch", "Nadia Rahman", now.minusDays(2));
        prev = insertMove(db, prev, "P008", "WH-DHAKA", MovementType.ADJUSTMENT, -2, 8, 6, "ADJ-0012", "Damaged bag during rack move", "Tariq Hasan", now.minusDays(1));
        insertMove(db, prev, "P003", "WH-DHAKA", MovementType.RECEIPT, 60, 0, 60, "PO-2026-099", "Morning bakery intake", "Nadia Rahman", now.minusHours(12));
    }

    private void insertWh(SQLiteDatabase db, String id, String name, String addr, String mgr, int cap, boolean active) {
        ContentValues cv = new ContentValues();
        cv.put("id", id);
        cv.put("name", name);
        cv.put("address", addr);
        cv.put("manager_name", mgr);
        cv.put("capacity", cap);
        cv.put("active", active ? 1 : 0);
        db.insertOrThrow("warehouses", null, cv);
    }

    private void insertSup(SQLiteDatabase db, String id, String name, String contact, String email,
                           String phone, String addr, int lead, String notes) {
        ContentValues cv = new ContentValues();
        cv.put("id", id);
        cv.put("name", name);
        cv.put("contact_name", contact);
        cv.put("email", email);
        cv.put("phone", phone);
        cv.put("address", addr);
        cv.put("lead_time_days", lead);
        cv.put("notes", notes);
        db.insertOrThrow("suppliers", null, cv);
    }

    private void insertProd(SQLiteDatabase db, String id, String name, String cat, String supId,
                            String whId, String bin, LocalDate make, LocalDate exp, String cost, String price,
                            int qty, int reorder, String unit) {
        ContentValues cv = new ContentValues();
        cv.put("id", id);
        cv.put("name", name);
        cv.put("category", cat);
        cv.put("supplier_id", supId);
        cv.put("warehouse_id", whId);
        cv.put("bin_location", bin);
        cv.put("making_date", make.toString());
        cv.put("expiry_date", exp.toString());
        cv.put("cost_price", cost);
        cv.put("price", price);
        cv.put("quantity", qty);
        cv.put("reorder_level", reorder);
        cv.put("unit", unit);
        db.insertOrThrow("products", null, cv);
    }

    private void insertOrder(SQLiteDatabase db, String id, String type, String partner, String supId,
                             String whId, String status, LocalDate ordDate, LocalDate expDate, String notes) {
        ContentValues cv = new ContentValues();
        cv.put("id", id);
        cv.put("order_type", type);
        cv.put("partner_name", partner);
        if (supId == null) cv.putNull("supplier_id"); else cv.put("supplier_id", supId);
        if (whId == null) cv.putNull("warehouse_id"); else cv.put("warehouse_id", whId);
        cv.put("status", status);
        cv.put("order_date", ordDate.toString());
        cv.put("expected_date", expDate.toString());
        cv.put("notes", notes);
        db.insertOrThrow("warehouse_orders", null, cv);
    }

    private void insertOrderItem(SQLiteDatabase db, String orderId, String productId, int qty, String unitPrice) {
        ContentValues cv = new ContentValues();
        cv.put("order_id", orderId);
        cv.put("product_id", productId);
        cv.put("quantity", qty);
        cv.put("unit_price", unitPrice);
        db.insertOrThrow("warehouse_order_items", null, cv);
    }

    private String insertMove(SQLiteDatabase db, String prevHash, String sku, String whId,
                              MovementType type, int delta, int before, int after, String ref,
                              String reason, String operator, LocalDateTime when) {
        String hash = HashChain.computeEntryHash(prevHash, sku, type, delta, before, after, ref, reason, operator);
        ContentValues cv = new ContentValues();
        cv.put("product_id", sku);
        cv.put("warehouse_id", whId);
        cv.put("movement_type", type.name());
        cv.put("quantity_delta", delta);
        cv.put("quantity_before", before);
        cv.put("quantity_after", after);
        cv.put("reference_no", ref);
        cv.put("reason", reason);
        cv.put("created_by", operator);
        cv.put("created_at", TS_FMT.format(when));
        cv.put("prev_hash", prevHash);
        cv.put("entry_hash", hash);
        db.insertOrThrow("stock_movements", null, cv);
        return hash;
    }
}
