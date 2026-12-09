package model;

/**
 * Who is signed in to this copy of the desktop software.
 *
 * One running desktop app has exactly one signed-in operator, so a single
 * static holder is enough and every screen agrees on whose name goes into the
 * stock ledger. The token is the same kind the phone and the website use, which
 * is how the built-in scanner window talks to the local REST API.
 */
public final class DesktopSession {
    private static volatile AuthService.Session current;

    private DesktopSession() {
    }

    public static void set(AuthService.Session session) {
        current = session;
    }

    public static void clear() {
        current = null;
    }

    public static boolean isSignedIn() {
        return current != null;
    }

    public static UserAccount user() {
        return current == null ? null : current.user();
    }

    public static String token() {
        return current == null ? "" : current.token();
    }

    public static boolean isAdmin() {
        return current != null && current.user().isAdmin();
    }

    /** The name written to the ledger. Falls back only if somehow nobody is signed in. */
    public static String operatorName() {
        return current == null ? "Operations" : current.user().displayName();
    }
}
