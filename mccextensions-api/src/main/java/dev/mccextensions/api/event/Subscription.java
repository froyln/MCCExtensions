package dev.mccextensions.api.event;

@FunctionalInterface
public interface Subscription {
    void unsubscribe();
}
