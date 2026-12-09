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
 * multi-terminal Android &amp; desktop HTTP sync with MariaDB/H2 and live desktop dashboard updates.
 *
 * Every data endpoint needs a session token from POST /api/login, so the server
 * always knows which user is asking. The operator recorded against a saved
 * movement or order is taken from that session, never from the request body.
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

    /** Every mutation gets the signed-in user, so it can stamp the real operator. */
    @FunctionalInterface
    private interface PostHandler {
        String handle(Map<String, Object> body, UserAccount user);
    }

    private final Database db;
    private final AuthService auth;
    private final ProductModel productModel;
    private final OrderModel orderModel;
    private final StockMovementModel movementModel;
    private final SupplierModel supplierModel;
    private final WarehouseModel warehouseModel;
    private final Consumer<ApiLogEntry> logger;
    private final Runnable onDataMutated;
    private final LoginThrottle loginThrottle = new LoginThrottle();

    private HttpServer server;
    private int port = -1;
    private boolean lanEnabled = false;
    private volatile String accessToken = resolveInitialToken();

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
        this.auth = new AuthService(db);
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

        server.createContext("/api/login", this::handleLogin);
        server.createContext("/api/logout", this::handleLogout);
        server.createContext("/api/me", this::handleMe);
        server.createContext("/api/password", this::handlePasswordChange);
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
        server.createContext("/api/sync/push", this::handleSyncPush);
        server.createContext("/healthz", this::handleHealthz);

        ensureSupportTables();
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        log("SYSTEM", "/api/*", 200, "Server listening on http://" + host + ":" + port);
        return port;
    }

    /** Lets the web UI attach its pages to this same server and port. */
    public synchronized void addHandler(String path, com.sun.net.httpserver.HttpHandler handler) {
        if (server == null) {
            throw new IllegalStateException("Start the server before adding handlers");
        }
        server.createContext(path, handler);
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

    /** The sign-in service backing this server, shared with the website. */
    public AuthService getAuth() {
        return auth;
    }

    /** Guesswork limiter, shared so the API and the website count the same attempts. */
    public LoginThrottle getLoginThrottle() {
        return loginThrottle;
    }

    /**
     * The address to count sign-in failures against. Behind a hosting proxy the
     * socket address is the proxy itself, so every caller would look the same.
     * X-Forwarded-For lists the client first and each proxy it passed through
     * after it, so the first entry is the caller.
     *
     * The host's own entries cannot be used instead: the hosted server sits
     * behind a pool of proxies and the address they add changes from one
     * request to the next, which would give every attempt its own fresh count
     * and never limit anything.
     */
    public static String callerAddress(HttpExchange ex) {
        var remote = ex.getRemoteAddress();
        return callerAddress(
                ex.getRequestHeaders().getFirst("X-Forwarded-For"),
                remote == null ? null : remote.getAddress().getHostAddress());
    }

    /** The header-reading half of the above, kept separate so it can be tested. */
    static String callerAddress(String forwardedHeader, String socketAddress) {
        if (forwardedHeader != null && !forwardedHeader.isBlank()) {
            String client = forwardedHeader.split(",")[0].trim();
            if (!client.isEmpty()) {
                return client;
            }
        }
        return socketAddress == null || socketAddress.isBlank() ? "unknown" : socketAddress;
    }

    /**
     * The device pairing key. It only proves a phone is running our app during
     * Wi-Fi discovery; it does not open any data, because that needs a sign-in.
     */
    public String getAccessToken() {
        return accessToken;
    }

    public synchronized String rotateAccessToken() {
        accessToken = generateToken();
        log("SECURITY", "/api/*", 200, "Rotated device pairing key");
        return accessToken;
    }

    private static String generateToken() {
        var sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(TOKEN_ALPHABET.charAt(RNG.nextInt(TOKEN_ALPHABET.length())));
        }
        return sb.toString();
    }

    /**
     * The hosted server needs the same key after every restart, otherwise every
     * phone would be locked out whenever the free host recycles the container.
     * The desktop has no WAREHOUSE_TOKEN set, so it keeps a fresh random key.
     */
    private static String resolveInitialToken() {
        String fromEnv = System.getenv("WAREHOUSE_TOKEN");
        return (fromEnv != null && !fromEnv.isBlank()) ? fromEnv.trim() : generateToken();
    }

    /**
     * Identifies the caller from its session token. Replies 401 and returns null
     * when nobody is signed in, which tells the app to show its login screen.
     */
    private UserAccount requireUser(HttpExchange ex) throws IOException {
        var user = auth.userForToken(requestToken(ex));
        if (user.isPresent()) {
            return user.get();
        }
        sendJson(ex, 401, "{\"error\":\"Sign in required: no valid session for this device\"}",
                "Unauthorized - no valid session");
        return null;
    }

    /** Admin-only endpoints call this instead. */
    private UserAccount requireAdmin(HttpExchange ex) throws IOException {
        UserAccount user = requireUser(ex);
        if (user == null) {
            return null;
        }
        if (!user.isAdmin()) {
            sendJson(ex, 403, "{\"error\":\"Only an administrator can do that\"}",
                    user.username() + " is not an administrator");
            return null;
        }
        return user;
    }

    private static String requestToken(HttpExchange ex) {
        String header = ex.getRequestHeaders().getFirst("X-Warehouse-Token");
        if (header == null) {
            String authHeader = ex.getRequestHeaders().getFirst("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                header = authHeader.substring(7);
            }
        }
        return header == null ? "" : header.trim();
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
        UserAccount user = requireUser(ex);
        if (user == null) {
            return;
        }
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Method not allowed\"}", "Method not allowed");
            return;
        }
        try {
            String json = producer.produce();
            sendJson(ex, 200, json, user.username() + ": OK");
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    private void handlePost(HttpExchange ex, PostHandler handler, boolean mutates) throws IOException {
        UserAccount user = requireUser(ex);
        if (user == null) {
            return;
        }
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Use POST\"}", "Method not allowed");
            return;
        }
        try {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String json = handler.handle(MiniJson.parseObject(body), user);
            if (mutates && onDataMutated != null) {
                onDataMutated.run();
            }
            sendJson(ex, 200, json, user.username() + ": OK");
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    // ---------- Sign in ----------

    /**
     * The only endpoint that takes a password. On success the device gets a
     * session token to send with every later request, so the password itself is
     * never stored on the device or repeated over the network.
     */
    private void handleLogin(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Use POST /api/login\"}", "Method not allowed");
            return;
        }
        String username = "";
        String throttleKey = "";
        try {
            var body = MiniJson.parseObject(readBody(ex));
            username = MiniJson.str(body, "username").trim();
            throttleKey = LoginThrottle.key(callerAddress(ex), username);

            var wait = loginThrottle.retryAfter(throttleKey);
            if (!wait.isZero()) {
                long seconds = Math.max(1, wait.toSeconds());
                ex.getResponseHeaders().set("Retry-After", String.valueOf(seconds));
                sendJson(ex, 429,
                        "{\"error\":" + q("Too many failed sign-ins. Try again in "
                                + wait.toMinutes() + " min.") + "}",
                        "Throttled sign-in for '" + username + "'");
                return;
            }

            var session = auth.login(
                    username,
                    MiniJson.str(body, "password"),
                    MiniJson.str(body, "deviceId", "unknown-device"));
            loginThrottle.recordSuccess(throttleKey);
            String json = "{\"ok\":true,\"token\":" + q(session.token())
                    + ",\"username\":" + q(session.user().username())
                    + ",\"fullName\":" + q(session.user().displayName())
                    + ",\"role\":" + q(session.user().role().name())
                    + ",\"expiresAt\":" + q(session.expiresAt().toString()) + "}";
            sendJson(ex, 200, json, "Signed in: " + session.user().username()
                    + " (" + session.user().role() + ")");
        } catch (IllegalArgumentException e) {
            if (!throttleKey.isEmpty()) {
                loginThrottle.recordFailure(throttleKey);
            }
            // 401 rather than 400: the request was fine, the credentials were not.
            sendJson(ex, 401, "{\"error\":" + q(e.getMessage()) + "}",
                    "Failed sign-in attempt for '" + username + "': " + e.getMessage());
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    private void handleLogout(HttpExchange ex) throws IOException {
        String token = requestToken(ex);
        var user = auth.userForToken(token);
        auth.logout(token);
        sendJson(ex, 200, "{\"ok\":true}",
                user.map(u -> "Signed out: " + u.username()).orElse("Signed out unknown session"));
    }

    /** Lets a device confirm its saved token is still good and whose it is. */
    private void handleMe(HttpExchange ex) throws IOException {
        UserAccount user = requireUser(ex);
        if (user == null) {
            return;
        }
        String json = "{\"username\":" + q(user.username())
                + ",\"fullName\":" + q(user.displayName())
                + ",\"role\":" + q(user.role().name())
                + ",\"active\":" + user.active() + "}";
        sendJson(ex, 200, json, "Session check: " + user.username());
    }

    private void handlePasswordChange(HttpExchange ex) throws IOException {
        UserAccount user = requireUser(ex);
        if (user == null) {
            return;
        }
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Use POST /api/password\"}", "Method not allowed");
            return;
        }
        try {
            var body = MiniJson.parseObject(readBody(ex));
            auth.changeOwnPassword(user.username(),
                    MiniJson.str(body, "currentPassword"),
                    MiniJson.str(body, "newPassword"));
            sendJson(ex, 200, "{\"ok\":true}", user.username() + " changed their password");
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    private static String readBody(HttpExchange ex) throws IOException {
        return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    /**
     * Open endpoint for uptime pings and "can I reach a server?" probes.
     * Returns no warehouse data, so it needs no pairing key. It does touch the
     * database, which also keeps the hosted Postgres awake between requests.
     */
    private void handleHealthz(HttpExchange ex) throws IOException {
        boolean dbUp = db.isConnected();
        String json = "{\"status\":" + q(dbUp ? "ok" : "degraded")
                + ",\"database\":" + dbUp
                + ",\"server\":" + q(serverName()) + "}";
        // Deliberately not logged: a keepalive ping every 10 minutes would bury the API log.
        respond(ex, dbUp ? 200 : 503, json);
    }

    /**
     * Applies a batch of operations a device queued while it was offline.
     * Each op carries a client-generated opId; an opId already in sync_applied_ops
     * is skipped and still reported as applied, so a retried push is harmless.
     */
    private void handleSyncPush(HttpExchange ex) throws IOException {
        UserAccount user = requireUser(ex);
        if (user == null) {
            return;
        }
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Use POST /api/sync/push\"}", "Method not allowed");
            return;
        }
        try {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            var root = MiniJson.parseObject(body);
            String deviceId = MiniJson.str(root, "deviceId", "unknown-device");
            var ops = MiniJson.arrayOfObjects(root.get("ops"));
            var handlers = mutationHandlers();

            var applied = new ArrayList<String>();
            var rejected = new ArrayList<String>();
            int changed = 0;

            for (var op : ops) {
                String opId = MiniJson.str(op, "opId").trim();
                String kind = MiniJson.str(op, "kind").trim();
                if (opId.isEmpty()) {
                    rejected.add("{\"opId\":\"\",\"error\":" + q("Missing opId") + "}");
                    continue;
                }
                if (alreadyApplied(opId)) {
                    applied.add(opId);
                    continue;
                }
                PostHandler handler = handlers.get(kind);
                if (handler == null) {
                    rejected.add("{\"opId\":" + q(opId) + ",\"error\":" + q("Unknown op kind: " + kind) + "}");
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> payload = op.get("payload") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();
                try {
                    handler.handle(payload, user);
                    markApplied(opId, deviceId, kind);
                    applied.add(opId);
                    changed++;
                } catch (RuntimeException opError) {
                    // One bad op must not block the rest of the queue.
                    String msg = opError.getMessage() == null ? opError.toString() : opError.getMessage();
                    rejected.add("{\"opId\":" + q(opId) + ",\"error\":" + q(msg) + "}");
                    markApplied(opId, deviceId, kind);
                }
            }

            if (changed > 0 && onDataMutated != null) {
                onDataMutated.run();
            }
            var appliedJson = new StringBuilder("[");
            for (int i = 0; i < applied.size(); i++) {
                if (i > 0) appliedJson.append(',');
                appliedJson.append(q(applied.get(i)));
            }
            appliedJson.append(']');
            var rejectedJson = new StringBuilder("[");
            for (int i = 0; i < rejected.size(); i++) {
                if (i > 0) rejectedJson.append(',');
                rejectedJson.append(rejected.get(i));
            }
            rejectedJson.append(']');
            String resp = "{\"ok\":true,\"applied\":" + appliedJson
                    + ",\"rejected\":" + rejectedJson + ",\"appliedCount\":" + applied.size() + "}";
            sendJson(ex, 200, resp, user.username() + "@" + deviceId + " pushed " + ops.size()
                    + " queued op(s): " + applied.size() + " applied, " + rejected.size() + " rejected");
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        } catch (RuntimeException e) {
            sendJson(ex, 500, "{\"error\":" + q(e.getMessage()) + "}", e.getMessage());
        }
    }

    /** Op kind -> the same handler the matching REST endpoint uses. */
    private Map<String, PostHandler> mutationHandlers() {
        var m = new LinkedHashMap<String, PostHandler>();
        m.put("product.save", this::saveProductPost);
        m.put("product.delete", this::deleteProductPost);
        m.put("product.transfer", this::transferProductPost);
        m.put("order.save", this::saveOrderPost);
        m.put("order.fulfill", this::fulfillOrderPost);
        m.put("order.cancel", this::cancelOrderPost);
        m.put("movement.record", this::recordMovementPost);
        m.put("supplier.save", this::saveSupplierPost);
        m.put("supplier.delete", this::deleteSupplierPost);
        m.put("warehouse.save", this::saveWarehousePost);
        m.put("warehouse.delete", this::deleteWarehousePost);
        return m;
    }

    /**
     * Creates the sync and user tables if they are missing and makes sure there
     * is an administrator to sign in as. Needed because a plain MariaDB install
     * only has whatever schema.sql created.
     */
    private void ensureSupportTables() {
        try (var c = db.connect()) {
            SchemaSeeder.ensureSyncTables(c);
            SchemaSeeder.ensureAuthTables(c);
        } catch (Exception e) {
            log("SYSTEM", "/api/login", 500, "Could not prepare the user tables: " + e.getMessage());
            return;
        }
        try {
            auth.purgeExpiredSessions();
            UserAccount admin = auth.ensureDefaultAdmin();
            if (admin != null) {
                log("SECURITY", "/api/login", 200, "Created first administrator '" + admin.username() + "'");
            }
            if (auth.isUsingDefaultAdminPassword()) {
                log("SECURITY", "/api/login", 200,
                        "Warning: admin is still on the default password - set ADMIN_PASSWORD or change it on the website");
            }
        } catch (RuntimeException e) {
            log("SYSTEM", "/api/login", 500, "Could not prepare the administrator account: " + e.getMessage());
        }
    }

    private boolean alreadyApplied(String opId) {
        try (var c = db.connect();
             var ps = c.prepareStatement("SELECT 1 FROM sync_applied_ops WHERE op_id = ?")) {
            ps.setString(1, opId);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private void markApplied(String opId, String deviceId, String kind) {
        try (var c = db.connect();
             var ps = c.prepareStatement(
                     "INSERT INTO sync_applied_ops (op_id, device_id, op_kind) VALUES (?, ?, ?)")) {
            ps.setString(1, opId);
            ps.setString(2, deviceId);
            ps.setString(3, kind);
            ps.executeUpdate();
        } catch (Exception ignored) {
            // A duplicate here just means another thread recorded it first.
        }
    }

    private static String serverName() {
        String name = System.getenv("WAREHOUSE_SERVER_NAME");
        if (name != null && !name.isBlank()) {
            return name.trim();
        }
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "warehouse-server";
        }
    }

    private void handleScan(HttpExchange ex) throws IOException {
        UserAccount user = requireUser(ex);
        if (user == null) {
            return;
        }
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"Use POST /api/scan\"}", "Method not allowed");
            return;
        }
        try {
            String body = readBody(ex);
            var params = parsePayload(body);
            String sku = params.getOrDefault("sku", "").trim();
            String typeStr = params.getOrDefault("type", "RECEIPT").trim();
            String qtyStr = params.getOrDefault("qty", "0").trim();
            String ref = params.getOrDefault("ref", "SCAN-REMOTE").trim();
            String operator = user.displayName();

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

    private String saveProductPost(Map<String, Object> obj, UserAccount user) {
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

    private String deleteProductPost(Map<String, Object> obj, UserAccount user) {
        String id = MiniJson.str(obj, "id").trim();
        if (id.isEmpty()) throw new IllegalArgumentException("Product ID is required");
        boolean removed = productModel.remove(id);
        return "{\"ok\":" + removed + "}";
    }

    private String transferProductPost(Map<String, Object> obj, UserAccount user) {
        productModel.transferWarehouse(
                MiniJson.str(obj, "productId"),
                MiniJson.str(obj, "warehouseId"),
                MiniJson.str(obj, "reason"),
                user.displayName()
        );
        return "{\"ok\":true}";
    }

    private String saveOrderPost(Map<String, Object> obj, UserAccount user) {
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

    private String fulfillOrderPost(Map<String, Object> obj, UserAccount user) {
        String id = MiniJson.str(obj, "id").trim();
        orderModel.fulfillOrder(id, user.displayName());
        return "{\"ok\":true}";
    }

    private String cancelOrderPost(Map<String, Object> obj, UserAccount user) {
        orderModel.cancelOrder(MiniJson.str(obj, "id").trim());
        return "{\"ok\":true}";
    }

    private String recordMovementPost(Map<String, Object> obj, UserAccount user) {
        var saved = movementModel.recordMovement(
                MiniJson.str(obj, "productId"),
                MovementType.fromString(MiniJson.str(obj, "type")),
                MiniJson.intVal(obj, "amount", 0),
                MiniJson.str(obj, "referenceNo"),
                MiniJson.str(obj, "reason"),
                user.displayName()
        );
        return "{\"ok\":true,\"id\":" + saved.id() + ",\"after\":" + saved.quantityAfter() + "}";
    }

    private String saveSupplierPost(Map<String, Object> obj, UserAccount user) {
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

    private String deleteSupplierPost(Map<String, Object> obj, UserAccount user) {
        boolean ok = supplierModel.remove(MiniJson.str(obj, "id").trim());
        return "{\"ok\":" + ok + "}";
    }

    private String saveWarehousePost(Map<String, Object> obj, UserAccount user) {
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

    private String deleteWarehousePost(Map<String, Object> obj, UserAccount user) {
        boolean ok = warehouseModel.remove(MiniJson.str(obj, "id").trim());
        return "{\"ok\":" + ok + "}";
    }

    private String runAutoPilotPost(Map<String, Object> obj, UserAccount user) {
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
        respond(ex, status, json);
        log(ex.getRequestMethod(), ex.getRequestURI().getPath(), status, logDetail);
    }

    private void respond(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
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
