package net.zuretz.gravesrespawn;

import net.zuretz.gravesrespawn.DeathRedirectClassifier.RedirectReason;

public final class DeathRedirectClassifierTest {
    private static void assertEq(RedirectReason expected, RedirectReason actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + ": expected=" + expected + ", actual=" + actual);
        }
    }

    public static void main(String[] args) {
        // 1. Fell out of world damage (even if Y happened to be >= minY) -> VOID
        assertEq(
                RedirectReason.VOID,
                DeathRedirectClassifier.classify(true, 10.0, 10, -64, false, false, false, false, false),
                "FELL_OUT_OF_WORLD damage must classify as VOID"
        );

        // 2. Bad /tp below world minY (-124 < -64) with any damage type -> VOID
        assertEq(
                RedirectReason.VOID,
                DeathRedirectClassifier.classify(false, -124.0, -124, -64, false, false, false, false, false),
                "Negative Y below Overworld minY (-64) must classify as VOID"
        );

        // 3. End void (minY = 0, player at -0.2) -> VOID
        assertEq(
                RedirectReason.VOID,
                DeathRedirectClassifier.classify(false, -0.2, -1, 0, false, false, false, false, false),
                "Below End minY (0) must classify as VOID"
        );

        // 4. Direct LAVA damage -> LAVA
        assertEq(
                RedirectReason.LAVA,
                DeathRedirectClassifier.classify(false, 31.0, 31, 0, true, false, false, false, false),
                "Direct LAVA damage must classify as LAVA"
        );

        // 5. Player submerged in lava dying to arrow / fall / ON_FIRE -> LAVA
        assertEq(
                RedirectReason.LAVA,
                DeathRedirectClassifier.classify(false, -54.0, -54, -64, false, false, true, false, false),
                "Player in lava dying to other damage must classify as LAVA"
        );

        // 6. Block at death position is lava -> LAVA
        assertEq(
                RedirectReason.LAVA,
                DeathRedirectClassifier.classify(false, 32.0, 32, 0, false, false, false, true, false),
                "Block at death position is lava must classify as LAVA"
        );

        // 7. Burning to death directly on top of lava surface -> LAVA
        assertEq(
                RedirectReason.LAVA,
                DeathRedirectClassifier.classify(false, 33.0, 33, 0, false, true, false, false, true),
                "Fire death directly above lava must classify as LAVA"
        );

        // 8. Normal fire death on netherrack/stone (NOT above lava) -> NONE (keep normal grave on ground!)
        assertEq(
                RedirectReason.NONE,
                DeathRedirectClassifier.classify(false, 64.0, 64, -64, false, true, false, false, false),
                "Normal fire death on solid non-lava ground must NOT redirect"
        );

        // 9. Normal combat / fall / drowning death inside world bounds -> NONE
        assertEq(
                RedirectReason.NONE,
                DeathRedirectClassifier.classify(false, -64.0, -64, -64, false, false, false, false, false),
                "Normal death at bedrock y=-64 without lava/void must NOT redirect"
        );

        System.out.println("ALL DeathRedirectClassifierTest ASSERTIONS PASSED!");
    }
}
