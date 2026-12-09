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

    public static boolean hasCloudServer() {
        return !CLOUD_BASE_URL.trim().isEmpty();
    }

    private SyncConfig() {
    }
}
