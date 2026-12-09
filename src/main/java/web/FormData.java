package web;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads values out of an HTML form submission or a URL query string.
 * Browsers post forms as "name=value&amp;other=value", so this is all we need.
 */
public final class FormData {
    private final Map<String, String> values;

    private FormData(Map<String, String> values) {
        this.values = values;
    }

    public static FormData parse(String raw) {
        var map = new LinkedHashMap<String, String>();
        if (raw != null && !raw.isBlank()) {
            for (String pair : raw.split("&")) {
                if (pair.isBlank()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                String key = eq < 0 ? pair : pair.substring(0, eq);
                String val = eq < 0 ? "" : pair.substring(eq + 1);
                map.put(decode(key), decode(val));
            }
        }
        return new FormData(map);
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    public String get(String key) {
        return get(key, "");
    }

    public String get(String key, String fallback) {
        String v = values.get(key);
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }

    /** Empty string becomes null, which is what the models expect for "no supplier". */
    public String getNullable(String key) {
        String v = get(key);
        return v.isEmpty() ? null : v;
    }

    public int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(get(key, String.valueOf(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }
}
