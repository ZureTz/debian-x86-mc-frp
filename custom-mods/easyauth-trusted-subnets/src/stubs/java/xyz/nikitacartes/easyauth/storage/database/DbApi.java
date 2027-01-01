package xyz.nikitacartes.easyauth.storage.database;

import xyz.nikitacartes.easyauth.storage.PlayerEntryV1;

public interface DbApi {
    PlayerEntryV1 getUserData(String username);
    boolean updateUserData(PlayerEntryV1 data);
}
