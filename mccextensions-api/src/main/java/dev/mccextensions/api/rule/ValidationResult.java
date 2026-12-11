package dev.mccextensions.api.rule;

public final class ValidationResult {
    private static final ValidationResult ACCEPTED = new ValidationResult(true, null);

    private final boolean valid;
    private final String reason;

    private ValidationResult(boolean valid, String reason) {
        this.valid = valid;
        this.reason = reason;
    }

    public static ValidationResult accept() {
        return ACCEPTED;
    }

    public static ValidationResult reject(String reason) {
        return new ValidationResult(false, reason == null ? "Invalid value" : reason);
    }

    public boolean isValid() { return valid; }
    public String reason() { return reason; }
}
