package model;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import model.UserAccount.Role;

/**
 * The single place where sign-ins are decided, for all three platforms.
 *
 * The user list lives in the database, so whichever server owns the database is
 * in charge of who may sign in. Point the desktop or the website at the central
 * database and they all honour the same accounts.
 *
 * A successful sign-in creates a row in auth_sessions and hands back a random
 * token. The website keeps that token in a cookie and the phone keeps it in its
 * settings; both are checked the same way on every later request.
 */
public class AuthService {
    /** How long a sign-in stays valid before the user has to type the password again. */
    public static final long SESSION_DAYS = 30;

    private static final SecureRandom RNG = new SecureRandom();

    /** What a caller gets back after signing in. */
    public record Session(String token, UserAccount user, LocalDateTime expiresAt) {
    }

    private final Database db;

    public AuthService() {
        this(new Database());
    }

    public AuthService(Database db) {
        this.db = db;
    }

    // ---------- Sign in / out ----------

    /**
     * Checks a username and password and starts a session.
     * Throws IllegalArgumentException with a message safe to show the user.
     */
    public Session login(String username, String password, String deviceId) {
        String name = normalize(username);
        if (name.isEmpty() || password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Enter both a username and a password");
        }
        String storedHash = passwordHashOf(name);
        if (storedHash == null || !PasswordHash.verify(password, storedHash)) {
            // Same message either way, so a wrong guess does not reveal valid usernames.
            throw new IllegalArgumentException("Wrong username or password");
        }
        UserAccount user = find(name).orElseThrow(
                () -> new IllegalArgumentException("Wrong username or password"));
        if (!user.active()) {
            throw new IllegalArgumentException("This account has been disabled by an administrator");
        }

        String token = newToken();
        LocalDateTime expires = LocalDateTime.now().plusDays(SESSION_DAYS);
        try (var c = db.connect();
             var ps = c.prepareStatement(
                     "INSERT INTO auth_sessions (token, username, device_id, expires_at) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, token);
            ps.setString(2, user.username());
            ps.setString(3, deviceId == null ? "" : deviceId.trim());
            ps.setTimestamp(4, Timestamp.valueOf(expires));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not start the session", e);
        }
        touchLastLogin(user.username());
        return new Session(token, user, expires);
    }

    /** The user behind a token, or empty if it is unknown, expired or disabled. */
    public Optional<UserAccount> userForToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        var sql = """
                SELECT u.username, u.full_name, u.role, u.active, s.expires_at
                FROM auth_sessions s JOIN users u ON u.username = s.username
                WHERE s.token = ?""";
        try (var c = db.connect(); var ps = c.prepareStatement(sql)) {
            ps.setString(1, token.trim());
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                Timestamp expires = rs.getTimestamp("expires_at");
                if (expires != null && expires.toLocalDateTime().isBefore(LocalDateTime.now())) {
                    logout(token);
                    return Optional.empty();
                }
                UserAccount user = mapUser(rs);
                return user.active() ? Optional.of(user) : Optional.empty();
            }
        } catch (SQLException e) {
            return Optional.empty();
        }
    }

    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        try (var c = db.connect();
             var ps = c.prepareStatement("DELETE FROM auth_sessions WHERE token = ?")) {
            ps.setString(1, token.trim());
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // Already gone, which is the outcome we wanted anyway.
        }
    }

    /** Used when an admin disables someone: every device they used is signed out. */
    public int logoutAllSessions(String username) {
        try (var c = db.connect();
             var ps = c.prepareStatement("DELETE FROM auth_sessions WHERE username = ?")) {
            ps.setString(1, normalize(username));
            return ps.executeUpdate();
        } catch (SQLException e) {
            return 0;
        }
    }

    /** Housekeeping so the table does not fill up with dead sessions. */
    public int purgeExpiredSessions() {
        try (var c = db.connect();
             var ps = c.prepareStatement("DELETE FROM auth_sessions WHERE expires_at < ?")) {
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            return ps.executeUpdate();
        } catch (SQLException e) {
            return 0;
        }
    }

    // ---------- Managing accounts ----------

    public List<UserAccount> getAll() {
        var out = new ArrayList<UserAccount>();
        try (var c = db.connect();
             var ps = c.prepareStatement(
                     "SELECT username, full_name, role, active FROM users ORDER BY username");
             var rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(mapUser(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read the user list", e);
        }
        return out;
    }

    public Optional<UserAccount> find(String username) {
        try (var c = db.connect();
             var ps = c.prepareStatement(
                     "SELECT username, full_name, role, active FROM users WHERE username = ?")) {
            ps.setString(1, normalize(username));
            try (var rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapUser(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not look up that user", e);
        }
    }

    public boolean exists(String username) {
        return find(username).isPresent();
    }

    public UserAccount createUser(String username, String password, String fullName, Role role) {
        String name = normalize(username);
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Username is required");
        }
        if (!name.matches("[a-z0-9._-]{3,40}")) {
            throw new IllegalArgumentException(
                    "Username must be 3-40 characters: letters, numbers, dot, dash or underscore");
        }
        if (exists(name)) {
            throw new IllegalArgumentException("Username '" + name + "' is already taken");
        }
        PasswordHash.requireAcceptable(password);
        try (var c = db.connect();
             var ps = c.prepareStatement(
                     "INSERT INTO users (username, password_hash, full_name, role, active) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, name);
            ps.setString(2, PasswordHash.hash(password));
            ps.setString(3, fullName == null ? "" : fullName.trim());
            ps.setString(4, (role == null ? Role.STAFF : role).name());
            ps.setBoolean(5, true);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not create that user", e);
        }
        return new UserAccount(name, fullName == null ? "" : fullName.trim(),
                role == null ? Role.STAFF : role, true);
    }

    public void setPassword(String username, String newPassword) {
        PasswordHash.requireAcceptable(newPassword);
        String name = normalize(username);
        try (var c = db.connect();
             var ps = c.prepareStatement("UPDATE users SET password_hash = ? WHERE username = ?")) {
            ps.setString(1, PasswordHash.hash(newPassword));
            ps.setString(2, name);
            if (ps.executeUpdate() == 0) {
                throw new IllegalArgumentException("No such user: " + name);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not change that password", e);
        }
        // A new password means the old devices have to sign in again.
        logoutAllSessions(name);
    }

    /** Lets a signed-in person change their own password, old one required. */
    public void changeOwnPassword(String username, String currentPassword, String newPassword) {
        String stored = passwordHashOf(normalize(username));
        if (stored == null || !PasswordHash.verify(currentPassword, stored)) {
            throw new IllegalArgumentException("Your current password is not correct");
        }
        setPassword(username, newPassword);
    }

    public void setActive(String username, boolean active) {
        String name = normalize(username);
        if (!active && isLastActiveAdmin(name)) {
            throw new IllegalArgumentException("Keep at least one active administrator");
        }
        try (var c = db.connect();
             var ps = c.prepareStatement("UPDATE users SET active = ? WHERE username = ?")) {
            ps.setBoolean(1, active);
            ps.setString(2, name);
            if (ps.executeUpdate() == 0) {
                throw new IllegalArgumentException("No such user: " + name);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not update that user", e);
        }
        if (!active) {
            logoutAllSessions(name);
        }
    }

    public void setRole(String username, Role role) {
        String name = normalize(username);
        if (role != Role.ADMIN && isLastActiveAdmin(name)) {
            throw new IllegalArgumentException("Keep at least one active administrator");
        }
        try (var c = db.connect();
             var ps = c.prepareStatement("UPDATE users SET role = ? WHERE username = ?")) {
            ps.setString(1, role.name());
            ps.setString(2, name);
            if (ps.executeUpdate() == 0) {
                throw new IllegalArgumentException("No such user: " + name);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not update that role", e);
        }
    }

    /**
     * The stored hash for a user, which is also what a device caches so the same
     * person can sign in while offline. Package-private plus one public use in
     * login(), so the hash never travels further than it has to.
     */
    String passwordHashOf(String username) {
        try (var c = db.connect();
             var ps = c.prepareStatement("SELECT password_hash FROM users WHERE username = ?")) {
            ps.setString(1, normalize(username));
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            return null;
        }
    }

    /**
     * Makes sure somebody can sign in on a fresh database. The credentials come
     * from ADMIN_USER / ADMIN_PASSWORD so nothing secret is compiled in; the
     * fallback exists only so the lab demo works out of the box.
     */
    public UserAccount ensureDefaultAdmin() {
        String name = normalize(env("ADMIN_USER", "admin"));
        String password = env("ADMIN_PASSWORD", "warehouse123");
        Optional<UserAccount> existing = find(name);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (!getAll().isEmpty()) {
            // Somebody already set this database up; do not add accounts behind their back.
            return null;
        }
        return createUser(name, password, "Warehouse Administrator", Role.ADMIN);
    }

    public boolean isUsingDefaultAdminPassword() {
        if (System.getenv("ADMIN_PASSWORD") != null) {
            return false;
        }
        String stored = passwordHashOf(normalize(env("ADMIN_USER", "admin")));
        return stored != null && PasswordHash.verify("warehouse123", stored);
    }

    private boolean isLastActiveAdmin(String username) {
        try (var c = db.connect();
             var ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND active = TRUE AND username <> ?")) {
            ps.setString(1, username);
            try (var rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 0;
            }
        } catch (SQLException e) {
            return false;
        }
    }

    private void touchLastLogin(String username) {
        try (var c = db.connect();
             var ps = c.prepareStatement("UPDATE users SET last_login_at = ? WHERE username = ?")) {
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            ps.setString(2, username);
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // Only used for display; not worth failing a sign-in over.
        }
    }

    private static UserAccount mapUser(ResultSet rs) throws SQLException {
        return new UserAccount(
                rs.getString("username"),
                rs.getString("full_name"),
                Role.fromString(rs.getString("role")),
                rs.getBoolean("active")
        );
    }

    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase();
    }

    private static String newToken() {
        byte[] raw = new byte[32];
        RNG.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }
}
