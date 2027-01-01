package net.zuretz.easyauthtrusted;

public final class PremiumClaimGuardTest {
    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAIL: " + msg);
        }
    }

    private static void assertFalse(boolean cond, String msg) {
        if (cond) {
            throw new AssertionError("FAIL (expected false): " + msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("FAIL: " + msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    public static void main(String[] args) {
        // 1. Spoofed-UUID cracked client fails Mojang hasJoined -> rollback to UNKNOWN
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object loginConn = new Object();
            guard.recordPreHello(loginConn, "NewPlayer", true);
            PremiumClaimGuard.PreHello pre = guard.consumePreHello(loginConn);
            assertTrue(pre != null && pre.wasUnclaimed, "preHello should capture unclaimed state");
            guard.beginProvisionalClaim(loginConn, pre.username);
            assertTrue(guard.hasPendingProvisional("NewPlayer"), "provisional claim should be active");
            assertEquals("NewPlayer", guard.onLoginDisconnect(loginConn), "login disconnect must trigger rollback");
            assertFalse(guard.hasPendingProvisional("NewPlayer"), "provisional claim cleared after rollback");
            assertEquals(0, guard.trackedHandlerCount(), "no leaked handlers after login rollback");
        }

        // 2. Unwhitelisted Mojang player passes hasJoined, rejected by whitelist during LOGIN -> rollback
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object loginConn = new Object();
            guard.beginProvisionalClaim(loginConn, "RandomStranger");
            assertEquals("RandomStranger", guard.onLoginDisconnect(loginConn), "whitelist kick must roll back");
            assertEquals(0, guard.trackedHandlerCount(), "no leaked handlers");
        }

        // 3. Genuine verified whitelisted player reaches BEFORE_CONFIGURE (with Mojang casing change) -> confirmed
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object loginConn = new Object();
            guard.beginProvisionalClaim(loginConn, "trozure");
            assertTrue(guard.confirmVerified("Trozure"), "entering configuration must confirm provisional claim");
            assertFalse(guard.hasPendingProvisional("Trozure"), "no longer pending once confirmed");
            assertEquals(null, guard.onLoginDisconnect(loginConn), "any late disconnect must NOT roll back confirmed claim");
            assertEquals(0, guard.trackedHandlerCount(), "no leaked handlers after confirm");
        }

        // 4. Already-locked premium account (wasUnclaimed = false): failed spoofed attempt must NEVER roll back
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object attackerConn = new Object();
            guard.recordPreHello(attackerConn, "Trozure", false);
            PremiumClaimGuard.PreHello pre = guard.consumePreHello(attackerConn);
            assertFalse(pre.wasUnclaimed, "already locked account must not be unclaimed");
            assertEquals(null, guard.onLoginDisconnect(attackerConn), "attacker disconnect must never roll back locked account");
            assertEquals(0, guard.trackedHandlerCount(), "no leaked handlers");
        }

        // 5. Concurrent race: attacker connects first, real premium player connects 100ms later
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object attackerLogin = new Object();
            Object realLogin = new Object();

            guard.beginProvisionalClaim(attackerLogin, "Alice");
            assertTrue(guard.hasPendingProvisional("Alice"), "real player sees pending provisional");
            guard.beginProvisionalClaim(realLogin, "Alice");

            // Attacker fails hasJoined while real player is still verifying -> must NOT roll back yet
            assertEquals(null, guard.onLoginDisconnect(attackerLogin), "attacker disconnect must not roll back while real login active");
            assertTrue(guard.hasPendingProvisional("Alice"), "Alice still pending for real player");

            // Real player passes hasJoined + whitelist and reaches BEFORE_CONFIGURE -> confirmed!
            assertTrue(guard.confirmVerified("Alice"), "real player confirms Alice");
            assertEquals(0, guard.trackedHandlerCount(), "no leaked handlers after concurrent confirm");
        }

        // 6. Concurrent race where real player confirms BEFORE attacker disconnects -> attacker disconnect is a no-op
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object attackerLogin = new Object();
            Object realLogin = new Object();

            guard.beginProvisionalClaim(attackerLogin, "Charlie");
            guard.beginProvisionalClaim(realLogin, "Charlie");
            assertTrue(guard.confirmVerified("Charlie"), "real player confirms Charlie");
            assertEquals(null, guard.onLoginDisconnect(attackerLogin), "late attacker disconnect must not roll back confirmed claim");
            assertEquals(0, guard.trackedHandlerCount(), "no leaked handlers");
        }

        // 7. Concurrent race where BOTH fail -> rolls back only when last connection disconnects
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object conn1 = new Object();
            Object conn2 = new Object();
            guard.beginProvisionalClaim(conn1, "Bob");
            guard.beginProvisionalClaim(conn2, "Bob");
            assertEquals(null, guard.onLoginDisconnect(conn1), "first failure does not roll back yet");
            assertEquals("Bob", guard.onLoginDisconnect(conn2), "last failure triggers rollback");
            assertEquals(0, guard.trackedHandlerCount(), "no leaked handlers");
        }

        // 8. Exception before RETURN leaves preHello -> login disconnect cleans it without rolling back
        {
            PremiumClaimGuard guard = new PremiumClaimGuard();
            Object brokenConn = new Object();
            guard.recordPreHello(brokenConn, "Broken", true);
            assertEquals(null, guard.onLoginDisconnect(brokenConn), "unbegun preHello must not roll back");
            assertEquals(0, guard.trackedHandlerCount(), "preHello cleaned up on disconnect");
        }

        System.out.println("ALL PremiumClaimGuardTest ASSERTIONS PASSED!");
    }
}
