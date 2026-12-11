package dev.mccextensions.api;

public final class ApiVersion {
    public static final String CURRENT = "1.0.0";
    public static final SemVer CURRENT_SEMVER = SemVer.parse(CURRENT);

    private ApiVersion() {}
}
