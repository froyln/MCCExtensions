package dev.mccextensions.api.rule;

public interface RuleChangeContext {
    String ruleName();
    String rawValue();
    boolean fromConfig();
}
