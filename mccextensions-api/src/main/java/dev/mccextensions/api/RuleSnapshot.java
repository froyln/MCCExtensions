package dev.mccextensions.api;

import java.util.Map;

public interface RuleSnapshot {
    String get(String ruleName);
    Map<String, String> allValues();
}
