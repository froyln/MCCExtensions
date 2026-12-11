package dev.mccextensions.testkit;

import dev.mccextensions.api.command.CommandSender;
import dev.mccextensions.api.command.TextComponent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class TestCommandSender implements CommandSender {
    private final String name;
    private final boolean player;
    private final UUID uuid;
    private final int opLevel;
    private final List<TextComponent> messages = new ArrayList<>();

    public TestCommandSender(String name, boolean player, int opLevel) {
        this.name = name;
        this.player = player;
        this.uuid = player ? UUID.nameUUIDFromBytes(name.getBytes()) : null;
        this.opLevel = opLevel;
    }

    public static TestCommandSender console() {
        return new TestCommandSender("Server", false, 4);
    }

    public static TestCommandSender player(String name, int opLevel) {
        return new TestCommandSender(name, true, opLevel);
    }

    @Override public String name() { return name; }
    @Override public boolean isPlayer() { return player; }
    @Override public UUID playerUuid() { return uuid; }
    @Override public boolean hasPermission(int requiredOpLevel, String commandName) { return opLevel >= requiredOpLevel; }

    @Override
    public void sendMessage(TextComponent message) {
        messages.add(message);
    }

    public List<TextComponent> messages() {
        return Collections.unmodifiableList(messages);
    }

    public List<String> plainMessages() {
        List<String> out = new ArrayList<>();
        for (TextComponent tc : messages) {
            out.add(tc.toPlainText());
        }
        return out;
    }

    public void clearMessages() {
        messages.clear();
    }
}
