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
 * HTTP/JSON client synchronizing the Android app with the laptop WarehouseHttpServer.
 */
public final class RemoteWarehouseClient {
    private static final String PREFS = "wm_server_prefs";
    private static final String KEY_URL = "server_url";
    private static final String KEY_TOKEN = "server_token";
    private static final String KEY_ENABLED = "server_enabled";

    public record Snapshot(
            List<WarehouseLocation> warehouses,
            List<Supplier> suppliers,
            List<Product> products,
            List<Order> orders,
            List<StockMovement> movements
    ) {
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

    public void saveProduct(Product p, boolean createOnly) throws Exception {
        JSONObject obj = new JSONObject()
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
        postJson("/api/products/save", obj);
    }

    public void deleteProduct(String id) throws Exception {
        postJson("/api/products/delete", new JSONObject().put("id", id));
    }

    public void transferWarehouse(String productId, String warehouseId, String reason, String operator) throws Exception {
        postJson("/api/products/transfer", new JSONObject()
                .put("productId", productId)
                .put("warehouseId", warehouseId)
                .put("reason", reason == null ? "" : reason)
                .put("operator", operator == null ? "Android-Ops" : operator));
    }

    public void saveOrder(Order o, boolean createOnly) throws Exception {
        JSONArray arr = new JSONArray();
        for (var it : o.items()) {
            arr.put(new JSONObject()
                    .put("productId", it.productId())
                    .put("productName", it.productName())
                    .put("quantity", it.quantity())
                    .put("unitPrice", it.unitPrice().toPlainString()));
        }
        JSONObject obj = new JSONObject()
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
        postJson("/api/orders/save", obj);
    }

    public void fulfillOrder(String id, String operator) throws Exception {
        postJson("/api/orders/fulfill", new JSONObject().put("id", id).put("operator", operator));
    }

    public void cancelOrder(String id) throws Exception {
        postJson("/api/orders/cancel", new JSONObject().put("id", id));
    }

    public StockMovement recordMovement(String productId, MovementType type, int amount,
                                        String ref, String reason, String operator) throws Exception {
        JSONObject obj = new JSONObject()
                .put("productId", productId)
                .put("type", type.name())
                .put("amount", amount)
                .put("referenceNo", ref == null ? "" : ref)
                .put("reason", reason == null ? "" : reason)
                .put("createdBy", operator == null ? "Android-Ops" : operator);
        String raw = postJson("/api/movements/record", obj);
        JSONObject resp = new JSONObject(raw);
        int after = resp.optInt("after", 0);
        return new StockMovement(
                resp.optLong("id", 0L), productId, "", null, type,
                HashChain.computeSignedDelta(type, amount), 0, after,
                ref == null ? "" : ref, reason == null ? "" : reason,
                operator == null ? "Android-Ops" : operator, LocalDateTime.now(), "", "");
    }

    public void saveSupplier(Supplier s, boolean createOnly) throws Exception {
        JSONObject obj = new JSONObject()
                .put("id", s.id())
                .put("name", s.name())
                .put("contactName", s.contactName())
                .put("email", s.email())
                .put("phone", s.phone())
                .put("address", s.address())
                .put("leadTimeDays", s.leadTimeDays())
                .put("notes", s.notes())
                .put("createOnly", createOnly);
        postJson("/api/suppliers/save", obj);
    }

    public void deleteSupplier(String id) throws Exception {
        postJson("/api/suppliers/delete", new JSONObject().put("id", id));
    }

    public void saveWarehouse(WarehouseLocation w, boolean createOnly) throws Exception {
        JSONObject obj = new JSONObject()
                .put("id", w.id())
                .put("name", w.name())
                .put("address", w.address())
                .put("managerName", w.managerName())
                .put("capacity", w.capacity())
                .put("active", w.active())
                .put("createOnly", createOnly);
        postJson("/api/warehouses/save", obj);
    }

    public void deleteWarehouse(String id) throws Exception {
        postJson("/api/warehouses/delete", new JSONObject().put("id", id));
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
                throw new IllegalArgumentException(msg.isEmpty() ? "Server error HTTP " + code : msg);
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
