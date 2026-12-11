package dev.mccextensions.api.command;

import java.util.UUID;

public interface CommandSender {
    String name();
    boolean isPlayer();
    UUID playerUuid();
    boolean hasPermission(int opLevel, String commandName);
    void sendMessage(TextComponent message);
    default void sendMessage(String text) {
        sendMessage(TextComponent.plain(text));
    }
}
