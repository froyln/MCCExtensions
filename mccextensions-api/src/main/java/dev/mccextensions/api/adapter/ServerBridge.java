package dev.mccextensions.api.adapter;

import dev.mccextensions.api.ServerContext;
import dev.mccextensions.api.WorldContext;
import dev.mccextensions.api.capability.CapabilityRegistry;
import dev.mccextensions.api.command.CommandSpec;
import dev.mccextensions.api.service.LifecycleService;
import dev.mccextensions.api.service.MessageService;
import dev.mccextensions.api.service.ServerExecutor;
import dev.mccextensions.api.service.WorldSaveService;

import java.nio.file.Path;
import java.util.List;

public interface ServerBridge {
    ServerExecutor executor();
    MessageService messages();
    WorldSaveService worldSave();
    LifecycleService lifecycle();
    CapabilityRegistry capabilities();
    ServerContext serverContext();
    WorldContext worldContext();
    Path carpetConfPath();
    Runnable registerCommand(CommandSpec spec);
    void notifyCarpetClientRuleChanged(String ruleName, String value);
    void initiateServerShutdown();
    List<String> onlinePlayerNames();
}
