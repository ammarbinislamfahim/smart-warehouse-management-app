package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import org.junit.Test;

import model.StockMovement.MovementType;

public class H2FallbackIntegrationTest {

    @Test
    public void initializesDemoSchemaSupportsCrudOrdersAndVerifiesLedger() throws Exception {
        Path tempDir = Files.createTempDirectory("wm-h2-test");
        Path dbPath = tempDir.resolve("warehouse-db");
        Database db = Database.forH2Path(dbPath);

        assertTrue(db.isConnected());
        assertEquals("Embedded H2 (Offline)", db.modeLabel());

        var warehouseModel = new WarehouseModel(db);
        var supplierModel = new SupplierModel(db);
        var productModel = new ProductModel(db);
        var orderModel = new OrderModel(db);
        var movementModel = new StockMovementModel(db);

        assertEquals(3, warehouseModel.getAll().size());
        assertEquals(4, supplierModel.getAll().size());
        assertEquals(15, productModel.getAll().size());
        assertEquals(4, orderModel.getAll().size());
        assertTrue(movementModel.verifyLedgerIntegrity().valid());

        // Search with LIKE ESCAPE '\\' works in H2 MySQL mode
        assertFalse(productModel.search("olive").isEmpty());
        assertFalse(supplierModel.search("padma").isEmpty());
        assertFalse(warehouseModel.search("dhaka").isEmpty());

        // Upsert (ON DUPLICATE KEY UPDATE) works in H2 MySQL mode
        var custom = new Product(
                "P099", "Test Mango", "Beverages", "SUP-01", "WH-DHAKA", "A-01-01",
                LocalDate.now().minusDays(2), LocalDate.now().plusDays(30),
                new BigDecimal("100.00"), new BigDecimal("150.00"),
                25, 10, "bottle"
        );
        productModel.save(custom);
        productModel.save(new Product(
                "P099", "Test Mango Updated", "Beverages", "SUP-01", "WH-DHAKA", "A-01-02",
                LocalDate.now().minusDays(2), LocalDate.now().plusDays(30),
                new BigDecimal("105.00"), new BigDecimal("160.00"),
                30, 10, "bottle"
        ));
        assertEquals("Test Mango Updated".toLowerCase(), productModel.find("P099").orElseThrow().name());
        assertEquals(30, productModel.find("P099").orElseThrow().quantity());

        // Order fulfillment updates stock and SHA-256 chain atomically
        int p007Before = productModel.find("P007").orElseThrow().quantity();
        orderModel.fulfillOrder("PO-2026-101", "Tester");
        assertEquals(p007Before + 36, productModel.find("P007").orElseThrow().quantity());
        assertTrue(movementModel.verifyLedgerIntegrity().valid());

        // Direct movement updates ledger
        var moved = movementModel.recordMovement("P099", MovementType.DISPATCH, 5, "TEST-01", "Unit test", "Tester");
        assertEquals(25, moved.quantityAfter());
        assertTrue(movementModel.verifyLedgerIntegrity().valid());

        // Insufficient-stock order fulfillment fails atomically without modifying stock or ledger
        int p007QtyBeforeFail = productModel.find("P007").orElseThrow().quantity();
        int movesBeforeFail = movementModel.getAllChronological().size();
        var oversizedOrder = new Order(
                "SO-FAIL-999", Order.OrderType.DISPATCH, "Test Customer", null, "WH-DHAKA",
                Order.OrderStatus.PENDING, LocalDate.now(), LocalDate.now().plusDays(1), "Oversized",
                java.util.List.of(new OrderItem(0L, "SO-FAIL-999", "P007", "olive oil 750ml", p007QtyBeforeFail + 50, new BigDecimal("1350.00")))
        );
        orderModel.save(oversizedOrder);
        boolean threw = false;
        try {
            orderModel.fulfillOrder("SO-FAIL-999", "Tester");
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue("Expected IllegalArgumentException on insufficient stock", threw);
        assertEquals(p007QtyBeforeFail, productModel.find("P007").orElseThrow().quantity());
        assertEquals(movesBeforeFail, movementModel.getAllChronological().size());
        assertEquals(Order.OrderStatus.PENDING, orderModel.find("SO-FAIL-999").orElseThrow().status());
        assertTrue(movementModel.verifyLedgerIntegrity().valid());
    }

    @Test
    public void autoFallbackSwitchesToH2WhenDefaultLocalhostUnavailableUnlessForced() throws Exception {
        Path tempDir = Files.createTempDirectory("wm-fallback-test");
        Path h2Path = tempDir.resolve("fallback-db");

        // Forced MySQL does not fall back
        Database forced = Database.withAutoFallback("jdbc:mysql://localhost:3306/warehouse", "nonexistent_user", "bad", h2Path, true);
        assertFalse(forced.isEmbeddedH2());

        // Custom non-default URL stays strict
        Database customStrict = Database.withAutoFallback("jdbc:mysql://127.0.0.1:1/warehouse", "root", "", h2Path, false);
        assertFalse(customStrict.isConnected());
        assertFalse(customStrict.isEmbeddedH2());

        // Probe accepting configured MySQL credentials stays in MariaDB/MySQL mode
        Database mysqlActive = Database.withAutoFallbackProbe(
                "jdbc:mysql://localhost:3306/warehouse", "root", "", h2Path, false,
                (u, usr, pwd) -> "root".equals(usr));
        assertFalse(mysqlActive.isEmbeddedH2());
        assertEquals("MariaDB/MySQL", mysqlActive.modeLabel());

        // Probe rejecting all MySQL credentials falls back to embedded H2 and seeds 15 SKUs
        Database h2Fallback = Database.withAutoFallbackProbe(
                "jdbc:mysql://localhost:3306/warehouse", "root", "", tempDir.resolve("auto-h2"), false,
                (u, usr, pwd) -> false);
        assertTrue(h2Fallback.isEmbeddedH2());
        assertEquals("Embedded H2 (Offline)", h2Fallback.modeLabel());
        assertTrue(h2Fallback.isConnected());
        assertEquals(15, new ProductModel(h2Fallback).getAll().size());
    }
}
