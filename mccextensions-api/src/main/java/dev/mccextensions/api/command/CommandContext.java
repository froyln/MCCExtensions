package dev.mccextensions.api.command;

import dev.mccextensions.api.service.MessageService;
import dev.mccextensions.api.service.ServerExecutor;

import java.util.List;

public interface CommandContext {
    CommandSender sender();
    String commandName();
    String[] args();
    boolean isPermittedByRule(String ruleName);
    ServerExecutor server();
    MessageService messages();
    List<String> onlinePlayerNames();
}
