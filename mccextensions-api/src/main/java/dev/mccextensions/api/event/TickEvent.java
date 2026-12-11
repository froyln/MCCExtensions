package dev.mccextensions.api.event;

public final class TickEvent {
    public enum Phase { START, END }

    private final int tickCounter;
    private final Phase phase;

    public TickEvent(int tickCounter, Phase phase) {
        this.tickCounter = tickCounter;
        this.phase = phase;
    }

    public int tickCounter() { return tickCounter; }
    public Phase phase() { return phase; }
}
