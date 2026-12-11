package dev.mccextensions.api.rule;

import dev.mccextensions.api.event.Subscription;

public interface RuleHandle<T> {
    String name();
    Class<T> type();
    T get();
    String getAsString();
    T getDefault();
    String getDefaultAsString();
    boolean isDefault();
    Subscription onChange(RuleChangeListener<T> listener);
}
