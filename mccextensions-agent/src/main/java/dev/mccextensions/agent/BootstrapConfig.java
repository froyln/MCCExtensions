package dev.mccextensions.agent;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

public final class BootstrapConfig {
    private final Path homeDir;
    private final Path serverDir;
    private final Path serverJar;
    private final Path apiJar;
    private final Path runtimeJar;
    private final Path adapterJar;
    private final String adapterId;
    final String providerClass;
    private final Path extensionsDir;
    private final Path configDir;
    private final String failurePolicy;
    private final boolean strictVerification;
    private final boolean verifyBytecode;
    private final boolean syncExtensionRulesToClient;
    private final boolean managedByExternalSupervisor;
    private final boolean allowUnsafeServerInternals;
    private final int controlPort;
    private final String controlToken;
    private final Map<String, String> featureFlags;

    private BootstrapConfig(Properties p) {
        this.homeDir = Paths.get(req(p, "homeDir"));
        this.serverDir = Paths.get(req(p, "serverDir"));
        this.serverJar = Paths.get(req(p, "serverJar"));
        this.apiJar = Paths.get(req(p, "apiJar"));
        this.runtimeJar = Paths.get(req(p, "runtimeJar"));
        this.adapterJar = Paths.get(req(p, "adapterJar"));
        this.adapterId = req(p, "adapterId");
        this.providerClass = req(p, "providerClass");
        this.extensionsDir = Paths.get(req(p, "extensionsDir"));
        this.configDir = Paths.get(req(p, "configDir"));
        this.failurePolicy = p.getProperty("failurePolicy", "fail-fast");
        this.strictVerification = Boolean.parseBoolean(p.getProperty("strictVerification", "true"));
        this.verifyBytecode = Boolean.parseBoolean(p.getProperty("verifyBytecode", "false"));
        this.syncExtensionRulesToClient = Boolean.parseBoolean(p.getProperty("syncExtensionRulesToClient", "true"));
        this.managedByExternalSupervisor = Boolean.parseBoolean(p.getProperty("managedByExternalSupervisor", "false"));
        this.allowUnsafeServerInternals = Boolean.parseBoolean(p.getProperty("allowUnsafeServerInternals", "false"));
        this.controlPort = Integer.parseInt(p.getProperty("controlPort", "0"));
        this.controlToken = p.getProperty("controlToken", "");
        this.featureFlags = new LinkedHashMap<>();
        for (String key : p.stringPropertyNames()) {
            if (key.startsWith("feature.")) {
                this.featureFlags.put(key.substring("feature.".length()), p.getProperty(key));
            }
        }
    }

    public static BootstrapConfig load(Path file) throws IOException {
        Properties props = new Properties();
        try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        return new BootstrapConfig(props);
    }

    private static String req(Properties p, String key) {
        String v = p.getProperty(key);
        if (v == null || v.trim().isEmpty()) {
            throw new IllegalArgumentException("Missing required bootstrap property: " + key);
        }
        return v.trim();
    }

    public Path homeDir() { return homeDir; }
    public Path serverDir() { return serverDir; }
    public Path serverJar() { return serverJar; }
    public Path apiJar() { return apiJar; }
    public Path runtimeJar() { return runtimeJar; }
    public Path adapterJar() { return adapterJar; }
    public String adapterId() { return adapterId; }
    public Path extensionsDir() { return extensionsDir; }
    public Path configDir() { return configDir; }
    public String failurePolicy() { return failurePolicy; }
    public boolean strictVerification() { return strictVerification; }
    public boolean verifyBytecode() { return verifyBytecode; }
    public boolean syncExtensionRulesToClient() { return syncExtensionRulesToClient; }
    public boolean managedByExternalSupervisor() { return managedByExternalSupervisor; }
    public boolean allowUnsafeServerInternals() { return allowUnsafeServerInternals; }
    public int controlPort() { return controlPort; }
    public String controlToken() { return controlToken; }
    public Map<String, String> featureFlags() { return featureFlags; }
}
