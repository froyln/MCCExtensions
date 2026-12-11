package dev.mccextensions.api.rule;

@FunctionalInterface
public interface RuleValidator<T> {
    ValidationResult validate(RuleChangeContext context, T candidateValue);
}
