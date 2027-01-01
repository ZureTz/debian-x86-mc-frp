package xyz.nikitacartes.easyauth.storage;

public class PlayerEntryV1 {
    public String username;
    public String password;
    public OnlineAccount onlineAccount;

    public void update() {
        throw new AssertionError("compile-time stub");
    }

    public enum OnlineAccount {
        TRUE,
        FALSE,
        UNKNOWN
    }
}
