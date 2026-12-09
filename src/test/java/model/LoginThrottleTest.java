package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Duration;

import org.junit.Test;

public class LoginThrottleTest {

    @Test
    public void blocksOnlyAfterTheAllowanceIsUsedUp() {
        var throttle = new LoginThrottle(3, Duration.ofMinutes(15));
        String key = LoginThrottle.key("203.0.113.7", "admin");

        throttle.recordFailure(key);
        throttle.recordFailure(key);
        assertFalse("two wrong guesses should still be allowed", throttle.isBlocked(key));

        throttle.recordFailure(key);
        assertTrue("the third wrong guess should start the cooldown", throttle.isBlocked(key));
        assertTrue(throttle.retryAfter(key).toMinutes() >= 14);
    }

    @Test
    public void aCorrectPasswordClearsTheCount() {
        var throttle = new LoginThrottle(3, Duration.ofMinutes(15));
        String key = LoginThrottle.key("203.0.113.7", "admin");

        throttle.recordFailure(key);
        throttle.recordFailure(key);
        throttle.recordSuccess(key);

        assertEquals(0, throttle.failures(key));
        assertFalse(throttle.isBlocked(key));
    }

    @Test
    public void theBlockLiftsOnceTheCooldownHasPassed() throws InterruptedException {
        var throttle = new LoginThrottle(2, Duration.ofMillis(60));
        String key = LoginThrottle.key("203.0.113.7", "admin");

        throttle.recordFailure(key);
        throttle.recordFailure(key);
        assertTrue(throttle.isBlocked(key));

        Thread.sleep(80);
        assertFalse("the cooldown should expire by itself", throttle.isBlocked(key));
        assertEquals("and the count should start over", 0, throttle.failures(key));
    }

    @Test
    public void callersAndAccountsAreCountedSeparately() {
        var throttle = new LoginThrottle(2, Duration.ofMinutes(15));
        String attacker = LoginThrottle.key("203.0.113.7", "admin");
        String sameAccountElsewhere = LoginThrottle.key("198.51.100.4", "admin");
        String otherAccountSameLine = LoginThrottle.key("203.0.113.7", "picker");

        throttle.recordFailure(attacker);
        throttle.recordFailure(attacker);

        assertTrue(throttle.isBlocked(attacker));
        assertFalse("a real admin on another connection must still get in",
                throttle.isBlocked(sameAccountElsewhere));
        assertFalse("and other staff behind the same address must not be punished",
                throttle.isBlocked(otherAccountSameLine));
    }

    @Test
    public void usernameCasingDoesNotCreateAFreshAllowance() {
        assertEquals(LoginThrottle.key("203.0.113.7", "admin"),
                LoginThrottle.key("203.0.113.7", "ADMIN"));
    }

    @Test
    public void theCallerIsTheFirstEntryInTheForwardedChain() {
        // The host's proxies append themselves and the one they use changes from
        // request to request, so only the first entry identifies the caller.
        assertEquals("203.0.113.55",
                WarehouseHttpServer.callerAddress("203.0.113.55, 10.9.0.4", "10.0.0.1"));
        assertEquals("203.0.113.55",
                WarehouseHttpServer.callerAddress("203.0.113.55, 10.9.0.9", "10.0.0.1"));
    }

    @Test
    public void withoutAProxyTheSocketAddressIsUsed() {
        assertEquals("192.168.1.40", WarehouseHttpServer.callerAddress(null, "192.168.1.40"));
        assertEquals("192.168.1.40", WarehouseHttpServer.callerAddress("  ", "192.168.1.40"));
        assertEquals("unknown", WarehouseHttpServer.callerAddress(null, null));
    }
}
