package com.example.warehouse.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.example.warehouse.model.AutoPilotEngine.AutoPilotReport;
import com.example.warehouse.model.Order;
import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.model.OrderItem;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement;
import com.example.warehouse.model.StockMovement.MovementType;
import com.example.warehouse.model.Supplier;
import com.example.warehouse.model.WarehouseLocation;

/**
 * HTTP/JSON client synchronizing the Android app with the warehouse server.
 *
 * The token it sends is a session token earned by signing in, not a key built
 * into the app, so each person's work is recorded under their own name and an
 * administrator can cut off a lost phone from the website.
 */
public final class RemoteWarehouseClient {
    private static final String PREFS = "wm_server_prefs";
    private static final String KEY_URL = "server_url";
    private static final String KEY_TOKEN = "server_token";
    private static final String KEY_ENABLED = "server_enabled";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_AUTO_CONNECT = "auto_connect";
    private static final String KEY_USERNAME = "session_username";
    private static final String KEY_FULL_NAME = "session_full_name";
    private static final String KEY_ROLE = "session_role";

    public record Snapshot(
            List<WarehouseLocation> warehouses,
            List<Supplier> suppliers,
            List<Product> products,
            List<Order> orders,
            List<StockMovement> movements
    ) {
    }

    /**
     * Outcome of replaying queued ops. "applied" can be removed from the queue.
     * "rejected" ones the server refused outright, so retrying would never help.
     */
    public record PushResult(List<String> applied, List<String> rejected, List<String> rejectReasons) {
    }

    /** The server refused our session: it expired, or an admin disabled the account. */
    public static class SessionExpiredException extends Exception {
        public SessionExpiredException(String message) {
            super(message);
        }
    }

    private final SharedPreferences prefs;

    public RemoteWarehouseClient(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getServerUrl() {
        return prefs.getString(KEY_URL, "");
    }

    public String getServerToken() {
        return prefs.getString(KEY_TOKEN, "");
    }

    public boolean isServerEnabled() {
        String url = getServerUrl().trim();
        return prefs.getBoolean(KEY_ENABLED, false) && !url.isEmpty();
    }

    public void setServerConfig(String url, boolean enabled) {
        setServerConfig(url, getServerToken(), enabled);
    }

    public void setServerConfig(String url, String token, boolean enabled) {
        String cleanUrl = trimBase(url);
        String cleanToken = token == null ? "" : token.trim();
        prefs.edit()
                .putString(KEY_URL, cleanUrl)
                .putString(KEY_TOKEN, cleanToken)
                .putBoolean(KEY_ENABLED, enabled && !cleanUrl.isEmpty())
                .apply();
    }

    /** On by default, so a fresh install finds a server on its own. */
    public boolean isAutoConnectEnabled() {
        return prefs.getBoolean(KEY_AUTO_CONNECT, true);
    }

    /** Turned off when the user chooses to work offline, so we stop reconnecting. */
    public void setAutoConnectEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_CONNECT, enabled).apply();
    }

    // ---------- Signing in ----------

    /**
     * Exchanges a username and password for a session token at the given server.
     * Throws with the server's own wording when the credentials are refused, so
     * the login screen can show it as-is.
     */
    public LocalAuth.Profile login(String baseUrl, String username, String password) throws Exception {
        JSONObject body = new JSONObject()
                .put("username", username == null ? "" : username.trim())
                .put("password", password == null ? "" : password)
                .put("deviceId", getDeviceId());

        String raw;
        try {
            raw = request(trimBase(baseUrl) + "/api/login", "", "POST", body.toString());
        } catch (SessionExpiredException refused) {
            // On /api/login a 401 just means wrong username or password.
            throw new IllegalArgumentException(refused.getMessage());
        }
        JSONObject resp = new JSONObject(raw);
        String token = resp.optString("token", "");
        if (token.isEmpty()) {
            throw new IllegalStateException("The server did not return a session");
        }
        var profile = new LocalAuth.Profile(
                resp.optString("username", ""),
                resp.optString("fullName", ""),
                resp.optString("role", "STAFF"));
        prefs.edit()
                .putString(KEY_URL, trimBase(baseUrl))
                .putString(KEY_TOKEN, token)
                .putString(KEY_USERNAME, profile.username())
                .putString(KEY_FULL_NAME, profile.fullName())
                .putString(KEY_ROLE, profile.role())
                .putBoolean(KEY_ENABLED, true)
                .apply();
        return profile;
    }

    /** Confirms the saved token still works and returns whose it is. */
    public LocalAuth.Profile fetchMe() throws Exception {
        return fetchMe(getServerUrl(), getServerToken());
    }

    public LocalAuth.Profile fetchMe(String baseUrl, String token) throws Exception {
        String raw = request(trimBase(baseUrl) + "/api/me", token, "GET", null);
        JSONObject resp = new JSONObject(raw);
        return new LocalAuth.Profile(
                resp.optString("username", ""),
                resp.optString("fullName", ""),
                resp.optString("role", "STAFF"));
    }

    /** Best-effort: tells the server to forget this session, then clears it locally. */
    public void logout() {
        String url = getServerUrl();
        String token = getServerToken();
        if (!url.isEmpty() && !token.isEmpty()) {
            try {
                request(trimBase(url) + "/api/logout", token, "POST", "{}");
            } catch (Exception ignored) {
                // Offline sign-out still has to work; the session expires on its own.
            }
        }
        clearSession();
    }

    public void clearSession() {
        prefs.edit()
                .remove(KEY_TOKEN)
                .remove(KEY_USERNAME)
                .remove(KEY_FULL_NAME)
                .remove(KEY_ROLE)
                .putBoolean(KEY_ENABLED, false)
                .apply();
    }

    public boolean hasSessionToken() {
        return !getServerToken().isEmpty();
    }

    /** The signed-in account, from the last server sign-in on this phone. */
    public LocalAuth.Profile sessionProfile() {
        String username = prefs.getString(KEY_USERNAME, "");
        if (username.isEmpty()) {
            return null;
        }
        return new LocalAuth.Profile(username,
                prefs.getString(KEY_FULL_NAME, ""),
                prefs.getString(KEY_ROLE, "STAFF"));
    }

    public void changePassword(String currentPassword, String newPassword) throws Exception {
        postJson("/api/password", new JSONObject()
                .put("currentPassword", currentPassword)
                .put("newPassword", newPassword));
    }

    /** Stable id for this phone so the server can tell devices apart in its audit log. */
    public String getDeviceId() {
        String existing = prefs.getString(KEY_DEVICE_ID, "");
        if (!existing.isEmpty()) {
            return existing;
        }
        String fresh = "android-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        prefs.edit().putString(KEY_DEVICE_ID, fresh).apply();
        return fresh;
    }

    /**
     * Replays queued offline ops in one request. Each op keeps its own opId, so
     * the server can recognise and skip anything it already applied.
     */
    public PushResult pushOps(List<Outbox.Entry> entries) throws Exception {
        JSONArray ops = new JSONArray();
        for (Outbox.Entry e : entries) {
            ops.put(new JSONObject()
                    .put("opId", e.opId())
                    .put("kind", e.kind())
                    .put("payload", new JSONObject(e.payloadJson())));
        }
        JSONObject body = new JSONObject()
                .put("deviceId", getDeviceId())
                .put("ops", ops);

        String raw = postJson("/api/sync/push", body);
        JSONObject resp = new JSONObject(raw);

        var applied = new ArrayList<String>();
        JSONArray appliedArr = resp.optJSONArray("applied");
        if (appliedArr != null) {
            for (int i = 0; i < appliedArr.length(); i++) {
                applied.add(appliedArr.getString(i));
            }
        }
        var rejected = new ArrayList<String>();
        var reasons = new ArrayList<String>();
        JSONArray rejectedArr = resp.optJSONArray("rejected");
        if (rejectedArr != null) {
            for (int i = 0; i < rejectedArr.length(); i++) {
                JSONObject r = rejectedArr.getJSONObject(i);
                rejected.add(r.optString("opId", ""));
                reasons.add(r.optString("error", "rejected"));
            }
        }
        return new PushResult(applied, rejected, reasons);
    }

    public String checkHealth(String baseUrl) throws Exception {
        return checkHealth(baseUrl, getServerToken());
    }

    public String checkHealth(String baseUrl, String token) throws Exception {
        String raw = request(trimBase(baseUrl) + "/api/health", token, "GET", null);
        JSONObject obj = new JSONObject(raw);
        if (!"ok".equalsIgnoreCase(obj.optString("status"))) {
            throw new IllegalStateException("Unexpected server health response");
        }
        return raw;
    }

    /**
     * "Is there a server at this address?" with no credentials, which is what we
     * need before anyone has signed in. /healthz carries no warehouse data.
     */
    public static boolean isServerThere(String baseUrl) {
        try {
            String raw = request(trimBase(baseUrl) + "/healthz", "", "GET", null);
            return raw.contains("\"status\"");
        } catch (Exception e) {
            return false;
        }
    }

    public Snapshot fetchSnapshot() throws Exception {
        String raw = request(trimBase(getServerUrl()) + "/api/snapshot", getServerToken(), "GET", null);
        JSONObject root = new JSONObject(raw);

        var warehouses = new ArrayList<WarehouseLocation>();
        JSONArray whArr = root.optJSONArray("warehouses");
        if (whArr != null) {
            for (int i = 0; i < whArr.length(); i++) {
                JSONObject o = whArr.getJSONObject(i);
                warehouses.add(new WarehouseLocation(
                        o.getString("id"),
                        o.getString("name"),
                        o.optString("address", ""),
                        o.optString("managerName", ""),
                        o.getInt("capacity"),
                        o.optBoolean("active", true)
                ));
            }
        }

        var suppliers = new ArrayList<Supplier>();
        JSONArray supArr = root.optJSONArray("suppliers");
        if (supArr != null) {
            for (int i = 0; i < supArr.length(); i++) {
                JSONObject o = supArr.getJSONObject(i);
                suppliers.add(new Supplier(
                        o.getString("id"),
                        o.getString("name"),
                        o.optString("contactName", ""),
                        o.optString("email", ""),
                        o.optString("phone", ""),
                        o.optString("address", ""),
                        o.optInt("leadTimeDays", 7),
                        o.optString("notes", "")
                ));
            }
        }

        var products = new ArrayList<Product>();
        JSONArray prodArr = root.optJSONArray("products");
        if (prodArr != null) {
            for (int i = 0; i < prodArr.length(); i++) {
                JSONObject o = prodArr.getJSONObject(i);
                products.add(new Product(
                        o.getString("id"),
                        o.getString("name"),
                        o.optString("category", "General"),
                        optNullable(o, "supplierId"),
                        optNullable(o, "warehouseId"),
                        o.optString("binLocation", "A-01-01"),
                        LocalDate.parse(o.getString("makingDate")),
                        LocalDate.parse(o.getString("expiryDate")),
                        new BigDecimal(o.optString("costPrice", "0.00")),
                        new BigDecimal(o.getString("price")),
                        o.getInt("quantity"),
                        o.optInt("reorderLevel", 10),
                        o.optString("unit", "pcs")
                ));
            }
        }

        var orders = new ArrayList<Order>();
        JSONArray ordArr = root.optJSONArray("orders");
        if (ordArr != null) {
            for (int i = 0; i < ordArr.length(); i++) {
                JSONObject o = ordArr.getJSONObject(i);
                var items = new ArrayList<OrderItem>();
                JSONArray itemsArr = o.optJSONArray("items");
                if (itemsArr != null) {
                    for (int j = 0; j < itemsArr.length(); j++) {
                        JSONObject it = itemsArr.getJSONObject(j);
                        items.add(new OrderItem(
                                it.optLong("id", 0L),
                                o.getString("id"),
                                it.getString("productId"),
                                it.optString("productName", ""),
                                it.getInt("quantity"),
                                new BigDecimal(it.getString("unitPrice"))
                        ));
                    }
                }
                orders.add(new Order(
                        o.getString("id"),
                        OrderType.fromString(o.getString("type")),
                        o.getString("partnerName"),
                        optNullable(o, "supplierId"),
                        optNullable(o, "warehouseId"),
                        OrderStatus.fromString(o.getString("status")),
                        LocalDate.parse(o.getString("orderDate")),
                        LocalDate.parse(o.getString("expectedDate")),
                        o.optString("notes", ""),
                        items
                ));
            }
        }

        var movements = new ArrayList<StockMovement>();
        JSONArray mvArr = root.optJSONArray("movements");
        if (mvArr != null) {
            for (int i = 0; i < mvArr.length(); i++) {
                JSONObject o = mvArr.getJSONObject(i);
                String createdAt = optNullable(o, "createdAt");
                movements.add(new StockMovement(
                        o.getLong("id"),
                        o.getString("productId"),
                        o.optString("productName", ""),
                        optNullable(o, "warehouseId"),
                        MovementType.fromString(o.getString("type")),
                        o.getInt("quantityDelta"),
                        o.getInt("quantityBefore"),
                        o.getInt("quantityAfter"),
                        o.optString("referenceNo", ""),
                        o.optString("reason", ""),
                        o.optString("createdBy", "Operations"),
                        createdAt == null ? LocalDateTime.now() : LocalDateTime.parse(createdAt),
                        o.optString("prevHash", ""),
                        o.optString("entryHash", "")
                ));
            }
        }

        return new Snapshot(warehouses, suppliers, products, orders, movements);
    }

    // ---------- Op payloads ----------
    // Each builder returns the JSON body the server expects for one operation.
    // The same JSON is used whether the op goes out now or waits in the outbox,
    // so there is only one definition of each op's shape.

    public static final String OP_PRODUCT_SAVE = "product.save";
    public static final String OP_PRODUCT_DELETE = "product.delete";
    public static final String OP_PRODUCT_TRANSFER = "product.transfer";
    public static final String OP_ORDER_SAVE = "order.save";
    public static final String OP_ORDER_FULFILL = "order.fulfill";
    public static final String OP_ORDER_CANCEL = "order.cancel";
    public static final String OP_MOVEMENT_RECORD = "movement.record";
    public static final String OP_SUPPLIER_SAVE = "supplier.save";
    public static final String OP_SUPPLIER_DELETE = "supplier.delete";
    public static final String OP_WAREHOUSE_SAVE = "warehouse.save";
    public static final String OP_WAREHOUSE_DELETE = "warehouse.delete";

    public static JSONObject productPayload(Product p, boolean createOnly) throws Exception {
        return new JSONObject()
                .put("id", p.id())
                .put("name", p.name())
                .put("category", p.category())
                .put("supplierId", p.supplierId() == null ? JSONObject.NULL : p.supplierId())
                .put("warehouseId", p.warehouseId() == null ? JSONObject.NULL : p.warehouseId())
                .put("binLocation", p.binLocation())
                .put("makingDate", p.makingDate().toString())
                .put("expiryDate", p.expiryDate().toString())
                .put("costPrice", p.costPrice().toPlainString())
                .put("price", p.price().toPlainString())
                .put("quantity", p.quantity())
                .put("reorderLevel", p.reorderLevel())
                .put("unit", p.unit())
                .put("createOnly", createOnly);
    }

    public static JSONObject idPayload(String id) throws Exception {
        return new JSONObject().put("id", id);
    }

    public static JSONObject transferPayload(String productId, String warehouseId,
                                             String reason, String operator) throws Exception {
        return new JSONObject()
                .put("productId", productId)
                .put("warehouseId", warehouseId)
                .put("reason", reason == null ? "" : reason)
                .put("operator", operator == null ? "Android-Ops" : operator);
    }

    public static JSONObject orderPayload(Order o, boolean createOnly) throws Exception {
        JSONArray arr = new JSONArray();
        for (var it : o.items()) {
            arr.put(new JSONObject()
                    .put("productId", it.productId())
                    .put("productName", it.productName())
                    .put("quantity", it.quantity())
                    .put("unitPrice", it.unitPrice().toPlainString()));
        }
        return new JSONObject()
                .put("id", o.id())
                .put("type", o.type().name())
                .put("partnerName", o.partnerName())
                .put("supplierId", o.supplierId() == null ? JSONObject.NULL : o.supplierId())
                .put("warehouseId", o.warehouseId() == null ? JSONObject.NULL : o.warehouseId())
                .put("status", o.status().name())
                .put("orderDate", o.orderDate().toString())
                .put("expectedDate", o.expectedDate().toString())
                .put("notes", o.notes())
                .put("createOnly", createOnly)
                .put("items", arr);
    }

    public static JSONObject fulfillPayload(String id, String operator) throws Exception {
        return new JSONObject().put("id", id).put("operator", operator);
    }

    public static JSONObject movementPayload(String productId, MovementType type, int amount,
                                             String ref, String reason, String operator) throws Exception {
        return new JSONObject()
                .put("productId", productId)
                .put("type", type.name())
                .put("amount", amount)
                .put("referenceNo", ref == null ? "" : ref)
                .put("reason", reason == null ? "" : reason)
                .put("createdBy", operator == null ? "Android-Ops" : operator);
    }

    public static JSONObject supplierPayload(Supplier s, boolean createOnly) throws Exception {
        return new JSONObject()
                .put("id", s.id())
                .put("name", s.name())
                .put("contactName", s.contactName())
                .put("email", s.email())
                .put("phone", s.phone())
                .put("address", s.address())
                .put("leadTimeDays", s.leadTimeDays())
                .put("notes", s.notes())
                .put("createOnly", createOnly);
    }

    public static JSONObject warehousePayload(WarehouseLocation w, boolean createOnly) throws Exception {
        return new JSONObject()
                .put("id", w.id())
                .put("name", w.name())
                .put("address", w.address())
                .put("managerName", w.managerName())
                .put("capacity", w.capacity())
                .put("active", w.active())
                .put("createOnly", createOnly);
    }

    public AutoPilotReport runAutoPilot(boolean executeAutoPo, boolean quarantineExpired) throws Exception {
        String raw = postJson("/api/autopilot", new JSONObject()
                .put("executeAutoPo", executeAutoPo)
                .put("quarantineExpired", quarantineExpired));
        JSONObject o = new JSONObject(raw);
        var logs = new ArrayList<String>();
        JSONArray arr = o.optJSONArray("decisionLog");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                logs.add(arr.getString(i));
            }
        }
        return new AutoPilotReport(
                o.optInt("expiredQuarantined", 0),
                o.optInt("expiredUnitsRemoved", 0),
                o.optInt("purchaseOrdersCreated", 0),
                o.optInt("skusRestocked", 0),
                new BigDecimal(o.optString("totalPoSpendTk", "0.00")),
                Collections.unmodifiableList(logs)
        );
    }

    private String postJson(String path, JSONObject body) throws Exception {
        return request(trimBase(getServerUrl()) + path, getServerToken(), "POST", body.toString());
    }

    private static String request(String fullUrl, String token, String method, String jsonBody) throws Exception {
        if (fullUrl == null || fullUrl.trim().isEmpty() || !fullUrl.startsWith("http")) {
            throw new IllegalArgumentException("Invalid or missing server endpoint");
        }
        HttpURLConnection conn = null;
        try {
            URL url = new URL(fullUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(6000);
            if (token != null && !token.trim().isEmpty()) {
                conn.setRequestProperty("X-Warehouse-Token", token.trim());
            }
            if ("POST".equals(method) && jsonBody != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            var sb = new StringBuilder();
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line);
                    }
                }
            }
            String resp = sb.toString();
            if (code >= 400) {
                String msg = resp;
                try {
                    msg = new JSONObject(resp).optString("error", resp);
                } catch (Exception ignored) {
                }
                if (msg.isEmpty()) {
                    msg = "Server error HTTP " + code;
                }
                // 401 is its own case: the session died, so the user must sign in again.
                if (code == 401) {
                    throw new SessionExpiredException(msg);
                }
                throw new IllegalArgumentException(msg);
            }
            return resp;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String trimBase(String url) {
        String u = url == null ? "" : url.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    private static String optNullable(JSONObject o, String key) {
        if (o.isNull(key)) return null;
        String v = o.optString(key, "").trim();
        return v.isEmpty() ? null : v;
    }
}
