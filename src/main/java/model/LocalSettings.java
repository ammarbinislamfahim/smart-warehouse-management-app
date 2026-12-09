package model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Settings for an installed copy of this app, read from
 * ~/.config/warehouse-management/env as plain KEY=VALUE lines.
 *
 * Launching from a terminal still wins: a real environment variable is always
 * preferred over the file. The file exists because an app started from the
 * desktop menu inherits no variables, and it lives outside the project so no
 * database address or password is ever committed.
 */
public final class LocalSettings {

    private static final Path FILE = Path.of(
            System.getProperty("user.home", "."), ".config", "warehouse-management", "env");

    private static Map<String, String> values;

    private LocalSettings() {
    }

    /** The file this app reads its settings from. */
    public static Path file() {
        return FILE;
    }

    /** Null when the key is missing, or when there is no settings file at all. */
    public static synchronized String get(String key) {
        if (values == null) {
            values = load();
        }
        return values.get(key);
    }

    private static Map<String, String> load() {
        var out = new HashMap<String, String>();
        if (!Files.isReadable(FILE)) {
            return out;
        }
        try {
            for (String line : Files.readAllLines(FILE)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                out.put(trimmed.substring(0, eq).trim(), unquote(trimmed.substring(eq + 1).trim()));
            }
        } catch (IOException e) {
            System.err.println("Could not read " + FILE + ": " + e.getMessage());
        }
        return out;
    }

    /** Accepts KEY="value" too, the way these files are usually written. */
    private static String unquote(String raw) {
        boolean quoted = raw.length() >= 2
                && ((raw.startsWith("\"") && raw.endsWith("\""))
                    || (raw.startsWith("'") && raw.endsWith("'")));
        return quoted ? raw.substring(1, raw.length() - 1) : raw;
    }
}
