package net.zuretz.easyauthtrusted;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Guards EasyAuth's automatic Mojang online-account claiming against premature lockouts.
 *
 * <p>EasyAuth's {@code ServerLoginPacketListenerImplMixin#checkPremium} marks an unclaimed
 * ({@code UNKNOWN}) username as {@code OnlineAccount.TRUE} during {@code handleHello} as soon as
 * the client advertises a UUID matching Mojang's API, <em>before</em> Mojang session verification
 * ({@code hasJoined}) or the server whitelist check ({@code PlayerList#canPlayerLogin}) succeeds.
 *
 * <p>This tracker records every provisional {@code UNKNOWN -> TRUE} transition per login connection:
 * <ul>
 *   <li>If a login connection disconnects before entering CONFIGURATION (failed {@code hasJoined}
 *       from a spoofed UUID, rejected by whitelist/banlist, or network abort), and no other
 *       provisional login attempt for the same username is still in flight, the tracker signals
 *       that {@code OnlineAccount.TRUE} must be rolled back to {@code UNKNOWN}.</li>
 *   <li>Once any connection for that username passes Mojang {@code hasJoined} + whitelist and
 *       reaches {@code BEFORE_CONFIGURE} (or {@code PLAY JOIN}), the Mojang claim is permanently
 *       confirmed and all pending rollback tracking for that username is cleared.</li>
 * </ul>
 */
public final class PremiumClaimGuard {
    public static final class PreHello {
        public final String username;
        public final boolean wasUnclaimed;

        PreHello(String username, boolean wasUnclaimed) {
            this.username = username;
            this.wasUnclaimed = wasUnclaimed;
        }
    }

    private static final class PendingState {
        final String rawUsername;
        int activeCount;

        PendingState(String rawUsername) {
            this.rawUsername = rawUsername;
            this.activeCount = 0;
        }
    }

    private final Map<Object, PreHello> preHelloByLogin = new IdentityHashMap<>();
    private final Map<Object, String> loginHandlerToKey = new IdentityHashMap<>();
    private final Map<String, PendingState> pendingByKey = new HashMap<>();

    private static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    public synchronized void recordPreHello(Object loginHandler, String username, boolean wasUnclaimed) {
        if (loginHandler == null || username == null || username.isEmpty()) {
            return;
        }
        preHelloByLogin.put(loginHandler, new PreHello(username, wasUnclaimed));
    }

    public synchronized PreHello consumePreHello(Object loginHandler) {
        if (loginHandler == null) {
            return null;
        }
        return preHelloByLogin.remove(loginHandler);
    }

    public synchronized boolean hasPendingProvisional(String username) {
        if (username == null || username.isEmpty()) {
            return false;
        }
        PendingState state = pendingByKey.get(normalize(username));
        return state != null && state.activeCount > 0;
    }

    public synchronized void beginProvisionalClaim(Object loginHandler, String username) {
        if (loginHandler == null || username == null || username.isEmpty()) {
            return;
        }
        String key = normalize(username);
        if (loginHandlerToKey.containsKey(loginHandler)) {
            return;
        }
        PendingState state = pendingByKey.computeIfAbsent(key, k -> new PendingState(username));
        state.activeCount++;
        loginHandlerToKey.put(loginHandler, key);
    }

    /**
     * Called when a connection disconnects during the LOGIN phase (before entering CONFIGURATION).
     *
     * @return the original username to roll back to {@code UNKNOWN} if this was the last active
     *         provisional login attempt for that username; {@code null} otherwise.
     */
    public synchronized String onLoginDisconnect(Object loginHandler) {
        if (loginHandler == null) {
            return null;
        }
        preHelloByLogin.remove(loginHandler);
        String key = loginHandlerToKey.remove(loginHandler);
        if (key == null) {
            return null;
        }
        PendingState state = pendingByKey.get(key);
        if (state == null) {
            return null;
        }
        state.activeCount--;
        if (state.activeCount <= 0) {
            pendingByKey.remove(key);
            purgeHandlersForKey(key);
            return state.rawUsername;
        }
        return null;
    }

    /**
     * Confirms a Mojang-verified, whitelisted player upon entering CONFIGURATION or PLAY.
     *
     * @return {@code true} if a provisional claim was pending and has now been confirmed.
     */
    public synchronized boolean confirmVerified(String username) {
        if (username == null || username.isEmpty()) {
            return false;
        }
        String key = normalize(username);
        PendingState removed = pendingByKey.remove(key);
        purgeHandlersForKey(key);
        return removed != null && removed.activeCount > 0;
    }

    /**
     * Clears any stale tracking when a player enters PLAY via offline mode without altering
     * EasyAuth's stored {@code onlineAccount} state.
     */
    public synchronized void clearTrackingForOfflineJoin(String username) {
        if (username == null || username.isEmpty()) {
            return;
        }
        String key = normalize(username);
        pendingByKey.remove(key);
        purgeHandlersForKey(key);
    }

    synchronized int trackedHandlerCount() {
        return preHelloByLogin.size() + loginHandlerToKey.size();
    }

    private void purgeHandlersForKey(String key) {
        List<Object> dropLogin = new ArrayList<>();
        for (Map.Entry<Object, String> e : loginHandlerToKey.entrySet()) {
            if (key.equals(e.getValue())) {
                dropLogin.add(e.getKey());
            }
        }
        for (Object h : dropLogin) {
            loginHandlerToKey.remove(h);
        }
    }
}
