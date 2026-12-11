package dev.mccextensions.api.rule;

public interface RuleRegistry {
    <T> RuleHandle<T> register(RuleDefinition<T> definition);
    boolean hasRule(String ruleName);
    String getValue(String ruleName);
}
