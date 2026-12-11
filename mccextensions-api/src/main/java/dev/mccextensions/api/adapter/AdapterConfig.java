package dev.mccextensions.api.adapter;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class AdapterConfig {
    private final Path serverJar;
    private final Path serverDir;
    private final boolean verifyBytecode;
    private final boolean syncExtensionRulesToClient;
    private final boolean managedByExternalSupervisor;
    private final Map<String, String> featureFlags;

    public AdapterConfig(Path serverJar, Path serverDir, boolean verifyBytecode,
                         boolean syncExtensionRulesToClient, boolean managedByExternalSupervisor,
                         Map<String, String> featureFlags) {
        this.serverJar = serverJar;
        this.serverDir = serverDir;
        this.verifyBytecode = verifyBytecode;
        this.syncExtensionRulesToClient = syncExtensionRulesToClient;
        this.managedByExternalSupervisor = managedByExternalSupervisor;
        this.featureFlags = featureFlags == null ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(featureFlags));
    }

    public Path serverJar() { return serverJar; }
    public Path serverDir() { return serverDir; }
    public boolean verifyBytecode() { return verifyBytecode; }
    public boolean syncExtensionRulesToClient() { return syncExtensionRulesToClient; }
    public boolean managedByExternalSupervisor() { return managedByExternalSupervisor; }
    public Map<String, String> featureFlags() { return featureFlags; }

    public String featureFlag(String key, String defaultValue) {
        String val = featureFlags.get(key);
        return val == null ? defaultValue : val;
    }
}
