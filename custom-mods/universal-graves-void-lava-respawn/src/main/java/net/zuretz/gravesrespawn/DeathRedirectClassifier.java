package net.zuretz.gravesrespawn;

/**
 * Pure-Java classifier deciding whether a player's death must redirect their Universal Graves
 * gravestone away from an unrecoverable death location (void / out-of-world or lava) to their
 * respawn point (bed, respawn anchor, or world spawn).
 */
public final class DeathRedirectClassifier {
    public enum RedirectReason {
        NONE(""),
        VOID("虚空/掉出世界"),
        LAVA("岩浆");

        private final String labelZh;

        RedirectReason(String labelZh) {
            this.labelZh = labelZh;
        }

        public String labelZh() {
            return this.labelZh;
        }
    }

    private DeathRedirectClassifier() {}

    public static RedirectReason classify(
            boolean fellOutOfWorldDamage,
            double playerY,
            int blockY,
            int worldMinY,
            boolean lavaDamage,
            boolean fireDamage,
            boolean playerInLava,
            boolean blockAtPosIsLava,
            boolean blockBelowIsLava
    ) {
        if (fellOutOfWorldDamage || playerY < (double) worldMinY || blockY < worldMinY) {
            return RedirectReason.VOID;
        }
        if (lavaDamage || playerInLava || blockAtPosIsLava || (fireDamage && blockBelowIsLava)) {
            return RedirectReason.LAVA;
        }
        return RedirectReason.NONE;
    }
}
