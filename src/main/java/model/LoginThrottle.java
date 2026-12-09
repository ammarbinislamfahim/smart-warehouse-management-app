package model;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows down password guessing against the sign-in endpoints.
 *
 * Failures are counted per caller address and username together. After
 * {@code maxFailures} wrong guesses that pair is refused for the whole
 * cooldown, so somebody probing the server gets a handful of tries per
 * quarter hour instead of thousands per second. A correct password clears
 * the count immediately, so a person who mistypes twice and then gets it
 * right is never held back.
 *
 * Counting the address and username together is deliberate: a global lock on
 * a username would let anyone lock the administrator out on purpose.
 */
public final class LoginThrottle {

    public static final int DEFAULT_MAX_FAILURES = 5;
    public static final Duration DEFAULT_COOLDOWN = Duration.ofMinutes(15);

    /** Stops a flood of made-up usernames from growing the map without limit. */
    private static final int MAX_TRACKED = 2000;

    private final int maxFailures;
    private final Duration cooldown;
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    private record Attempt(int failures, Instant last) {
    }

    public LoginThrottle() {
        this(DEFAULT_MAX_FAILURES, DEFAULT_COOLDOWN);
    }

    public LoginThrottle(int maxFailures, Duration cooldown) {
        this.maxFailures = maxFailures;
        this.cooldown = cooldown;
    }

    /** The key a caller is counted under. Usernames differing only in case are the same account. */
    public static String key(String callerAddress, String username) {
        String caller = callerAddress == null ? "" : callerAddress.trim();
        String name = username == null ? "" : username.trim().toLowerCase();
        return caller + "|" + name;
    }

    /**
     * How long this caller must wait. {@link Duration#ZERO} means it may try
     * now, which is the answer for everybody who has not just been guessing.
     */
    public Duration retryAfter(String key) {
        Attempt attempt = attempts.get(key);
        if (attempt == null || attempt.failures() < maxFailures) {
            return Duration.ZERO;
        }
        Duration waited = Duration.between(attempt.last(), Instant.now());
        if (waited.compareTo(cooldown) >= 0) {
            // The cooldown has run out, so the slate is clean again.
            attempts.remove(key);
            return Duration.ZERO;
        }
        return cooldown.minus(waited);
    }

    public boolean isBlocked(String key) {
        return !retryAfter(key).isZero();
    }

    public void recordFailure(String key) {
        if (attempts.size() >= MAX_TRACKED) {
            purgeExpired();
        }
        attempts.merge(key, new Attempt(1, Instant.now()), (old, fresh) -> {
            // A failure after the cooldown starts the count over rather than adding to it.
            boolean stale = Duration.between(old.last(), fresh.last()).compareTo(cooldown) >= 0;
            return new Attempt(stale ? 1 : old.failures() + 1, fresh.last());
        });
    }

    public void recordSuccess(String key) {
        attempts.remove(key);
    }

    /** Failures counted against a key right now, for tests and the security log. */
    public int failures(String key) {
        Attempt attempt = attempts.get(key);
        return attempt == null ? 0 : attempt.failures();
    }

    private void purgeExpired() {
        Instant now = Instant.now();
        attempts.entrySet().removeIf(
                e -> Duration.between(e.getValue().last(), now).compareTo(cooldown) >= 0);
    }
}
