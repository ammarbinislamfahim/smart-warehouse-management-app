package com.example.warehouse.ui.security;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Background HTTP client for optional LAN communication with desktop WarehouseHttpServer.
 */
public final class LanHttpClient {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public void get(String baseUrl, String path, Consumer<String> onResult) {
        get(baseUrl, "", path, onResult);
    }

    public void get(String baseUrl, String token, String path, Consumer<String> onResult) {
        executor.execute(() -> {
            String resp = executeRequest(trimBase(baseUrl) + path, token, "GET", null);
            mainHandler.post(() -> onResult.accept(formatFriendlyResponse(path, resp)));
        });
    }

    public void postScan(String baseUrl, String sku, String type, int qty, Consumer<String> onResult) {
        postScan(baseUrl, "", sku, type, qty, onResult);
    }

    public void postScan(String baseUrl, String token, String sku, String type, int qty, Consumer<String> onResult) {
        executor.execute(() -> {
            String form = "sku=" + enc(sku) + "&type=" + enc(type) + "&qty=" + qty
                    + "&ref=ANDROID-LAN&operator=Android-Handheld";
            String resp = executeRequest(trimBase(baseUrl) + "/api/scan", token, "POST", form);
            mainHandler.post(() -> onResult.accept(formatFriendlyResponse("/api/scan", resp)));
        });
    }

    private static String formatFriendlyResponse(String path, String raw) {
        if (raw == null || raw.startsWith("Connection failed:") || raw.startsWith("Error:")) {
            return raw == null ? "No response from server" : raw;
        }
        try {
            JSONObject obj = new JSONObject(raw);
            if (obj.has("error")) {
                return "Server error: " + obj.optString("error");
            }
            if ("/api/health".equals(path)) {
                int port = obj.optInt("port", 8085);
                return "Online · Laptop server healthy (Port " + port + ")";
            }
            if ("/api/scan".equals(path)) {
                return String.format(java.util.Locale.US, "Recorded scan: %s %s (%d -> %d)",
                        obj.optString("sku"), obj.optString("type"),
                        obj.optInt("before"), obj.optInt("after"));
            }
            if ("/api/analytics".equals(path)) {
                return String.format(java.util.Locale.US, "Online · %d SKUs · %d units · Valuation Tk %s",
                        obj.optInt("totalSkus"), obj.optInt("totalUnits"), obj.optString("retailValueTk", "0"));
            }
        } catch (Exception ignored) {
        }
        return "Connected successfully";
    }

    private static String trimBase(String url) {
        String u = url == null ? "" : url.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    private static String enc(String v) {
        return URLEncoder.encode(v == null ? "" : v, StandardCharsets.UTF_8);
    }

    private static String executeRequest(String fullUrl, String token, String method, String body) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(fullUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            if (token != null && !token.trim().isEmpty()) {
                conn.setRequestProperty("X-Warehouse-Token", token.trim());
            }
            if ("POST".equals(method) && body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line);
                    }
                }
            }
            if (code >= 400 && sb.length() == 0) {
                return "Error: HTTP " + code;
            }
            return sb.toString();
        } catch (Exception e) {
            return "Connection failed: " + e.getMessage();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
