package xyz.nikitacartes.easyauth.interfaces;

public interface PlayerAuth {
    void easyAuth$setAuthenticated(boolean authenticated);
    boolean easyAuth$isAuthenticated();
    boolean easyAuth$canSkipAuth();
    void easyAuth$canSkipAuth(boolean canSkipAuth);
    String easyAuth$getIpAddress();
}
