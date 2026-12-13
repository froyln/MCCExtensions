package dev.mccextensions.launcher;

import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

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
    public String serverJar = "server.jar";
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

    @SuppressWarnings("unchecked")
    public static LauncherConfig load(Path configFile) throws IOException {
        LauncherConfig cfg = new LauncherConfig();
        if (Files.notExists(configFile, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return cfg;
        }
        if (!Files.isRegularFile(configFile)) {
            throw new IOException("Configuration path must be a regular file: " + configFile);
        }
        org.yaml.snakeyaml.LoaderOptions options = new org.yaml.snakeyaml.LoaderOptions();
        options.setAllowDuplicateKeys(false);
        SafeConstructor constructor = new SafeConstructor(options) {
            @Override
            protected void constructMapping2ndStep(org.yaml.snakeyaml.nodes.MappingNode node,
                                                   Map<Object, Object> mapping) {
                for (org.yaml.snakeyaml.nodes.NodeTuple pair : node.getValue()) {
                    Node value = pair.getValueNode();
                    if (value instanceof ScalarNode && !Tag.NULL.equals(value.getTag())
                            && pair.getKeyNode() instanceof ScalarNode) {
                        String key = ((ScalarNode) pair.getKeyNode()).getValue();
                        if (java.util.Arrays.asList("directory", "jar", "configDirectory", "javaExecutable",
                                "minMemory", "maxMemory", "id").contains(key)) value.setTag(Tag.STR);
                    }
                }
                super.constructMapping2ndStep(node, mapping);
            }

            @Override
            protected void constructSequenceStep2(SequenceNode node, java.util.Collection<Object> values) {
                for (Node item : node.getValue()) {
                    if (item instanceof ScalarNode && !Tag.NULL.equals(item.getTag())) {
                        values.add(constructScalar((ScalarNode) item));
                    } else {
                        values.add(constructObject(item));
                    }
                }
            }
        };
        Yaml yaml = new Yaml(constructor);
        Map<String, Object> root;
        try (InputStream is = Files.newInputStream(configFile)) {
            root = yaml.load(is);
        }
        if (root == null) return cfg;

        checkKeys(root, "", "schemaVersion", "server", "jvm", "adapter", "extensions", "features", "lifecycle");
        cfg.schemaVersion = intVal(root, "schemaVersion", 1);

        Map<String, Object> server = mapVal(root, "server");
        if (server != null) {
            checkKeys(server, "server.", "directory", "jar", "args");
            cfg.serverDirectory = strVal(server, "directory", cfg.serverDirectory);
            cfg.serverJar = strVal(server, "jar", cfg.serverJar);
            List<String> args = listVal(server, "args");
            if (args != null) cfg.serverArgs = args;
        }

        Map<String, Object> jvm = mapVal(root, "jvm");
        if (jvm != null) {
            checkKeys(jvm, "jvm.", "javaExecutable", "minMemory", "maxMemory", "extraArgs");
            cfg.javaExecutable = strVal(jvm, "javaExecutable", cfg.javaExecutable);
            cfg.minMemory = strVal(jvm, "minMemory", cfg.minMemory);
            cfg.maxMemory = strVal(jvm, "maxMemory", cfg.maxMemory);
            List<String> extra = listVal(jvm, "extraArgs");
            if (extra != null) cfg.extraJvmArgs = extra;
        }

        Map<String, Object> adapter = mapVal(root, "adapter");
        if (adapter != null) {
            checkKeys(adapter, "adapter.", "id",
                    "strictVerification", "verifyBytecode", "syncExtensionRulesToClient");
            cfg.adapterId = strVal(adapter, "id", cfg.adapterId);
            cfg.strictVerification = boolVal(adapter, "strictVerification", cfg.strictVerification);
            cfg.verifyBytecode = boolVal(adapter, "verifyBytecode", cfg.verifyBytecode);
            cfg.syncExtensionRulesToClient = boolVal(adapter, "syncExtensionRulesToClient", cfg.syncExtensionRulesToClient);
        }

        Map<String, Object> ext = mapVal(root, "extensions");
        if (ext != null) {
            checkKeys(ext, "extensions.", "directory",
                    "configDirectory", "failurePolicy", "allowUnsafeServerInternals");
            cfg.extensionsDirectory = strVal(ext, "directory", cfg.extensionsDirectory);
            cfg.configDirectory = strVal(ext, "configDirectory", cfg.configDirectory);
            cfg.failurePolicy = strVal(ext, "failurePolicy", cfg.failurePolicy);
            cfg.allowUnsafeServerInternals = boolVal(ext, "allowUnsafeServerInternals", cfg.allowUnsafeServerInternals);
        }

        Map<String, Object> features = mapVal(root, "features");
        if (features != null) {
            checkKeys(features, "features.", "builtIn");
            Map<String, Object> builtIn = mapVal(features, "builtIn");
            if (builtIn != null) {
                for (Map.Entry<String, Object> e : builtIn.entrySet()) {
                    cfg.builtInFeatures.put(e.getKey(), strVal(builtIn, e.getKey(), null));
                }
            }
        }

        Map<String, Object> lifecycle = mapVal(root, "lifecycle");
        if (lifecycle != null) {
            checkKeys(lifecycle, "lifecycle.", "managedMode",
                    "gracefulShutdownTimeoutSeconds", "forceKillGraceSeconds", "stdinEofStopsServer", "passthroughLogs", "stagedRestoreEnabled");
            cfg.managedMode = strVal(lifecycle, "managedMode", cfg.managedMode);
            cfg.gracefulShutdownTimeoutSeconds = intVal(lifecycle, "gracefulShutdownTimeoutSeconds", cfg.gracefulShutdownTimeoutSeconds);
            cfg.forceKillGraceSeconds = intVal(lifecycle, "forceKillGraceSeconds", cfg.forceKillGraceSeconds);
            cfg.stdinEofStopsServer = boolVal(lifecycle, "stdinEofStopsServer", cfg.stdinEofStopsServer);
            cfg.passthroughLogs = boolVal(lifecycle, "passthroughLogs", cfg.passthroughLogs);
            cfg.stagedRestoreEnabled = boolVal(lifecycle, "stagedRestoreEnabled", cfg.stagedRestoreEnabled);
        }
        if (cfg.schemaVersion != 1) throw new IllegalArgumentException("Unsupported schemaVersion: " + cfg.schemaVersion);
        requireChoice("extensions.failurePolicy", cfg.failurePolicy, "fail-fast", "isolate-optional");
        requireChoice("lifecycle.managedMode", cfg.managedMode, "auto", "standalone", "external-supervisor");
        return cfg;
    }

    private static void checkKeys(Map<String, Object> section, String prefix, String... names) {
        List<String> allowed = java.util.Arrays.asList(names);
        for (Object key : section.keySet()) {
            if (!allowed.contains(key)) throw new IllegalArgumentException("Unknown setting: " + prefix + key);
        }
    }

    private static void requireChoice(String key, String value, String... choices) {
        for (String choice : choices) if (choice.equalsIgnoreCase(value)) return;
        throw new IllegalArgumentException(key + " must be one of " + java.util.Arrays.toString(choices));
    }

    public static void writeDefaultConfig(Path file) throws IOException {
        String content = "schemaVersion: 1\n"
                + "server:\n"
                + "  directory: \"../server\"\n"
                + "  jar: \"server.jar\"\n"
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
                + "lifecycle:\n"
                + "  managedMode: \"auto\"\n"
                + "  gracefulShutdownTimeoutSeconds: 30\n"
                + "  forceKillGraceSeconds: 10\n"
                + "  stdinEofStopsServer: true\n"
                + "  passthroughLogs: true\n"
                + "  stagedRestoreEnabled: true\n";
        Files.createDirectories(file.toAbsolutePath().getParent());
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
    private static Map<String, Object> mapVal(Map<String, Object> parent, String key) {
        if (!parent.containsKey(key)) return null;
        Object o = parent.get(key);
        if (!(o instanceof Map)) throw new IllegalArgumentException(key + " requires a mapping");
        return (Map<String, Object>) o;
    }

    private static List<String> listVal(Map<String, Object> parent, String key) {
        if (!parent.containsKey(key)) return null;
        Object o = parent.get(key);
        if (!(o instanceof List)) throw new IllegalArgumentException(key + " requires a list");
        List<String> out = new ArrayList<>();
        for (Object item : (List<?>) o) {
            if (!(item instanceof String || item instanceof Number || item instanceof Boolean)) {
                throw new IllegalArgumentException(key + "[" + out.size() + "] requires a scalar argument");
            }
            out.add(String.valueOf(item));
        }
        return out;
    }

    private static String strVal(Map<String, Object> section, String key, String def) {
        if (!section.containsKey(key)) return def;
        Object value = section.get(key);
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        throw new IllegalArgumentException(key + " requires a scalar value");
    }

    private static int intVal(Map<String, Object> section, String key, int def) {
        if (!section.containsKey(key)) return def;
        try {
            int value = Integer.parseInt(String.valueOf(section.get(key)));
            if (value >= 0) return value;
        } catch (NumberFormatException ignored) {}
        throw new IllegalArgumentException(key + " requires a nonnegative integer");
    }

    private static boolean boolVal(Map<String, Object> section, String key, boolean def) {
        if (!section.containsKey(key)) return def;
        String value = String.valueOf(section.get(key));
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        throw new IllegalArgumentException(key + " requires true or false");
    }
}
