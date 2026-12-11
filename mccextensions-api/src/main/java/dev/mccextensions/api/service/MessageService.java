package dev.mccextensions.api.service;

import dev.mccextensions.api.command.CommandSender;
import dev.mccextensions.api.command.TextComponent;

public interface MessageService {
    void broadcast(TextComponent message);
    void broadcast(TextComponent message, String originTag);
    void send(CommandSender target, TextComponent message);
}
