package xyz.nikitacartes.easyauth.interfaces;

import xyz.nikitacartes.easyauth.storage.PlayerEntryV1;

public interface PlayerAuth {
    void easyAuth$setAuthenticated(boolean authenticated);
    boolean easyAuth$isAuthenticated();
    boolean easyAuth$canSkipAuth();
    void easyAuth$canSkipAuth(boolean canSkipAuth);
    boolean easyAuth$isUsingMojangAccount();
    String easyAuth$getIpAddress();
    PlayerEntryV1 easyAuth$getPlayerEntryV1();
}
