package dev.mccextensions.launcher;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LauncherConfig {
    public int schemaVersion = 1;

    // server
    public String serverDirectory = "../server";
    public String serverJar = "Kisde-Carpet-1.12.2.jar";
    public List<String> serverArgs = new ArrayList<>(Collections.singletonList("nogui"));

    // jvm
    public String javaExecutable = "auto";
    public String minMemory = "2G";
    public String maxMemory = "4G";
    public List<String> extraJvmArgs = new ArrayList<>();

    // adapter
    public String adapterId = "auto";
    public boolean strictVerification = true;
    public boolean verifyBytecode = false;
    public boolean syncExtensionRulesToClient = true;

    // extensions
    public String extensionsDirectory = "extensions";
    public String configDirectory = "config";
    public String failurePolicy = "fail-fast";
    public boolean allowUnsafeServerInternals = false;

    // features
    public Map<String, String> builtInFeatures = new LinkedHashMap<>();

    // lifecycle
    public String managedMode = "auto";
    public int gracefulShutdownTimeoutSeconds = 30;
    public int forceKillGraceSeconds = 10;
    public boolean stdinEofStopsServer = true;
    public boolean passthroughLogs = true;
    public boolean stagedRestoreEnabled = true;

    // catalogue
    public List<String> catalogueUrls = new ArrayList<>();

    public LauncherConfig() {
        builtInFeatures.put("rng", "enabled");
        catalogueUrls.add("https://raw.githubusercontent.com/froyln/MCCExtensions-Catalogue/main/catalogue.json");
    }

    @SuppressWarnings("unchecked")
    public static LauncherConfig load(Path configFile) throws IOException {
        LauncherConfig cfg = new LauncherConfig();
        if (!Files.isRegularFile(configFile)) {
            return cfg;
        }
        Yaml yaml = new Yaml();
        Map<String, Object> root;
        try (InputStream is = Files.newInputStream(configFile)) {
            root = yaml.load(is);
        }
        if (root == null) return cfg;

        cfg.schemaVersion = intVal(root.get("schemaVersion"), 1);

        Map<String, Object> server = mapVal(root.get("server"));
        if (server != null) {
            cfg.serverDirectory = strVal(server.get("directory"), cfg.serverDirectory);
            cfg.serverJar = strVal(server.get("jar"), cfg.serverJar);
            List<String> args = listVal(server.get("args"));
            if (args != null) cfg.serverArgs = args;
        }

        Map<String, Object> jvm = mapVal(root.get("jvm"));
        if (jvm != null) {
            cfg.javaExecutable = strVal(jvm.get("javaExecutable"), cfg.javaExecutable);
            cfg.minMemory = strVal(jvm.get("minMemory"), cfg.minMemory);
            cfg.maxMemory = strVal(jvm.get("maxMemory"), cfg.maxMemory);
            List<String> extra = listVal(jvm.get("extraArgs"));
            if (extra != null) cfg.extraJvmArgs = extra;
        }

        Map<String, Object> adapter = mapVal(root.get("adapter"));
        if (adapter != null) {
            cfg.adapterId = strVal(adapter.get("id"), cfg.adapterId);
            cfg.strictVerification = boolVal(adapter.get("strictVerification"), cfg.strictVerification);
            cfg.verifyBytecode = boolVal(adapter.get("verifyBytecode"), cfg.verifyBytecode);
            cfg.syncExtensionRulesToClient = boolVal(adapter.get("syncExtensionRulesToClient"), cfg.syncExtensionRulesToClient);
        }

        Map<String, Object> ext = mapVal(root.get("extensions"));
        if (ext != null) {
            cfg.extensionsDirectory = strVal(ext.get("directory"), cfg.extensionsDirectory);
            cfg.configDirectory = strVal(ext.get("configDirectory"), cfg.configDirectory);
            cfg.failurePolicy = strVal(ext.get("failurePolicy"), cfg.failurePolicy);
            cfg.allowUnsafeServerInternals = boolVal(ext.get("allowUnsafeServerInternals"), cfg.allowUnsafeServerInternals);
        }

        Map<String, Object> features = mapVal(root.get("features"));
        if (features != null) {
            Map<String, Object> builtIn = mapVal(features.get("builtIn"));
            if (builtIn != null) {
                for (Map.Entry<String, Object> e : builtIn.entrySet()) {
                    if (e.getValue() != null) {
                        cfg.builtInFeatures.put(e.getKey(), String.valueOf(e.getValue()));
                    }
                }
            }
        }

        Map<String, Object> lifecycle = mapVal(root.get("lifecycle"));
        if (lifecycle != null) {
            cfg.managedMode = strVal(lifecycle.get("managedMode"), cfg.managedMode);
            cfg.gracefulShutdownTimeoutSeconds = intVal(lifecycle.get("gracefulShutdownTimeoutSeconds"), cfg.gracefulShutdownTimeoutSeconds);
            cfg.forceKillGraceSeconds = intVal(lifecycle.get("forceKillGraceSeconds"), cfg.forceKillGraceSeconds);
            cfg.stdinEofStopsServer = boolVal(lifecycle.get("stdinEofStopsServer"), cfg.stdinEofStopsServer);
            cfg.passthroughLogs = boolVal(lifecycle.get("passthroughLogs"), cfg.passthroughLogs);
            cfg.stagedRestoreEnabled = boolVal(lifecycle.get("stagedRestoreEnabled"), cfg.stagedRestoreEnabled);
        }

        Map<String, Object> catalogue = mapVal(root.get("catalogue"));
        if (catalogue != null) {
            Object sources = catalogue.get("sources");
            if (sources instanceof List) {
                List<String> urls = new ArrayList<>();
                for (Object item : (List<?>) sources) {
                    if (item instanceof Map) {
                        Object u = ((Map<?, ?>) item).get("url");
                        if (u != null) urls.add(String.valueOf(u));
                    } else if (item != null) {
                        urls.add(String.valueOf(item));
                    }
                }
                if (!urls.isEmpty()) cfg.catalogueUrls = urls;
            }
        }
        return cfg;
    }

    public static void writeDefaultConfig(Path file) throws IOException {
        String content = "schemaVersion: 1\n"
                + "server:\n"
                + "  directory: \"../server\"\n"
                + "  jar: \"Kisde-Carpet-1.12.2.jar\"\n"
                + "  args: [\"nogui\"]\n"
                + "jvm:\n"
                + "  javaExecutable: \"auto\"\n"
                + "  minMemory: \"2G\"\n"
                + "  maxMemory: \"4G\"\n"
                + "  extraArgs: []\n"
                + "adapter:\n"
                + "  id: \"auto\"\n"
                + "  strictVerification: true\n"
                + "  verifyBytecode: false\n"
                + "  syncExtensionRulesToClient: true\n"
                + "extensions:\n"
                + "  directory: \"extensions\"\n"
                + "  configDirectory: \"config\"\n"
                + "  failurePolicy: \"fail-fast\"\n"
                + "  allowUnsafeServerInternals: false\n"
                + "features:\n"
                + "  builtIn:\n"
                + "    rng: \"enabled\"\n"
                + "lifecycle:\n"
                + "  managedMode: \"auto\"\n"
                + "  gracefulShutdownTimeoutSeconds: 30\n"
                + "  forceKillGraceSeconds: 10\n"
                + "  stdinEofStopsServer: true\n"
                + "  passthroughLogs: true\n"
                + "  stagedRestoreEnabled: true\n"
                + "catalogue:\n"
                + "  sources:\n"
                + "    - name: \"official\"\n"
                + "      url: \"https://raw.githubusercontent.com/froyln/MCCExtensions-Catalogue/main/catalogue.json\"\n";
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }

    public Path resolveServerDir(Path homeDir) {
        Path p = homeDir.resolve(serverDirectory).normalize().toAbsolutePath();
        return p;
    }

    public Path resolveServerJar(Path homeDir) {
        Path sDir = resolveServerDir(homeDir);
        return sDir.resolve(serverJar).normalize().toAbsolutePath();
    }

    public Path resolveExtensionsDir(Path homeDir) {
        return homeDir.resolve(extensionsDirectory).normalize().toAbsolutePath();
    }

    public Path resolveConfigDir(Path homeDir) {
        return homeDir.resolve(configDirectory).normalize().toAbsolutePath();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapVal(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    private static List<String> listVal(Object o) {
        if (!(o instanceof List)) return null;
        List<String> out = new ArrayList<>();
        for (Object item : (List<?>) o) {
            if (item != null) out.add(String.valueOf(item));
        }
        return out;
    }

    private static String strVal(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static int intVal(Object o, int def) {
        if (o instanceof Number) return ((Number) o).intValue();
        if (o != null) {
            try { return Integer.parseInt(String.valueOf(o)); } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    private static boolean boolVal(Object o, boolean def) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o != null) return Boolean.parseBoolean(String.valueOf(o));
        return def;
    }
}
