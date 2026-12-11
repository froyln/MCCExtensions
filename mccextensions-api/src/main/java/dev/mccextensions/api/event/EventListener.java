package dev.mccextensions.api.event;

@FunctionalInterface
public interface EventListener<T> {
    void onEvent(T event);
}
