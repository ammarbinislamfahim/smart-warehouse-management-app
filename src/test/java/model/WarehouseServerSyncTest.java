package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class WarehouseServerSyncTest {

    @Test
    public void miniJsonParsesNestedObjectsArraysAndEscapes() {
        String raw = "{\"id\":\"ORD-1\",\"notes\":\"Line 1\\n\\\"quoted\\\"\",\"items\":[{\"sku\":\"P007\",\"qty\":5,\"price\":980.50}],\"active\":true}";
        Map<String, Object> obj = MiniJson.parseObject(raw);
        assertEquals("ORD-1", MiniJson.str(obj, "id"));
        assertEquals("Line 1\n\"quoted\"", MiniJson.str(obj, "notes"));
        assertTrue(MiniJson.bool(obj, "active", false));
        List<Map<String, Object>> items = MiniJson.arrayOfObjects(obj.get("items"));
        assertEquals(1, items.size());
        assertEquals("P007", MiniJson.str(items.get(0), "sku"));
        assertEquals(5, MiniJson.intVal(items.get(0), "qty", 0));
    }

    @Test
    public void httpServerExposesSnapshotAndSupportsFullCrudAndOrders() throws Exception {
        Path tempDir = Files.createTempDirectory("wm-http-sync");
        Database db = Database.forH2Path(tempDir.resolve("sync-db"));
        var pm = new ProductModel(db);
        var om = new OrderModel(db);
        var mm = new StockMovementModel(db);
        var sm = new SupplierModel(db);
        var wm = new WarehouseModel(db);

        var server = new WarehouseHttpServer(db, pm, om, mm, sm, wm, entry -> {}, () -> {});
        int port = server.start(0, false);
        try {
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + port;

            // Snapshot returns full relational state
            var snapResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/snapshot")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, snapResp.statusCode());
            var snap = MiniJson.parseObject(snapResp.body());
            assertEquals(3, MiniJson.arrayOfObjects(snap.get("warehouses")).size());
            assertEquals(4, MiniJson.arrayOfObjects(snap.get("suppliers")).size());
            assertEquals(15, MiniJson.arrayOfObjects(snap.get("products")).size());
            assertEquals(4, MiniJson.arrayOfObjects(snap.get("orders")).size());
            assertFalse(MiniJson.arrayOfObjects(snap.get("movements")).isEmpty());

            // Save product via HTTP POST
            String prodJson = String.format(
                    "{\"id\":\"P900\",\"name\":\"Test Sync Item\",\"category\":\"Dry Goods\",\"supplierId\":\"SUP-01\",\"warehouseId\":\"WH-DHAKA\",\"binLocation\":\"A-09-01\",\"makingDate\":\"%s\",\"expiryDate\":\"%s\",\"costPrice\":\"50.00\",\"price\":\"80.00\",\"quantity\":20,\"reorderLevel\":5,\"unit\":\"pack\"}",
                    LocalDate.now().minusDays(1), LocalDate.now().plusDays(120));
            var saveProd = http.send(HttpRequest.newBuilder(URI.create(base + "/api/products/save"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(prodJson)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, saveProd.statusCode());
            assertEquals(20, pm.find("P900").orElseThrow().quantity());

            // Create and fulfill order via HTTP POST
            String orderJson = String.format(
                    "{\"id\":\"PO-SYNC-1\",\"type\":\"PURCHASE\",\"partnerName\":\"Meghna Dairy\",\"supplierId\":\"SUP-01\",\"warehouseId\":\"WH-DHAKA\",\"orderDate\":\"%s\",\"expectedDate\":\"%s\",\"notes\":\"Android sync\",\"items\":[{\"productId\":\"P900\",\"productName\":\"Test Sync Item\",\"quantity\":10,\"unitPrice\":\"50.00\"}]}",
                    LocalDate.now(), LocalDate.now().plusDays(2));
            var saveOrd = http.send(HttpRequest.newBuilder(URI.create(base + "/api/orders/save"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(orderJson)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, saveOrd.statusCode());

            var fulfillOrd = http.send(HttpRequest.newBuilder(URI.create(base + "/api/orders/fulfill"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"PO-SYNC-1\",\"operator\":\"Android\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, fulfillOrd.statusCode());
            assertEquals(30, pm.find("P900").orElseThrow().quantity());
            assertTrue(mm.verifyLedgerIntegrity().valid());
            assertEquals(new BigDecimal("80.00"), pm.find("P900").orElseThrow().price());

            // Production smoke: duplicate createOnly rejected (400), warehouse transfer + delete, scan, movement rollback, order cancel, autopilot
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/health")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/analytics")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/products")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/suppliers")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/warehouses")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/orders")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/movements")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());

            // Duplicate SKU createOnly -> HTTP 400
            String dupProd = String.format(
                    "{\"id\":\"P900\",\"name\":\"Dup\",\"category\":\"Dry Goods\",\"makingDate\":\"%s\",\"expiryDate\":\"%s\",\"costPrice\":\"10.00\",\"price\":\"20.00\",\"quantity\":1,\"reorderLevel\":1,\"unit\":\"pack\",\"createOnly\":true}",
                    LocalDate.now(), LocalDate.now().plusDays(10));
            assertEquals(400, http.send(HttpRequest.newBuilder(URI.create(base + "/api/products/save"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(dupProd)).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());

            // Warehouse CRUD + transfer
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/warehouses/save"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"WH-TMP\",\"name\":\"Temp Hub\",\"address\":\"Dhaka\",\"managerName\":\"Ops\",\"capacity\":500,\"active\":true,\"createOnly\":true}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/products/transfer"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"productId\":\"P900\",\"warehouseId\":\"WH-TMP\",\"reason\":\"Rebalance\",\"operator\":\"QA\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals("WH-TMP", pm.find("P900").orElseThrow().warehouseId());

            // Movement record + insufficient stock rollback (400)
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/movements/record"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"productId\":\"P900\",\"type\":\"RECEIPT\",\"amount\":5,\"referenceNo\":\"RCV-9\",\"reason\":\"Smoke\",\"createdBy\":\"QA\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(35, pm.find("P900").orElseThrow().quantity());

            assertEquals(400, http.send(HttpRequest.newBuilder(URI.create(base + "/api/movements/record"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"productId\":\"P900\",\"type\":\"DISPATCH\",\"amount\":9999,\"referenceNo\":\"BAD\",\"reason\":\"Oversell\",\"createdBy\":\"QA\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(35, pm.find("P900").orElseThrow().quantity());

            // Scan endpoint
            var scanResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/scan"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"sku\":\"P900\",\"type\":\"DISPATCH\",\"qty\":5}"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals("Scan failed: " + scanResp.body(), 200, scanResp.statusCode());
            assertEquals(30, pm.find("P900").orElseThrow().quantity());

            // Supplier CRUD
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/suppliers/save"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"SUP-TMP\",\"name\":\"Temp Sup\",\"contactName\":\"Ali\",\"email\":\"a@b.c\",\"phone\":\"017\",\"address\":\"Dhaka\",\"leadTimeDays\":3,\"notes\":\"QA\",\"createOnly\":true}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/suppliers/delete"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"SUP-TMP\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());

            // Cancel order & Auto-Pilot
            String cancelOrd = String.format(
                    "{\"id\":\"SO-TMP-1\",\"type\":\"DISPATCH\",\"partnerName\":\"QA Buyer\",\"warehouseId\":\"WH-TMP\",\"orderDate\":\"%s\",\"expectedDate\":\"%s\",\"notes\":\"Cancel smoke\",\"createOnly\":true,\"items\":[{\"productId\":\"P900\",\"productName\":\"Test Sync Item\",\"quantity\":2,\"unitPrice\":\"80.00\"}]}",
                    LocalDate.now(), LocalDate.now().plusDays(1));
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/orders/save"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(cancelOrd)).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/orders/cancel"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"SO-TMP-1\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(Order.OrderStatus.CANCELLED, om.getAll().stream().filter(o -> "SO-TMP-1".equals(o.id())).findFirst().orElseThrow().status());
            assertEquals(400, http.send(HttpRequest.newBuilder(URI.create(base + "/api/orders/fulfill"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"SO-TMP-1\",\"operator\":\"QA\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());

            // Auto-Pilot endpoint
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/autopilot"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"executeAutoPo\":true,\"quarantineExpired\":true}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());

            // Clean up WH-TMP (transfer back first)
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/products/transfer"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"productId\":\"P900\",\"warehouseId\":\"WH-DHAKA\",\"reason\":\"Restore\",\"operator\":\"QA\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/api/warehouses/delete"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"WH-TMP\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertTrue(mm.verifyLedgerIntegrity().valid());
        } finally {
            server.stop();
        }
    }
}
