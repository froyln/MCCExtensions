package dev.mccextensions.api.adapter;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

public interface ServerAdapter {
    String id();
    String version();
    String supportedApiVersionRange();
    Set<String> supportedCapabilities(AdapterConfig config);
    MatchResult inspectJar(Path serverJar);
    List<ClassPatch> createPatches(AdapterConfig config);
    ServerBridge createRuntimeBridge(Object serverInstance, AdapterConfig config);
}
