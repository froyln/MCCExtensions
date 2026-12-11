package dev.mccextensions.api.rule;

@FunctionalInterface
public interface RuleChangeListener<T> {
    void onChanged(RuleChangeContext context, T oldValue, T newValue);
}
