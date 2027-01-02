package com.mapsyncer.client;

public final class ClientSyncSession {
    private static final ClientSyncSession INSTANCE = new ClientSyncSession();
    private volatile String serverName = "";

    private ClientSyncSession() {}

    public static ClientSyncSession get() {
        return INSTANCE;
    }

    public String getServerName() {
        return serverName;
    }

    public void setServerName(String serverName) {
        this.serverName = serverName;
    }
}
