package dev.mccextensions.api.event;

import java.util.UUID;

public final class PlayerJoinEvent {
    private final String playerName;
    private final UUID playerUuid;

    public PlayerJoinEvent(String playerName, UUID playerUuid) {
        this.playerName = playerName;
        this.playerUuid = playerUuid;
    }

    public String playerName() { return playerName; }
    public UUID playerUuid() { return playerUuid; }
}
