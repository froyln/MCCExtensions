package dev.mccextensions.api.event;

public interface EventBus {
    <T> Subscription subscribe(Class<T> eventType, EventListener<T> listener);
}
