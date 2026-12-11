package dev.mccextensions.api.event;

public final class ServerBroadcastEvent {
    private final String plainText;
    private final boolean systemMessage;
    private final String originTag;

    public ServerBroadcastEvent(String plainText, boolean systemMessage, String originTag) {
        this.plainText = plainText;
        this.systemMessage = systemMessage;
        this.originTag = originTag;
    }

    public String plainText() { return plainText; }
    public boolean isSystemMessage() { return systemMessage; }
    public String originTag() { return originTag; }
}
