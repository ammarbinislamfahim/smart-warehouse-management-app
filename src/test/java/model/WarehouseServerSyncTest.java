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
    public void qrMatrixEncodesPairingPayloadWithFinderPatterns() {
        boolean[][] grid = QrMatrixGenerator.encode("{\"u\":\"http://192.168.0.109:8085\",\"t\":\"A7K9M2P4X8\"}");
        int n = grid.length;
        assertTrue(n >= 29 && (n - 17) % 4 == 0);
        // Check 3 finder pattern centers are dark
        assertTrue(grid[3][3]);
        assertTrue(grid[3][n - 4]);
        assertTrue(grid[n - 4][3]);
    }

    @Test
    public void httpServerEnforcesTokenAuthAndSupportsFullCrudAndOrders() throws Exception {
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

            // The device pairing key is not a data credential: only a sign-in opens the API
            assertEquals(401, get(http, base + "/api/health", server.getAccessToken()).statusCode());

            // Wrong password is refused, and hands back no token
            assertEquals(401, post(http, base + "/api/login", "",
                    "{\"username\":\"admin\",\"password\":\"not-the-password\"}").statusCode());

            // Signing in returns a session token for every later request
            var loginResp = post(http, base + "/api/login", "",
                    "{\"username\":\"admin\",\"password\":\"warehouse123\",\"deviceId\":\"junit\"}");
            assertEquals("Login failed: " + loginResp.body(), 200, loginResp.statusCode());
            var login = MiniJson.parseObject(loginResp.body());
            String token = MiniJson.str(login, "token");
            assertFalse(token.isEmpty());
            assertEquals("ADMIN", MiniJson.str(login, "role"));

            // Missing or invalid token is rejected with 401 Unauthorized
            assertEquals(401, get(http, base + "/api/snapshot", "").statusCode());
            assertEquals(401, get(http, base + "/api/health", "WRONGKEY").statusCode());
            assertEquals(401, post(http, base + "/api/scan", "WRONGKEY", "{\"sku\":\"P001\",\"type\":\"RECEIPT\",\"qty\":1}").statusCode());

            // Snapshot returns full relational state once signed in
            var snapResp = get(http, base + "/api/snapshot", token);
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
            assertEquals(200, post(http, base + "/api/products/save", token, prodJson).statusCode());
            assertEquals(20, pm.find("P900").orElseThrow().quantity());

            // Create and fulfill order via HTTP POST
            String orderJson = String.format(
                    "{\"id\":\"PO-SYNC-1\",\"type\":\"PURCHASE\",\"partnerName\":\"Meghna Dairy\",\"supplierId\":\"SUP-01\",\"warehouseId\":\"WH-DHAKA\",\"orderDate\":\"%s\",\"expectedDate\":\"%s\",\"notes\":\"Android sync\",\"items\":[{\"productId\":\"P900\",\"productName\":\"Test Sync Item\",\"quantity\":10,\"unitPrice\":\"50.00\"}]}",
                    LocalDate.now(), LocalDate.now().plusDays(2));
            assertEquals(200, post(http, base + "/api/orders/save", token, orderJson).statusCode());
            assertEquals(200, post(http, base + "/api/orders/fulfill", token, "{\"id\":\"PO-SYNC-1\",\"operator\":\"Android\"}").statusCode());
            assertEquals(30, pm.find("P900").orElseThrow().quantity());
            assertTrue(mm.verifyLedgerIntegrity().valid());
            assertEquals(new BigDecimal("80.00"), pm.find("P900").orElseThrow().price());

            for (String ep : new String[]{"/api/health", "/api/analytics", "/api/products", "/api/suppliers", "/api/warehouses", "/api/orders", "/api/movements"}) {
                assertEquals(200, get(http, base + ep, token).statusCode());
            }

            // Duplicate SKU createOnly -> HTTP 400
            String dupProd = String.format(
                    "{\"id\":\"P900\",\"name\":\"Dup\",\"category\":\"Dry Goods\",\"makingDate\":\"%s\",\"expiryDate\":\"%s\",\"costPrice\":\"10.00\",\"price\":\"20.00\",\"quantity\":1,\"reorderLevel\":1,\"unit\":\"pack\",\"createOnly\":true}",
                    LocalDate.now(), LocalDate.now().plusDays(10));
            assertEquals(400, post(http, base + "/api/products/save", token, dupProd).statusCode());

            // Warehouse CRUD + transfer
            assertEquals(200, post(http, base + "/api/warehouses/save", token,
                    "{\"id\":\"WH-TMP\",\"name\":\"Temp Hub\",\"address\":\"Dhaka\",\"managerName\":\"Ops\",\"capacity\":500,\"active\":true,\"createOnly\":true}").statusCode());
            assertEquals(200, post(http, base + "/api/products/transfer", token,
                    "{\"productId\":\"P900\",\"warehouseId\":\"WH-TMP\",\"reason\":\"Rebalance\",\"operator\":\"QA\"}").statusCode());
            assertEquals("WH-TMP", pm.find("P900").orElseThrow().warehouseId());

            // Movement record + insufficient stock rollback (400)
            assertEquals(200, post(http, base + "/api/movements/record", token,
                    "{\"productId\":\"P900\",\"type\":\"RECEIPT\",\"amount\":5,\"referenceNo\":\"RCV-9\",\"reason\":\"Smoke\",\"createdBy\":\"QA\"}").statusCode());
            assertEquals(35, pm.find("P900").orElseThrow().quantity());

            assertEquals(400, post(http, base + "/api/movements/record", token,
                    "{\"productId\":\"P900\",\"type\":\"DISPATCH\",\"amount\":9999,\"referenceNo\":\"BAD\",\"reason\":\"Oversell\",\"createdBy\":\"QA\"}").statusCode());
            assertEquals(35, pm.find("P900").orElseThrow().quantity());

            // Scan endpoint with integer JSON qty
            var scanResp = post(http, base + "/api/scan", token, "{\"sku\":\"P900\",\"type\":\"DISPATCH\",\"qty\":5}");
            assertEquals("Scan failed: " + scanResp.body(), 200, scanResp.statusCode());
            assertEquals(30, pm.find("P900").orElseThrow().quantity());

            // Supplier CRUD
            assertEquals(200, post(http, base + "/api/suppliers/save", token,
                    "{\"id\":\"SUP-TMP\",\"name\":\"Temp Sup\",\"contactName\":\"Ali\",\"email\":\"a@b.c\",\"phone\":\"017\",\"address\":\"Dhaka\",\"leadTimeDays\":3,\"notes\":\"QA\",\"createOnly\":true}").statusCode());
            assertEquals(200, post(http, base + "/api/suppliers/delete", token, "{\"id\":\"SUP-TMP\"}").statusCode());

            // Cancel order & Auto-Pilot
            String cancelOrd = String.format(
                    "{\"id\":\"SO-TMP-1\",\"type\":\"DISPATCH\",\"partnerName\":\"QA Buyer\",\"warehouseId\":\"WH-TMP\",\"orderDate\":\"%s\",\"expectedDate\":\"%s\",\"notes\":\"Cancel smoke\",\"createOnly\":true,\"items\":[{\"productId\":\"P900\",\"productName\":\"Test Sync Item\",\"quantity\":2,\"unitPrice\":\"80.00\"}]}",
                    LocalDate.now(), LocalDate.now().plusDays(1));
            assertEquals(200, post(http, base + "/api/orders/save", token, cancelOrd).statusCode());
            assertEquals(200, post(http, base + "/api/orders/cancel", token, "{\"id\":\"SO-TMP-1\"}").statusCode());
            assertEquals(Order.OrderStatus.CANCELLED, om.getAll().stream().filter(o -> "SO-TMP-1".equals(o.id())).findFirst().orElseThrow().status());
            assertEquals(400, post(http, base + "/api/orders/fulfill", token, "{\"id\":\"SO-TMP-1\",\"operator\":\"QA\"}").statusCode());

            // Auto-Pilot & cleanup
            assertEquals(200, post(http, base + "/api/autopilot", token, "{\"executeAutoPo\":true,\"quarantineExpired\":true}").statusCode());
            assertEquals(200, post(http, base + "/api/products/transfer", token,
                    "{\"productId\":\"P900\",\"warehouseId\":\"WH-DHAKA\",\"reason\":\"Restore\",\"operator\":\"QA\"}").statusCode());
            assertEquals(200, post(http, base + "/api/warehouses/delete", token, "{\"id\":\"WH-TMP\"}").statusCode());
            assertTrue(mm.verifyLedgerIntegrity().valid());

            // The ledger credits the signed-in user, not whatever the request body claimed
            assertTrue(mm.getRecent(40).stream()
                    .anyMatch(m -> "Warehouse Administrator".equals(m.createdBy())));

            // Signing out ends the session straight away
            assertEquals(200, post(http, base + "/api/logout", token, "{}").statusCode());
            assertEquals(401, get(http, base + "/api/health", token).statusCode());
        } finally {
            server.stop();
        }
    }

    private static HttpResponse<String> get(HttpClient http, String url, String token) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(url)).GET();
        if (token != null && !token.isEmpty()) b.header("X-Warehouse-Token", token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient http, String url, String token, String json) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (token != null && !token.isEmpty()) b.header("X-Warehouse-Token", token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
