package dev.mccextensions.api;

public interface ServerContext {
    String serverModName();
    String minecraftVersion();
    String adapterId();
    int onlinePlayerCount();
}
