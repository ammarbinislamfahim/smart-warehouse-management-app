package model;

/**
 * Settings shared by every tier of the system. The Android app keeps a copy of
 * these values in its own SyncConfig class; if you change one side, change both.
 */
public final class SyncConfig {

    /** UDP port the desktop listens on so phones can find it without a QR code. */
    public static final int DISCOVERY_PORT = 8099;

    /** Every discovery probe starts with this, followed by the pairing key. */
    public static final String DISCOVERY_REQUEST_PREFIX = "WM-DISCOVER:";

    /**
     * Shared key that proves a device is running our app before the desktop
     * hands out its access token. Override it on both sides for a real
     * deployment; the default only exists so the demo works out of the box.
     */
    public static final String DEFAULT_PAIRING_KEY = "warehouse-lab-2026";

    private SyncConfig() {
    }

    public static String pairingKey() {
        String fromEnv = System.getenv("WAREHOUSE_PAIRING_KEY");
        return (fromEnv != null && !fromEnv.isBlank()) ? fromEnv.trim() : DEFAULT_PAIRING_KEY;
    }
}
