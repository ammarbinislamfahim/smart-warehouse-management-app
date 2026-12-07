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
        } finally {
            server.stop();
        }
    }
}
