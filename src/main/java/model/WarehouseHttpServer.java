package model;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import model.StockMovement.MovementType;

/**
 * Embedded pure-Java REST API server (jdk.httpserver) enabling real-time
 * multi-terminal HTTP sync with MariaDB and live desktop dashboard updates.
 */
public class WarehouseHttpServer {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public record ApiLogEntry(String time, String method, String path, int status, String detail) {
    }

    private final Database db;
    private final ProductModel productModel;
    private final OrderModel orderModel;
    private final StockMovementModel movementModel;
    private final Consumer<ApiLogEntry> logger;
    private final Runnable onDataMutated;

    private HttpServer server;
    private int port = -1;
    private boolean lanEnabled = false;

    public WarehouseHttpServer(
            Database db,
            ProductModel productModel,
            OrderModel orderModel,
            StockMovementModel movementModel,
            Consumer<ApiLogEntry> logger,
            Runnable onDataMutated
    ) {
        this.db = db;
        this.productModel = productModel;
        this.orderModel = orderModel;
        this.movementModel = movementModel;
        this.logger = logger;
        this.onDataMutated = onDataMutated;
    }

    public synchronized int start(int preferredPort) {
        return start(preferredPort, false);
    }

    public synchronized int start(int preferredPort, boolean allowLan) {
        if (server != null) {
            return port;
        }
        String host = allowLan ? "0.0.0.0" : "127.0.0.1";
        try {
            server = createWithFallback(host, preferredPort);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start embedded REST API server", e);
        }
        this.lanEnabled = allowLan;
        port = server.getAddress().getPort();
        server.createContext("/api/health", ex -> handleGet(ex, this::healthJson));
        server.createContext("/api/products", ex -> handleGet(ex, this::productsJson));
        server.createContext("/api/orders", ex -> handleGet(ex, this::ordersJson));
        server.createContext("/api/movements", ex -> handleGet(ex, this::movementsJson));
        server.createContext("/api/analytics", ex -> handleGet(ex, this::analyticsJson));
        server.createContext("/api/scan", this::handleScan);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        log("SYSTEM", "/api/*", 200, "REST API listening on http://" + host + ":" + port);
        return port;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            lanEnabled = false;
            log("SYSTEM", "/api/*", 200, "REST API server stopped");
        }
    }

    public boolean isRunning() {
        return server != null;
    }

    public boolean isLanEnabled() {
        return lanEnabled;
    }

    public int getPort() {
        return port;
    }

    private HttpServer createWithFallback(String host, int preferredPort) throws IOException {
        try {
            return HttpServer.create(new InetSocketAddress(host, preferredPort), 0);
        } catch (IOException busy) {
            return HttpServer.create(new InetSocketAddress(host, 0), 0);
        }
    }

    @FunctionalInterface
    private interface JsonProducer {
        String produce();
    }

    private void handleGet(HttpExchange ex, JsonProducer producer) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Method not allowed\"}", "Method not allowed");
            return;
        }
        try {
            String json = producer.produce();
            sendJson(ex, 200, json, "OK");
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    private void handleScan(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Use POST /api/scan\"}", "Method not allowed");
            return;
        }
        try {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            var params = parsePayload(body);
            String sku = params.getOrDefault("sku", "").trim();
            String typeStr = params.getOrDefault("type", "RECEIPT").trim();
            String qtyStr = params.getOrDefault("qty", "0").trim();
            String ref = params.getOrDefault("ref", "SCAN-REMOTE").trim();
            String operator = params.getOrDefault("operator", "Handheld-Scanner").trim();

            if (sku.isEmpty()) {
                throw new IllegalArgumentException("Missing required 'sku'");
            }
            int qty = Integer.parseInt(qtyStr);
            MovementType type = MovementType.fromString(typeStr);
            var saved = movementModel.recordMovement(sku, type, qty, ref, "Remote HTTP scanner sync", operator);
            if (onDataMutated != null) {
                onDataMutated.run();
            }
            String resp = String.format(
                    "{\"ok\":true,\"movementId\":%d,\"sku\":%s,\"type\":%s,\"delta\":%d,\"before\":%d,\"after\":%d,\"hash\":%s}",
                    saved.id(), q(saved.productId()), q(saved.type().name()),
                    saved.quantityDelta(), saved.quantityBefore(), saved.quantityAfter(), q(saved.entryHash())
            );
            sendJson(ex, 200, resp, saved.productId() + " " + saved.formattedDelta() + " -> " + saved.quantityAfter());
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    private String healthJson() {
        return String.format(
                "{\"status\":\"ok\",\"database\":%s,\"port\":%d,\"currency\":\"BDT\"}",
                db.isConnected(), port
        );
    }

    private String productsJson() {
        var list = productModel.getAll();
        var sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            var p = list.get(i);
            if (i > 0) sb.append(',');
            sb.append(String.format(
                    "{\"id\":%s,\"name\":%s,\"category\":%s,\"warehouseId\":%s,\"binLocation\":%s,\"price\":%s,\"quantity\":%d,\"reorderLevel\":%d,\"status\":%s,\"stockHealth\":%s}",
                    q(p.id()), q(p.name()), q(p.category()),
                    q(p.warehouseId() == null ? "" : p.warehouseId()),
                    q(p.binLocation()), p.price().toPlainString(), p.quantity(), p.reorderLevel(),
                    q(p.status()), q(p.stockHealth())
            ));
        }
        return sb.append(']').toString();
    }

    private String ordersJson() {
        var list = orderModel.getAll();
        var sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            var o = list.get(i);
            if (i > 0) sb.append(',');
            sb.append(String.format(
                    "{\"id\":%s,\"type\":%s,\"partner\":%s,\"status\":%s,\"units\":%d,\"totalTk\":%s}",
                    q(o.id()), q(o.type().name()), q(o.partnerName()), q(o.status().name()),
                    o.totalUnits(), o.totalAmount().toPlainString()
            ));
        }
        return sb.append(']').toString();
    }

    private String movementsJson() {
        var list = movementModel.getRecent(25);
        var sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            var m = list.get(i);
            if (i > 0) sb.append(',');
            sb.append(String.format(
                    "{\"id\":%d,\"sku\":%s,\"type\":%s,\"delta\":%d,\"after\":%d,\"ref\":%s,\"hash\":%s}",
                    m.id(), q(m.productId()), q(m.type().name()), m.quantityDelta(),
                    m.quantityAfter(), q(m.referenceNo()), q(m.shortHash())
            ));
        }
        return sb.append(']').toString();
    }

    private String analyticsJson() {
        var products = productModel.getAll();
        long units = products.stream().mapToLong(Product::quantity).sum();
        BigDecimal value = products.stream().map(Product::stockValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        long expired = products.stream().filter(Product::isExpired).count();
        long low = products.stream().filter(Product::isLowStock).count();
        var integrity = movementModel.verifyLedgerIntegrity();
        return String.format(
                "{\"totalSkus\":%d,\"totalUnits\":%d,\"retailValueTk\":%s,\"expiredSkus\":%d,\"lowStockSkus\":%d,\"ledgerIntact\":%s}",
                products.size(), units, value.toPlainString(), expired, low, integrity.valid()
        );
    }

    static Map<String, String> parsePayload(String raw) {
        var map = new LinkedHashMap<String, String>();
        if (raw == null || raw.isBlank()) {
            return map;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            String inner = trimmed.substring(1, trimmed.length() - 1);
            for (String pair : inner.split(",")) {
                int colon = pair.indexOf(':');
                if (colon > 0) {
                    String k = stripQuotes(pair.substring(0, colon).trim());
                    String v = stripQuotes(pair.substring(colon + 1).trim());
                    map.put(k, v);
                }
            }
            return map;
        }
        for (String pair : trimmed.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static String stripQuotes(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    private void sendJson(HttpExchange ex, int status, String json, String logDetail) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
        log(ex.getRequestMethod(), ex.getRequestURI().getPath(), status, logDetail);
    }

    private void log(String method, String path, int status, String detail) {
        if (logger != null) {
            logger.accept(new ApiLogEntry(TIME_FMT.format(LocalTime.now()), method, path, status, detail));
        }
    }

    private static String q(String s) {
        if (s == null) {
            return "\"\"";
        }
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "") + "\"";
    }
}
