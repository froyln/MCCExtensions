package dev.mccextensions.api.event;

public final class WorldSaveEvent {
    private final boolean silent;

    public WorldSaveEvent(boolean silent) {
        this.silent = silent;
    }

    public boolean isSilent() { return silent; }
}
