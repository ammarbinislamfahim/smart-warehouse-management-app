package com.example.warehouse.data;

/**
 * Connection settings for the app. The desktop keeps a matching copy in its own
 * model/SyncConfig.java; if you change a value here, change it there too.
 */
public final class SyncConfig {

    /** UDP port the desktop listens on so we can find it on the local network. */
    public static final int DISCOVERY_PORT = 8099;

    /** Every discovery probe we broadcast starts with this, then the pairing key. */
    public static final String DISCOVERY_REQUEST_PREFIX = "WM-DISCOVER:";

    /** Proves to the desktop that we are its app before it tells us its address. */
    public static final String PAIRING_KEY = "warehouse-lab-2026";

    /** How long to wait for a workstation to answer a broadcast. */
    public static final int DISCOVERY_TIMEOUT_MS = 1200;

    /**
     * The hosted central server, used whenever the phone has internet. Fill it
     * in after deploying, e.g. "https://warehouse-xyz.onrender.com". Left blank,
     * the app simply skips the cloud and looks for a workstation on the local
     * network instead.
     *
     * This is only an address, not a secret: nobody gets any data from it until
     * they sign in with their own username and password.
     */
    public static final String CLOUD_BASE_URL = "https://warehouse-central.onrender.com";

    private static String cloudBaseUrl = CLOUD_BASE_URL;

    /** The cloud address discovery should use. Normally CLOUD_BASE_URL. */
    public static String cloudBaseUrl() {
        return cloudBaseUrl;
    }

    /**
     * Lets a test point discovery somewhere harmless. Without it, a test that
     * simulates "no server reachable" still finds the real hosted server over
     * the internet and is refused there, which is not what it is checking.
     */
    public static void setCloudBaseUrlForTesting(String url) {
        cloudBaseUrl = url == null ? "" : url.trim();
    }

    public static boolean hasCloudServer() {
        return !cloudBaseUrl.trim().isEmpty();
    }

    private static boolean lanDiscoveryEnabled = true;

    /** Whether discovery may broadcast for a workstation on the local network. */
    public static boolean lanDiscoveryEnabled() {
        return lanDiscoveryEnabled;
    }

    /**
     * The same idea as the cloud switch, for the last step of discovery. A test
     * machine may well have the desktop app running on it, and a test that
     * simulates "no server reachable" would otherwise find that workstation and
     * be refused by its accounts instead.
     */
    public static void setLanDiscoveryForTesting(boolean enabled) {
        lanDiscoveryEnabled = enabled;
    }

    private SyncConfig() {
    }
}
