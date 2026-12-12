package dev.mccextensions.runtime;

import dev.mccextensions.api.event.EventBus;
import dev.mccextensions.api.event.EventListener;
import dev.mccextensions.api.event.Subscription;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class RuntimeEventBus implements EventBus {
    private final Map<Class<?>, List<EventListener<?>>> listeners = new ConcurrentHashMap<>();

    @Override
    public <T> Subscription subscribe(Class<T> eventType, EventListener<T> listener) {
        List<EventListener<?>> list = listeners.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<EventListener<?>>());
        EventListener<T> registration = listener::onEvent;
        list.add(registration);
        return () -> list.remove(registration);
    }

    @SuppressWarnings("unchecked")
    public <T> void post(T event) {
        if (event == null) return;
        List<EventListener<?>> list = listeners.get(event.getClass());
        if (list == null || list.isEmpty()) return;
        for (EventListener<?> listener : list) {
            try {
                ((EventListener<T>) listener).onEvent(event);
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] Event listener failed for " + event.getClass().getSimpleName() + ": " + t);
                t.printStackTrace(System.err);
            }
        }
    }
}
