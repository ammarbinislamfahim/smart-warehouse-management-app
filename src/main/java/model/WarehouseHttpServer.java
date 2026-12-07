package model;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import model.Order.OrderStatus;
import model.Order.OrderType;
import model.StockMovement.MovementType;

/**
 * Embedded pure-Java REST API server (jdk.httpserver) enabling real-time
 * multi-terminal Android & desktop HTTP sync with MariaDB/H2 and live desktop dashboard updates.
 */
public class WarehouseHttpServer {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final SecureRandom RNG = new SecureRandom();
    private static final String TOKEN_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

    public record ApiLogEntry(String time, String method, String path, int status, String detail) {
    }

    @FunctionalInterface
    private interface JsonProducer {
        String produce();
    }

    @FunctionalInterface
    private interface PostHandler {
        String handle(String body);
    }

    private final Database db;
    private final ProductModel productModel;
    private final OrderModel orderModel;
    private final StockMovementModel movementModel;
    private final SupplierModel supplierModel;
    private final WarehouseModel warehouseModel;
    private final Consumer<ApiLogEntry> logger;
    private final Runnable onDataMutated;

    private HttpServer server;
    private int port = -1;
    private boolean lanEnabled = false;
    private volatile String accessToken = generateToken();

    public WarehouseHttpServer(
            Database db,
            ProductModel productModel,
            OrderModel orderModel,
            StockMovementModel movementModel,
            Consumer<ApiLogEntry> logger,
            Runnable onDataMutated
    ) {
        this(db, productModel, orderModel, movementModel,
                new SupplierModel(db), new WarehouseModel(db), logger, onDataMutated);
    }

    public WarehouseHttpServer(
            Database db,
            ProductModel productModel,
            OrderModel orderModel,
            StockMovementModel movementModel,
            SupplierModel supplierModel,
            WarehouseModel warehouseModel,
            Consumer<ApiLogEntry> logger,
            Runnable onDataMutated
    ) {
        this.db = db;
        this.productModel = productModel;
        this.orderModel = orderModel;
        this.movementModel = movementModel;
        this.supplierModel = supplierModel;
        this.warehouseModel = warehouseModel;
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
        server.createContext("/api/snapshot", ex -> handleGet(ex, this::snapshotJson));
        server.createContext("/api/products/save", ex -> handlePost(ex, this::saveProductPost, true));
        server.createContext("/api/products/delete", ex -> handlePost(ex, this::deleteProductPost, true));
        server.createContext("/api/products/transfer", ex -> handlePost(ex, this::transferProductPost, true));
        server.createContext("/api/products", ex -> handleGet(ex, this::productsJson));
        server.createContext("/api/orders/save", ex -> handlePost(ex, this::saveOrderPost, true));
        server.createContext("/api/orders/fulfill", ex -> handlePost(ex, this::fulfillOrderPost, true));
        server.createContext("/api/orders/cancel", ex -> handlePost(ex, this::cancelOrderPost, true));
        server.createContext("/api/orders", ex -> handleGet(ex, this::ordersJson));
        server.createContext("/api/movements/record", ex -> handlePost(ex, this::recordMovementPost, true));
        server.createContext("/api/movements", ex -> handleGet(ex, this::movementsJson));
        server.createContext("/api/suppliers/save", ex -> handlePost(ex, this::saveSupplierPost, true));
        server.createContext("/api/suppliers/delete", ex -> handlePost(ex, this::deleteSupplierPost, true));
        server.createContext("/api/suppliers", ex -> handleGet(ex, this::suppliersJson));
        server.createContext("/api/warehouses/save", ex -> handlePost(ex, this::saveWarehousePost, true));
        server.createContext("/api/warehouses/delete", ex -> handlePost(ex, this::deleteWarehousePost, true));
        server.createContext("/api/warehouses", ex -> handleGet(ex, this::warehousesJson));
        server.createContext("/api/autopilot", ex -> handlePost(ex, this::runAutoPilotPost, true));
        server.createContext("/api/analytics", ex -> handleGet(ex, this::analyticsJson));
        server.createContext("/api/scan", this::handleScan);

        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        log("SYSTEM", "/api/*", 200, "Server listening on http://" + host + ":" + port);
        return port;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            lanEnabled = false;
            log("SYSTEM", "/api/*", 200, "Server stopped");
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

    public String getAccessToken() {
        return accessToken;
    }

    public synchronized String rotateAccessToken() {
        accessToken = generateToken();
        log("SECURITY", "/api/*", 200, "Rotated server pairing access key");
        return accessToken;
    }

    private static String generateToken() {
        var sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(TOKEN_ALPHABET.charAt(RNG.nextInt(TOKEN_ALPHABET.length())));
        }
        return sb.toString();
    }

    private boolean checkAuthorized(HttpExchange ex) throws IOException {
        String hdr = ex.getRequestHeaders().getFirst("X-Warehouse-Token");
        if (hdr == null) {
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            if (auth != null && auth.startsWith("Bearer ")) {
                hdr = auth.substring(7).trim();
            }
        }
        String expected = this.accessToken;
        if (hdr != null && MessageDigest.isEqual(
                hdr.trim().getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8))) {
            return true;
        }
        sendJson(ex, 401, "{\"error\":\"Unauthorized: pair device or enter valid access key\"}", "Unauthorized");
        return false;
    }

    public static List<String> detectLanIpv4Addresses() {
        var ips = new ArrayList<String>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback() || iface.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                        ips.add(addr.getHostAddress());
                    }
                }
            }
        } catch (SocketException ignored) {
        }
        return ips;
    }

    private HttpServer createWithFallback(String host, int preferredPort) throws IOException {
        try {
            return HttpServer.create(new InetSocketAddress(host, preferredPort), 0);
        } catch (IOException busy) {
            return HttpServer.create(new InetSocketAddress(host, 0), 0);
        }
    }

    private void handleGet(HttpExchange ex, JsonProducer producer) throws IOException {
        if (!checkAuthorized(ex)) {
            return;
        }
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

    private void handlePost(HttpExchange ex, PostHandler handler, boolean mutates) throws IOException {
        if (!checkAuthorized(ex)) {
            return;
        }
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Use POST\"}", "Method not allowed");
            return;
        }
        try {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String json = handler.handle(body);
            if (mutates && onDataMutated != null) {
                onDataMutated.run();
            }
            sendJson(ex, 200, json, "OK");
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    private void handleScan(HttpExchange ex) throws IOException {
        if (!checkAuthorized(ex)) {
            return;
        }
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

    // ---------- Mutation Handlers ----------

    private String saveProductPost(String body) {
        var obj = MiniJson.parseObject(body);
        Product p = new Product(
                MiniJson.str(obj, "id"),
                MiniJson.str(obj, "name"),
                MiniJson.str(obj, "category", "General"),
                MiniJson.nullableStr(obj, "supplierId"),
                MiniJson.nullableStr(obj, "warehouseId"),
                MiniJson.str(obj, "binLocation", "A-01-01"),
                LocalDate.parse(MiniJson.str(obj, "makingDate")),
                LocalDate.parse(MiniJson.str(obj, "expiryDate")),
                new BigDecimal(MiniJson.str(obj, "costPrice", "0.00")),
                new BigDecimal(MiniJson.str(obj, "price")),
                MiniJson.intVal(obj, "quantity", 0),
                MiniJson.intVal(obj, "reorderLevel", 10),
                MiniJson.str(obj, "unit", "pcs")
        );
        boolean createOnly = MiniJson.bool(obj, "createOnly", false);
        if (createOnly && productModel.exists(p.id())) {
            throw new IllegalArgumentException("SKU ID '" + p.id() + "' already exists");
        }
        productModel.save(p);
        return "{\"ok\":true,\"id\":" + q(p.id()) + "}";
    }

    private String deleteProductPost(String body) {
        var obj = MiniJson.parseObject(body);
        String id = MiniJson.str(obj, "id").trim();
        if (id.isEmpty()) throw new IllegalArgumentException("Product ID is required");
        boolean removed = productModel.remove(id);
        return "{\"ok\":" + removed + "}";
    }

    private String transferProductPost(String body) {
        var obj = MiniJson.parseObject(body);
        productModel.transferWarehouse(
                MiniJson.str(obj, "productId"),
                MiniJson.str(obj, "warehouseId"),
                MiniJson.str(obj, "reason"),
                MiniJson.str(obj, "operator", "Android-Ops")
        );
        return "{\"ok\":true}";
    }

    private String saveOrderPost(String body) {
        var obj = MiniJson.parseObject(body);
        String id = MiniJson.str(obj, "id").trim();
        if (MiniJson.bool(obj, "createOnly", false) && orderModel.exists(id)) {
            throw new IllegalArgumentException("Order ID '" + id + "' already exists");
        }
        var rawItems = MiniJson.arrayOfObjects(obj.get("items"));
        var items = new ArrayList<OrderItem>(rawItems.size());
        for (var it : rawItems) {
            items.add(new OrderItem(
                    0L,
                    id,
                    MiniJson.str(it, "productId"),
                    MiniJson.str(it, "productName"),
                    MiniJson.intVal(it, "quantity", 0),
                    new BigDecimal(MiniJson.str(it, "unitPrice", "0.00"))
            ));
        }
        Order order = new Order(
                id,
                OrderType.fromString(MiniJson.str(obj, "type")),
                MiniJson.str(obj, "partnerName"),
                MiniJson.nullableStr(obj, "supplierId"),
                MiniJson.nullableStr(obj, "warehouseId"),
                OrderStatus.fromString(MiniJson.str(obj, "status", "PENDING")),
                LocalDate.parse(MiniJson.str(obj, "orderDate", LocalDate.now().toString())),
                LocalDate.parse(MiniJson.str(obj, "expectedDate", LocalDate.now().plusDays(3).toString())),
                MiniJson.str(obj, "notes"),
                items
        );
        orderModel.save(order);
        return "{\"ok\":true,\"id\":" + q(order.id()) + "}";
    }

    private String fulfillOrderPost(String body) {
        var obj = MiniJson.parseObject(body);
        String id = MiniJson.str(obj, "id").trim();
        String op = MiniJson.str(obj, "operator", "Android-Ops");
        orderModel.fulfillOrder(id, op);
        return "{\"ok\":true}";
    }

    private String cancelOrderPost(String body) {
        var obj = MiniJson.parseObject(body);
        orderModel.cancelOrder(MiniJson.str(obj, "id").trim());
        return "{\"ok\":true}";
    }

    private String recordMovementPost(String body) {
        var obj = MiniJson.parseObject(body);
        var saved = movementModel.recordMovement(
                MiniJson.str(obj, "productId"),
                MovementType.fromString(MiniJson.str(obj, "type")),
                MiniJson.intVal(obj, "amount", 0),
                MiniJson.str(obj, "referenceNo"),
                MiniJson.str(obj, "reason"),
                MiniJson.str(obj, "createdBy", "Android-Ops")
        );
        return "{\"ok\":true,\"id\":" + saved.id() + ",\"after\":" + saved.quantityAfter() + "}";
    }

    private String saveSupplierPost(String body) {
        var obj = MiniJson.parseObject(body);
        Supplier s = new Supplier(
                MiniJson.str(obj, "id"),
                MiniJson.str(obj, "name"),
                MiniJson.str(obj, "contactName"),
                MiniJson.str(obj, "email"),
                MiniJson.str(obj, "phone"),
                MiniJson.str(obj, "address"),
                MiniJson.intVal(obj, "leadTimeDays", 5),
                MiniJson.str(obj, "notes")
        );
        if (MiniJson.bool(obj, "createOnly", false) && supplierModel.exists(s.id())) {
            throw new IllegalArgumentException("Supplier ID '" + s.id() + "' already exists");
        }
        supplierModel.save(s);
        return "{\"ok\":true,\"id\":" + q(s.id()) + "}";
    }

    private String deleteSupplierPost(String body) {
        var obj = MiniJson.parseObject(body);
        boolean ok = supplierModel.remove(MiniJson.str(obj, "id").trim());
        return "{\"ok\":" + ok + "}";
    }

    private String saveWarehousePost(String body) {
        var obj = MiniJson.parseObject(body);
        WarehouseLocation w = new WarehouseLocation(
                MiniJson.str(obj, "id"),
                MiniJson.str(obj, "name"),
                MiniJson.str(obj, "address"),
                MiniJson.str(obj, "managerName"),
                MiniJson.intVal(obj, "capacity", 1000),
                MiniJson.bool(obj, "active", true)
        );
        if (MiniJson.bool(obj, "createOnly", false) && warehouseModel.exists(w.id())) {
            throw new IllegalArgumentException("Warehouse ID '" + w.id() + "' already exists");
        }
        warehouseModel.save(w);
        return "{\"ok\":true,\"id\":" + q(w.id()) + "}";
    }

    private String deleteWarehousePost(String body) {
        var obj = MiniJson.parseObject(body);
        boolean ok = warehouseModel.remove(MiniJson.str(obj, "id").trim());
        return "{\"ok\":" + ok + "}";
    }

    private String runAutoPilotPost(String body) {
        var obj = MiniJson.parseObject(body);
        boolean autoPo = MiniJson.bool(obj, "executeAutoPo", true);
        boolean quarantine = MiniJson.bool(obj, "quarantineExpired", true);
        var report = AutoPilotEngine.run(autoPo, quarantine, productModel, orderModel, movementModel, supplierModel);
        var logJson = new StringBuilder("[");
        for (int i = 0; i < report.decisionLog().size(); i++) {
            if (i > 0) logJson.append(',');
            logJson.append(q(report.decisionLog().get(i)));
        }
        logJson.append(']');
        return String.format(
                "{\"expiredQuarantined\":%d,\"expiredUnitsRemoved\":%d,\"purchaseOrdersCreated\":%d,\"skusRestocked\":%d,\"totalPoSpendTk\":%s,\"decisionLog\":%s}",
                report.expiredQuarantined(), report.expiredUnitsRemoved(), report.purchaseOrdersCreated(),
                report.skusRestocked(), q(report.totalPoSpendTk().toPlainString()), logJson);
    }

    // ---------- Read JSON Producers ----------

    private String healthJson() {
        var urls = new StringBuilder("[");
        var lanIps = detectLanIpv4Addresses();
        for (int i = 0; i < lanIps.size(); i++) {
            if (i > 0) urls.append(',');
            urls.append(q("http://" + lanIps.get(i) + ":" + port));
        }
        urls.append(']');
        return String.format(
                "{\"status\":\"ok\",\"database\":%s,\"port\":%d,\"lan\":%s,\"currency\":\"BDT\",\"lanUrls\":%s}",
                db.isConnected(), port, lanEnabled, urls
        );
    }

    private String snapshotJson() {
        return "{\"warehouses\":" + warehousesJson()
                + ",\"suppliers\":" + suppliersJson()
                + ",\"products\":" + productsJson()
                + ",\"orders\":" + ordersJson()
                + ",\"movements\":" + movementsAllJson() + "}";
    }

    private String warehousesJson() {
        var list = warehouseModel.getAll();
        var sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            var w = list.get(i);
            if (i > 0) sb.append(',');
            sb.append(String.format(
                    "{\"id\":%s,\"name\":%s,\"address\":%s,\"managerName\":%s,\"capacity\":%d,\"active\":%s}",
                    q(w.id()), q(w.name()), q(w.address()), q(w.managerName()), w.capacity(), w.active()
            ));
        }
        return sb.append(']').toString();
    }

    private String suppliersJson() {
        var list = supplierModel.getAll();
        var sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            var s = list.get(i);
            if (i > 0) sb.append(',');
            sb.append(String.format(
                    "{\"id\":%s,\"name\":%s,\"contactName\":%s,\"email\":%s,\"phone\":%s,\"address\":%s,\"leadTimeDays\":%d,\"notes\":%s}",
                    q(s.id()), q(s.name()), q(s.contactName()), q(s.email()),
                    q(s.phone()), q(s.address()), s.leadTimeDays(), q(s.notes())
            ));
        }
        return sb.append(']').toString();
    }

    private String productsJson() {
        var list = productModel.getAll();
        var sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            var p = list.get(i);
            if (i > 0) sb.append(',');
            sb.append(String.format(
                    "{\"id\":%s,\"name\":%s,\"category\":%s,\"supplierId\":%s,\"warehouseId\":%s,\"binLocation\":%s,\"makingDate\":%s,\"expiryDate\":%s,\"costPrice\":%s,\"price\":%s,\"quantity\":%d,\"reorderLevel\":%d,\"unit\":%s,\"status\":%s,\"stockHealth\":%s}",
                    q(p.id()), q(p.name()), q(p.category()),
                    p.supplierId() == null ? "null" : q(p.supplierId()),
                    p.warehouseId() == null ? "null" : q(p.warehouseId()),
                    q(p.binLocation()), q(p.makingDate().toString()), q(p.expiryDate().toString()),
                    q(p.costPrice().toPlainString()), q(p.price().toPlainString()),
                    p.quantity(), p.reorderLevel(), q(p.unit()),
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
            var itemsSb = new StringBuilder("[");
            for (int j = 0; j < o.items().size(); j++) {
                var it = o.items().get(j);
                if (j > 0) itemsSb.append(',');
                itemsSb.append(String.format(
                        "{\"id\":%d,\"orderId\":%s,\"productId\":%s,\"productName\":%s,\"quantity\":%d,\"unitPrice\":%s}",
                        it.id(), q(o.id()), q(it.productId()), q(it.productName()),
                        it.quantity(), q(it.unitPrice().toPlainString())
                ));
            }
            itemsSb.append(']');
            sb.append(String.format(
                    "{\"id\":%s,\"type\":%s,\"partner\":%s,\"partnerName\":%s,\"supplierId\":%s,\"warehouseId\":%s,\"status\":%s,\"orderDate\":%s,\"expectedDate\":%s,\"notes\":%s,\"units\":%d,\"totalTk\":%s,\"items\":%s}",
                    q(o.id()), q(o.type().name()), q(o.partnerName()), q(o.partnerName()),
                    o.supplierId() == null ? "null" : q(o.supplierId()),
                    o.warehouseId() == null ? "null" : q(o.warehouseId()),
                    q(o.status().name()), q(o.orderDate().toString()), q(o.expectedDate().toString()),
                    q(o.notes()), o.totalUnits(), o.totalAmount().toPlainString(), itemsSb
            ));
        }
        return sb.append(']').toString();
    }

    private String movementsJson() {
        return serializeMovements(movementModel.getRecent(25));
    }

    private String movementsAllJson() {
        return serializeMovements(movementModel.getAllChronological());
    }

    private String serializeMovements(List<StockMovement> list) {
        var sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            var m = list.get(i);
            if (i > 0) sb.append(',');
            sb.append(String.format(
                    "{\"id\":%d,\"sku\":%s,\"productId\":%s,\"productName\":%s,\"warehouseId\":%s,\"type\":%s,\"delta\":%d,\"quantityDelta\":%d,\"quantityBefore\":%d,\"after\":%d,\"quantityAfter\":%d,\"ref\":%s,\"referenceNo\":%s,\"reason\":%s,\"createdBy\":%s,\"createdAt\":%s,\"prevHash\":%s,\"hash\":%s,\"entryHash\":%s}",
                    m.id(), q(m.productId()), q(m.productId()), q(m.productName()),
                    m.warehouseId() == null ? "null" : q(m.warehouseId()),
                    q(m.type().name()), m.quantityDelta(), m.quantityDelta(),
                    m.quantityBefore(), m.quantityAfter(), m.quantityAfter(),
                    q(m.referenceNo()), q(m.referenceNo()), q(m.reason()), q(m.createdBy()),
                    m.createdAt() == null ? "null" : q(m.createdAt().toString()),
                    q(m.prevHash()), q(m.shortHash()), q(m.entryHash())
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
            var obj = MiniJson.parseObject(trimmed);
            for (var e : obj.entrySet()) {
                map.put(e.getKey(), e.getValue() == null ? "" : String.valueOf(e.getValue()));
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
