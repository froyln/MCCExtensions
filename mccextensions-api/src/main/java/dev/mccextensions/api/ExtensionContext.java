package dev.mccextensions.api;

import dev.mccextensions.api.capability.CapabilityRegistry;
import dev.mccextensions.api.command.CommandRegistry;
import dev.mccextensions.api.event.EventBus;
import dev.mccextensions.api.rule.RuleRegistry;
import dev.mccextensions.api.service.LifecycleService;
import dev.mccextensions.api.service.MessageService;
import dev.mccextensions.api.service.Scheduler;
import dev.mccextensions.api.service.ServerExecutor;
import dev.mccextensions.api.service.WorldSaveService;

import java.nio.file.Path;
import java.util.logging.Logger;

public interface ExtensionContext {
    ExtensionMetadata metadata();
    Path configDirectory();
    Path dataDirectory();
    Logger logger();
    RuleRegistry rules();
    CommandRegistry commands();
    EventBus events();
    Scheduler scheduler();
    ServerExecutor server();
    MessageService messages();
    WorldSaveService worldSave();
    LifecycleService lifecycle();
    CapabilityRegistry capabilities();
}
