package model;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Turns a password into something safe to store. Passwords are never saved in
 * readable form; what goes in the database is a salted PBKDF2 hash.
 *
 * Stored format: pbkdf2:iterations:salt:hash   (salt and hash are Base64)
 *
 * The Android app keeps a copy of this class so a phone can check the same
 * password offline without ever holding the plain text.
 */
public final class PasswordHash {
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int ITERATIONS = 120_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RNG = new SecureRandom();

    private PasswordHash() {
    }

    public static String hash(String password) {
        byte[] salt = new byte[SALT_BYTES];
        RNG.nextBytes(salt);
        byte[] key = derive(password, salt, ITERATIONS);
        return "pbkdf2:" + ITERATIONS
                + ":" + Base64.getEncoder().encodeToString(salt)
                + ":" + Base64.getEncoder().encodeToString(key);
    }

    /** True when the password matches the stored hash. Never throws on bad input. */
    public static boolean verify(String password, String stored) {
        if (password == null || stored == null) {
            return false;
        }
        String[] parts = stored.split(":");
        if (parts.length != 4 || !"pbkdf2".equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            byte[] actual = derive(password, salt, iterations);
            // Constant-time compare, so a wrong password cannot be guessed by timing.
            return MessageDigest.isEqual(expected, actual);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        try {
            var spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("Password hashing is unavailable on this JVM", e);
        }
    }

    /** Rejects the obviously unsafe passwords before they reach the database. */
    public static void requireAcceptable(String password) {
        String p = password == null ? "" : password;
        if (p.length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters");
        }
        if (p.trim().isEmpty()) {
            throw new IllegalArgumentException("Password cannot be only spaces");
        }
    }
}
