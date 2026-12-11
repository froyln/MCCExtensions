package dev.mccextensions.api.event;

import java.util.UUID;

public final class PlayerChatEvent {
    private final String playerName;
    private final UUID playerUuid;
    private final String message;

    public PlayerChatEvent(String playerName, UUID playerUuid, String message) {
        this.playerName = playerName;
        this.playerUuid = playerUuid;
        this.message = message;
    }

    public String playerName() { return playerName; }
    public UUID playerUuid() { return playerUuid; }
    public String message() { return message; }
}
