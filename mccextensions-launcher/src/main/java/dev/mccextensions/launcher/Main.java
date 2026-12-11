package dev.mccextensions.launcher;

import dev.mccextensions.api.ApiVersion;
import dev.mccextensions.api.ExtensionMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

public final class Main {
    public static final String VERSION = "1.0.0";

    public static void main(String[] args) {
        int code = execute(args);
        System.exit(code);
    }

    public static int execute(String[] args) {
        try {
            Path homeDir = defaultHomeDir();
            Path explicitConfig = null;
            Path overrideServerDir = null;
            String overrideServerJar = null;
            boolean managedByExternal = false;
            boolean allowUnsupportedJava = false;
            List<String> positional = new ArrayList<>();

            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                if ("--home".equals(a) && i + 1 < args.length) {
                    homeDir = Paths.get(args[++i]).toAbsolutePath().normalize();
                } else if ("--config".equals(a) && i + 1 < args.length) {
                    explicitConfig = Paths.get(args[++i]).toAbsolutePath().normalize();
                } else if ("--server-dir".equals(a) && i + 1 < args.length) {
                    overrideServerDir = Paths.get(args[++i]).toAbsolutePath().normalize();
                } else if ("--server-jar".equals(a) && i + 1 < args.length) {
                    overrideServerJar = args[++i];
                } else if ("--managed-by-external".equals(a) || "--passthrough".equals(a)) {
                    managedByExternal = true;
                } else if ("--allow-unsupported-java".equals(a)) {
                    allowUnsupportedJava = true;
                } else if ("--version".equals(a) || "-v".equals(a)) {
                    System.out.println("MCCExtensions " + VERSION + " (API " + ApiVersion.CURRENT + ")");
                    return 0;
                } else if ("--help".equals(a) || "-h".equals(a)) {
                    printUsage();
                    return 0;
                } else {
                    positional.add(a);
                }
            }

            if (positional.isEmpty()) {
                printUsage();
                return 0;
            }

            String cmd = positional.get(0);
            Path configFile = explicitConfig != null ? explicitConfig : homeDir.resolve("config.yml");

            if ("init".equals(cmd)) {
                Files.createDirectories(homeDir.resolve("extensions"));
                Files.createDirectories(homeDir.resolve("config"));
                Files.createDirectories(homeDir.resolve("logs"));
                Files.createDirectories(homeDir.resolve("cache"));
                Files.createDirectories(homeDir.resolve("rollback"));
                RuntimeExtractor.ensureExtracted(homeDir);
                if (!Files.exists(configFile)) {
                    LauncherConfig.writeDefaultConfig(configFile);
                }
                System.out.println("Initialized MCCExtensions home at " + homeDir);
                return 0;
            }

            LauncherConfig cfg = LauncherConfig.load(configFile);
            if (overrideServerDir != null) cfg.serverDirectory = overrideServerDir.toString();
            if (overrideServerJar != null) cfg.serverJar = overrideServerJar;
            if ("external-supervisor".equalsIgnoreCase(cfg.managedMode)) {
                managedByExternal = true;
            }

            switch (cmd) {
                case "run": {
                    ChildProcessSupervisor sup = new ChildProcessSupervisor(homeDir, cfg, managedByExternal, allowUnsupportedJava);
                    return sup.run();
                }
                case "doctor":
                case "check":
                    return runDoctor(homeDir, cfg, allowUnsupportedJava);
                case "list":
                    return listExtensions(cfg.resolveExtensionsDir(homeDir));
                case "backup-apply": {
                    boolean applied = StagedRestoreExecutor.applyPendingRestore(homeDir, cfg.resolveServerDir(homeDir));
                    System.out.println(applied ? "Staged backup restore applied cleanly." : "No pending staged backup restore found.");
                    return 0;
                }
                case "verify-jar": {
                    if (positional.size() < 2) {
                        System.err.println("Usage: verify-jar <path-to-extension.jar>");
                        return 2;
                    }
                    Path jar = Paths.get(positional.get(1));
                    ExtensionMetadata meta = verifyExtensionJar(jar);
                    System.out.println("VALID: " + meta.id() + " v" + meta.version() + " (Java 8, API " + meta.apiVersion() + ")");
                    return 0;
                }
                default:
                    System.err.println("Unknown command: " + cmd);
                    printUsage();
                    return 2;
            }
        } catch (Throwable t) {
            System.err.println("[MCCExtensions] " + t.getMessage());
            return 1;
        }
    }

    private static int listExtensions(Path extensionsDir) throws IOException {
        if (!Files.isDirectory(extensionsDir)) {
            System.out.println("No extensions directory at " + extensionsDir);
            return 0;
        }
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> s = Files.list(extensionsDir)) {
            s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar"))
             .sorted(Comparator.comparing(p -> p.getFileName().toString()))
             .forEach(jars::add);
        }
        if (jars.isEmpty()) {
            System.out.println("No extension JARs found in " + extensionsDir);
            return 0;
        }
        for (Path jar : jars) {
            try {
                ExtensionMetadata meta = verifyExtensionJar(jar);
                System.out.println(meta.id() + " v" + meta.version() + " (" + jar.getFileName() + ")");
            } catch (Exception e) {
                System.out.println("INVALID (" + jar.getFileName() + "): " + e.getMessage());
            }
        }
        return 0;
    }

    public static ExtensionMetadata verifyExtensionJar(Path jar) throws IOException {
        try (JarFile jf = new JarFile(jar.toFile())) {
            JarEntry metaEntry = jf.getJarEntry("mccextension.json");
            if (metaEntry == null) {
                throw new IllegalArgumentException("Missing mccextension.json in " + jar.getFileName());
            }
            ExtensionMetadata meta;
            try (InputStream is = jf.getInputStream(metaEntry)) {
                meta = ExtensionMetadata.parse(is);
            }
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.getName().endsWith(".class") && !"module-info.class".equals(e.getName())) {
                    byte[] hdr = new byte[8];
                    try (InputStream is = jf.getInputStream(e)) {
                        if (is.read(hdr) == 8) {
                            int major = ((hdr[6] & 0xFF) << 8) | (hdr[7] & 0xFF);
                            if (major > 52) {
                                throw new IllegalStateException("Class " + e.getName()
                                        + " targets bytecode major " + major + " (> 52 / Java 8)");
                            }
                        }
                    }
                }
            }
            return meta;
        }
    }

    private static int runDoctor(Path homeDir, LauncherConfig cfg, boolean allowUnsupportedJava) throws Exception {
        RuntimeExtractor.ensureExtracted(homeDir);
        System.out.println("MCCExtensions Doctor (" + VERSION + ", API " + ApiVersion.CURRENT + ")");
        System.out.println("Home:       " + homeDir);
        System.out.println("Server dir: " + cfg.resolveServerDir(homeDir));
        System.out.println("Server JAR: " + cfg.resolveServerJar(homeDir));

        boolean ok = true;
        try {
            String java8 = Java8Locator.resolveJava8(cfg.javaExecutable, allowUnsupportedJava);
            System.out.println("Java 8:     OK (" + java8 + " -> " + Java8Locator.detectVersion(java8) + ")");
        } catch (Exception e) {
            System.out.println("Java 8:     FAIL (" + e.getMessage() + ")");
            ok = false;
        }

        ChildProcessSupervisor sup = new ChildProcessSupervisor(homeDir, cfg, false, allowUnsupportedJava);
        ChildProcessSupervisor.AdapterMatch match = sup.selectAdapter(cfg.resolveServerJar(homeDir));
        if (match != null) {
            System.out.println("Adapter:    OK (" + match.adapter.id() + " v" + match.adapter.version()
                    + " -> " + match.match.status() + " [" + match.match.serverBuildLabel() + "])");
        } else {
            System.out.println("Adapter:    FAIL (incompatible server JAR)");
            ok = false;
        }
        return ok ? 0 : 3;
    }

    private static Path defaultHomeDir() {
        try {
            Path codeLoc = Paths.get(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(codeLoc)) {
                return codeLoc.getParent().toAbsolutePath().normalize();
            }
        } catch (Exception ignored) {
        }
        return Paths.get(".").toAbsolutePath().normalize();
    }

    private static void printUsage() {
        System.out.println("MCCExtensions " + VERSION + " - Standalone Java 8 Launcher & Extension Runtime\n"
                + "Usage: java -jar mccextensions.jar [options] <command>\n\n"
                + "Commands:\n"
                + "  init                      Initialize default mccextensions/ layout and config.yml\n"
                + "  run                       Launch the managed Minecraft server child JVM\n"
                + "  doctor | check            Run Java 8, server JAR, and adapter compatibility checks\n"
                + "  list                      List extension JARs present in extensions/\n"
                + "  backup-apply              Apply a pending staged backup restore while server is stopped\n"
                + "  verify-jar <jar>          Verify an extension JAR (Java 8, metadata, structure)\n\n"
                + "Options:\n"
                + "  --home <dir>              MCCExtensions home directory\n"
                + "  --config <file>           Path to config.yml\n"
                + "  --server-dir <dir>        Override server directory\n"
                + "  --server-jar <jar>        Override server JAR path\n"
                + "  --managed-by-external     Transparent supervisor mode (for MCDReforged)\n");
    }
}
