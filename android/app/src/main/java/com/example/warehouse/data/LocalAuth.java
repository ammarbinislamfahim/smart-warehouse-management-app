package com.example.warehouse.data;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Lets someone sign in on this phone while it has no connection.
 *
 * The first sign-in for an account has to reach a server, which is what proves
 * the account is real. At that moment we store the username and a salted hash
 * of the password on the phone. After that the same person can sign in offline:
 * their password is checked against the stored hash, their work is saved to the
 * local database, and the outbox uploads it when a server is reachable again.
 *
 * Only the last person to sign in online is remembered, which matches how a
 * handheld device is actually used on a shift.
 */
public final class LocalAuth {
    private static final String PREFS = "wm_local_auth";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_FULL_NAME = "full_name";
    private static final String KEY_ROLE = "role";
    private static final String KEY_HASH = "password_hash";

    /** What we know about the person signed in on this phone. */
    public record Profile(String username, String fullName, String role) {
        public boolean isAdmin() {
            return "ADMIN".equalsIgnoreCase(role);
        }

        public String displayName() {
            return fullName == null || fullName.trim().isEmpty() ? username : fullName;
        }
    }

    private final SharedPreferences prefs;

    public LocalAuth(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Called after the server accepted this password, so offline sign-in works next time. */
    public void rememberForOffline(String username, String fullName, String role, String password) {
        prefs.edit()
                .putString(KEY_USERNAME, normalize(username))
                .putString(KEY_FULL_NAME, fullName == null ? "" : fullName)
                .putString(KEY_ROLE, role == null ? "STAFF" : role)
                .putString(KEY_HASH, PasswordHash.hash(password))
                .apply();
    }

    /**
     * Checks a password against the stored hash. Returns the profile on a match,
     * or null when the username is different or nothing has been cached yet.
     */
    public Profile verifyOffline(String username, String password) {
        String cachedName = prefs.getString(KEY_USERNAME, "");
        String cachedHash = prefs.getString(KEY_HASH, "");
        if (cachedName.isEmpty() || cachedHash.isEmpty()) {
            return null;
        }
        if (!cachedName.equals(normalize(username)) || !PasswordHash.verify(password, cachedHash)) {
            return null;
        }
        return cachedProfile();
    }

    public Profile cachedProfile() {
        String username = prefs.getString(KEY_USERNAME, "");
        if (username.isEmpty()) {
            return null;
        }
        return new Profile(username,
                prefs.getString(KEY_FULL_NAME, ""),
                prefs.getString(KEY_ROLE, "STAFF"));
    }

    public boolean hasOfflineCredentials() {
        return !prefs.getString(KEY_HASH, "").isEmpty();
    }

    /**
     * Wipes the cached credentials. Used when an administrator's change makes
     * them stale, or when the user signs out for good.
     */
    public void clear() {
        prefs.edit().clear().apply();
    }

    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase();
    }
}
