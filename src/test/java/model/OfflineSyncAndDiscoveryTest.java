package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Test;

/**
 * Covers the two things the offline/auto-connect feature depends on:
 * replaying a queued batch must not double-apply, and a phone must be able to
 * find the workstation without a QR code.
 */
public class OfflineSyncAndDiscoveryTest {

    @Test
    public void healthzIsOpenButDataStillNeedsTheToken() throws Exception {
        Path dir = Files.createTempDirectory("wm-healthz");
        Database db = Database.forH2Path(dir.resolve("db"));
        var server = newServer(db);
        int port = server.start(0, false);
        try {
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + port;

            // The uptime ping must work with no credentials at all.
            var health = get(http, base + "/healthz", "");
            assertEquals(200, health.statusCode());
            assertEquals("ok", MiniJson.str(MiniJson.parseObject(health.body()), "status"));

            // Warehouse data must still be protected.
            assertEquals(401, get(http, base + "/api/snapshot", "").statusCode());
        } finally {
            server.stop();
        }
    }

    @Test
    public void replayingAQueuedBatchDoesNotApplyItTwice() throws Exception {
        Path dir = Files.createTempDirectory("wm-sync-push");
        Database db = Database.forH2Path(dir.resolve("db"));
        var pm = new ProductModel(db);
        var mm = new StockMovementModel(db);
        var server = newServer(db, pm, mm);
        int port = server.start(0, false);
        try {
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + port;
            String token = signIn(http, base);
            String url = base + "/api/sync/push";

            int before = pm.find("P001").orElseThrow().quantity();

            String batch = """
                    {"deviceId":"phone-test","ops":[
                      {"opId":"op-1","kind":"movement.record","payload":{"productId":"P001","type":"RECEIPT","amount":9,"referenceNo":"OFF-1","reason":"queued offline","createdBy":"Phone"}},
                      {"opId":"op-2","kind":"supplier.save","payload":{"id":"SUP-OFF","name":"Queued Supplier","contactName":"Ayesha","email":"a@b.c","phone":"017","address":"Dhaka","leadTimeDays":4,"notes":"queued"}},
                      {"opId":"op-3","kind":"not.a.real.kind","payload":{}}
                    ]}""";

            var first = post(http, url, token, batch);
            assertEquals(200, first.statusCode());
            var firstBody = MiniJson.parseObject(first.body());
            // The two good ops applied; the unknown one was reported, not fatal.
            assertEquals(2, MiniJson.intVal(firstBody, "appliedCount", -1));
            assertEquals(1, MiniJson.arrayOfObjects(firstBody.get("rejected")).size());
            assertEquals(before + 9, pm.find("P001").orElseThrow().quantity());
            assertTrue(new SupplierModel(db).exists("SUP-OFF"));

            // Same batch again: this is what a phone does when it loses signal
            // after the server committed but before the reply arrived.
            var second = post(http, url, token, batch);
            assertEquals(200, second.statusCode());
            assertEquals(2, MiniJson.intVal(MiniJson.parseObject(second.body()), "appliedCount", -1));

            // Stock must be unchanged by the replay.
            assertEquals(before + 9, pm.find("P001").orElseThrow().quantity());
            assertTrue(mm.verifyLedgerIntegrity().valid());
        } finally {
            server.stop();
        }
    }

    @Test
    public void discoveryAnswersTheRightPairingKeyAndIgnoresTheWrongOne() throws Exception {
        Path dir = Files.createTempDirectory("wm-discovery");
        Database db = Database.forH2Path(dir.resolve("db"));
        var server = newServer(db);
        // LAN mode is required: the responder refuses to advertise a local-only server.
        server.start(0, true);
        var responder = new DiscoveryResponder(server, msg -> { });
        responder.start();
        try {
            assertTrue("responder should hold UDP " + SyncConfig.DISCOVERY_PORT, responder.isRunning());

            String reply = probe(SyncConfig.DISCOVERY_REQUEST_PREFIX + SyncConfig.DEFAULT_PAIRING_KEY);
            assertNotNull("correct pairing key should get a reply", reply);
            var obj = MiniJson.parseObject(reply);
            assertTrue(MiniJson.str(obj, "u").startsWith("http://"));
            // Discovery hands out an address only - no credential travels over UDP.
            assertTrue(MiniJson.str(obj, "t").isEmpty());

            // A device that does not know the shared key learns nothing.
            assertNull("wrong pairing key must be ignored", probe(
                    SyncConfig.DISCOVERY_REQUEST_PREFIX + "not-the-key"));
            // Random traffic on the port is ignored too.
            assertNull("unrelated traffic must be ignored", probe("hello?"));
        } finally {
            responder.stop();
            server.stop();
        }
    }

    /** Signs in as the seeded administrator and returns the session token. */
    private static String signIn(HttpClient http, String base) throws Exception {
        var resp = post(http, base + "/api/login", "",
                "{\"username\":\"admin\",\"password\":\"warehouse123\",\"deviceId\":\"junit\"}");
        assertEquals("Login failed: " + resp.body(), 200, resp.statusCode());
        return MiniJson.str(MiniJson.parseObject(resp.body()), "token");
    }

    /** Sends one UDP probe to the responder and returns its reply, or null on timeout. */
    private static String probe(String message) throws Exception {
        try (DatagramSocket client = new DatagramSocket()) {
            client.setSoTimeout(1000);
            byte[] out = message.getBytes(StandardCharsets.UTF_8);
            client.send(new DatagramPacket(out, out.length,
                    InetAddress.getByName("127.0.0.1"), SyncConfig.DISCOVERY_PORT));

            byte[] buffer = new byte[512];
            var in = new DatagramPacket(buffer, buffer.length);
            try {
                client.receive(in);
            } catch (SocketTimeoutException timeout) {
                return null;
            }
            return new String(in.getData(), in.getOffset(), in.getLength(), StandardCharsets.UTF_8).trim();
        }
    }

    private static WarehouseHttpServer newServer(Database db) {
        return newServer(db, new ProductModel(db), new StockMovementModel(db));
    }

    private static WarehouseHttpServer newServer(Database db, ProductModel pm, StockMovementModel mm) {
        return new WarehouseHttpServer(db, pm, new OrderModel(db), mm,
                new SupplierModel(db), new WarehouseModel(db), entry -> { }, () -> { });
    }

    private static HttpResponse<String> get(HttpClient http, String url, String token) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(url)).GET();
        if (token != null && !token.isEmpty()) {
            b.header("X-Warehouse-Token", token);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient http, String url, String token, String json) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (token != null && !token.isEmpty()) {
            b.header("X-Warehouse-Token", token);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
