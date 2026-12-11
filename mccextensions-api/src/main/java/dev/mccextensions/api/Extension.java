package dev.mccextensions.api;

public interface Extension {
    void onInitialize(ExtensionContext context) throws Exception;

    default void onRulesApplied(RuleSnapshot snapshot) {}

    default void onServerLoaded(ServerContext context) {}

    default void onWorldsLoaded(WorldContext context) {}

    default void onShutdown(ShutdownContext context) {}
}
