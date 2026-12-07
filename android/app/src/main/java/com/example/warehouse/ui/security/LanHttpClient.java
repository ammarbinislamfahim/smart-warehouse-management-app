package com.example.warehouse.ui.security;

import android.os.Handler;
import android.os.Looper;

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
        executor.execute(() -> {
            String resp = executeRequest(trimBase(baseUrl) + path, "GET", null);
            mainHandler.post(() -> onResult.accept(resp));
        });
    }

    public void postScan(String baseUrl, String sku, String type, int qty, Consumer<String> onResult) {
        executor.execute(() -> {
            String form = "sku=" + enc(sku) + "&type=" + enc(type) + "&qty=" + qty
                    + "&ref=ANDROID-LAN&operator=Android-Handheld";
            String resp = executeRequest(trimBase(baseUrl) + "/api/scan", "POST", form);
            mainHandler.post(() -> onResult.accept(resp));
        });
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

    private static String executeRequest(String fullUrl, String method, String body) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(fullUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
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
            return "HTTP " + code + "\n" + sb;
        } catch (Exception e) {
            return "Connection failed: " + e.getMessage();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
