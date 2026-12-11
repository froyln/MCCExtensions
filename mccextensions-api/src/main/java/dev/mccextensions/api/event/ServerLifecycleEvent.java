package dev.mccextensions.api.event;

public final class ServerLifecycleEvent {
    public enum Stage { SERVER_LOADED, WORLDS_LOADED, SHUTTING_DOWN }

    private final Stage stage;

    public ServerLifecycleEvent(Stage stage) {
        this.stage = stage;
    }

    public Stage stage() { return stage; }
}
