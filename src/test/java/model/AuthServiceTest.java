package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.fail;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;

import org.junit.Before;
import org.junit.Test;

import model.UserAccount.Role;

/**
 * Covers the sign-in rules every platform depends on: passwords are never
 * stored readably, sessions can be ended, and a disabled account is locked out
 * of all three apps at once.
 */
public class AuthServiceTest {

    private Database db;
    private AuthService auth;

    @Before
    public void setUp() throws Exception {
        Path dir = Files.createTempDirectory("wm-auth");
        db = Database.forH2Path(dir.resolve("auth-db"));
        try (var c = db.connect()) {
            SchemaSeeder.ensureAuthTables(c);
        }
        auth = new AuthService(db);
        auth.createUser("boss", "secret123", "Nadia Rahman", Role.ADMIN);
        auth.createUser("picker", "pickit456", "Tariq Hasan", Role.STAFF);
    }

    @Test
    public void storedPasswordIsSaltedAndNotReadable() {
        String stored = auth.passwordHashOf("boss");
        assertTrue(stored.startsWith("pbkdf2:"));
        assertFalse("the password itself must never be stored", stored.contains("secret123"));
        assertTrue(PasswordHash.verify("secret123", stored));
        assertFalse(PasswordHash.verify("Secret123", stored));

        // The same password hashed twice gives different output, because of the salt.
        assertNotEquals(PasswordHash.hash("secret123"), PasswordHash.hash("secret123"));
    }

    @Test
    public void signingInGivesATokenThatIdentifiesTheUser() {
        var session = auth.login("boss", "secret123", "laptop-1");
        assertFalse(session.token().isEmpty());
        assertEquals(Role.ADMIN, session.user().role());

        var found = auth.userForToken(session.token());
        assertTrue(found.isPresent());
        assertEquals("boss", found.get().username());
        assertTrue(found.get().isAdmin());
    }

    @Test
    public void usernameIsNotCaseSensitiveButPasswordIs() {
        assertEquals("boss", auth.login("BOSS", "secret123", "laptop-1").user().username());
        refused(() -> auth.login("boss", "SECRET123", "x"));
    }

    @Test
    public void wrongPasswordAndUnknownUserAreRefusedTheSameWay() {
        String wrongPassword = refused(() -> auth.login("boss", "nope", "laptop-1"));
        String noSuchUser = refused(() -> auth.login("nobody", "nope", "laptop-1"));
        // Identical wording, so guessing cannot reveal which usernames exist.
        assertEquals(wrongPassword, noSuchUser);
    }

    @Test
    public void signingOutEndsThatSessionOnly() {
        String phone = auth.login("picker", "pickit456", "phone-1").token();
        String laptop = auth.login("picker", "pickit456", "laptop-9").token();

        auth.logout(phone);
        assertTrue(auth.userForToken(phone).isEmpty());
        assertTrue("the other device stays signed in", auth.userForToken(laptop).isPresent());
    }

    @Test
    public void disablingAnAccountLocksEveryDeviceOut() {
        String token = auth.login("picker", "pickit456", "phone-1").token();
        auth.setActive("picker", false);

        assertTrue(auth.userForToken(token).isEmpty());
        refused(() -> auth.login("picker", "pickit456", "phone-1"));

        auth.setActive("picker", true);
        assertTrue(auth.login("picker", "pickit456", "phone-1").user().active());
    }

    @Test
    public void changingAPasswordSignsTheOldDevicesOut() {
        String token = auth.login("picker", "pickit456", "phone-1").token();
        auth.setPassword("picker", "brandnew789");

        assertTrue(auth.userForToken(token).isEmpty());
        refused(() -> auth.login("picker", "pickit456", "phone-1"));
        assertTrue(auth.login("picker", "brandnew789", "phone-1").token().length() > 20);
    }

    @Test
    public void changingYourOwnPasswordNeedsTheCurrentOne() {
        refused(() -> auth.changeOwnPassword("picker", "guessing", "newpass123"));
        auth.changeOwnPassword("picker", "pickit456", "newpass123");
        assertTrue(auth.login("picker", "newpass123", "phone-1").token().length() > 20);
    }

    @Test
    public void anExpiredSessionStopsWorking() throws Exception {
        String token = auth.login("boss", "secret123", "laptop-1").token();
        // Backdate the expiry, which is what happens after SESSION_DAYS pass.
        try (var c = db.connect();
             var ps = c.prepareStatement("UPDATE auth_sessions SET expires_at = ? WHERE token = ?")) {
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)));
            ps.setString(2, token);
            ps.executeUpdate();
        }
        assertTrue(auth.userForToken(token).isEmpty());
    }

    @Test
    public void accountRulesAreEnforced() {
        refused(() -> auth.createUser("boss", "another123", "Duplicate", Role.STAFF));
        refused(() -> auth.createUser("ok.name", "short", "Weak password", Role.STAFF));
        refused(() -> auth.createUser("no spaces", "longenough", "Bad username", Role.STAFF));
        // The system must never be left without an administrator.
        refused(() -> auth.setActive("boss", false));
        refused(() -> auth.setRole("boss", Role.STAFF));
    }

    @Test
    public void staffCannotBeMistakenForAnAdministrator() {
        var picker = auth.find("picker").orElseThrow();
        assertFalse(picker.isAdmin());
        assertEquals("Tariq Hasan", picker.displayName());
        assertEquals(2, auth.getAll().size());
    }

    /** Runs something that should be rejected and returns the message shown. */
    private static String refused(Runnable action) {
        try {
            action.run();
            fail("expected this to be refused");
            return "";
        } catch (IllegalArgumentException expected) {
            return expected.getMessage();
        }
    }
}
