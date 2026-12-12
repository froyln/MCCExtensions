package dev.mccextensions.api.adapter;

import dev.mccextensions.api.ApiVersion;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

public interface ServerAdapter {
    String id();
    String version();
    String supportedApiVersionRange();

    default void checkApiCompatibility() {
        String range = supportedApiVersionRange();
        if (range == null || range.trim().isEmpty() || !ApiVersion.CURRENT_SEMVER.satisfies(range)) {
            throw new IllegalStateException("Adapter " + id() + " requires API " + range
                    + ", current API is " + ApiVersion.CURRENT);
        }
    }

    Set<String> supportedCapabilities(AdapterConfig config);
    MatchResult inspectJar(Path serverJar);
    List<ClassPatch> createPatches(AdapterConfig config);
    ServerBridge createRuntimeBridge(Object serverInstance, AdapterConfig config);
}
