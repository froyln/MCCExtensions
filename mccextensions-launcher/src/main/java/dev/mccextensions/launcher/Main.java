package dev.mccextensions.launcher;

import dev.mccextensions.api.ApiVersion;
import dev.mccextensions.api.ExtensionMetadata;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
                if (("--home".equals(a) || "--config".equals(a) || "--server-dir".equals(a) || "--server-jar".equals(a))
                        && (i + 1 == args.length || args[i + 1].trim().isEmpty() || args[i + 1].startsWith("-"))) {
                    System.err.println("Missing value for " + a);
                    return 2;
                }
                if ("--home".equals(a)) {
                    homeDir = Paths.get(args[++i]).toAbsolutePath().normalize();
                } else if ("--config".equals(a)) {
                    explicitConfig = Paths.get(args[++i]).toAbsolutePath().normalize();
                } else if ("--server-dir".equals(a)) {
                    overrideServerDir = Paths.get(args[++i]).toAbsolutePath().normalize();
                } else if ("--server-jar".equals(a)) {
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
                    if (a.startsWith("-")) {
                        System.err.println("Unknown option: " + a);
                        return 2;
                    }
                    positional.add(a);
                }
            }

            if (positional.isEmpty()) {
                printUsage();
                return 0;
            }

            String cmd = positional.get(0);
            if (positional.size() != ("verify-jar".equals(cmd) ? 2 : 1)) {
                System.err.println("Wrong number of arguments for " + cmd);
                return 2;
            }
            if ("verify-jar".equals(cmd)) {
                ExtensionMetadata meta = verifyExtensionJar(Paths.get(positional.get(1)));
                System.out.println("VALID: " + meta.id() + " v" + meta.version() + " (Java 8, API " + meta.apiVersion() + ")");
                return 0;
            }
            Path configFile = explicitConfig != null ? explicitConfig : homeDir.resolve("config.yml");

            if (!Files.notExists(configFile, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(configFile)) {
                System.err.println("Configuration path must be a regular file: " + configFile);
                return 2;
            }
            if ("init".equals(cmd)) {
                Files.createDirectories(homeDir.resolve("extensions"));
                Files.createDirectories(homeDir.resolve("adapters"));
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

            if (explicitConfig != null && !Files.isRegularFile(configFile)) {
                System.err.println("Configuration file not found: " + configFile);
                return 2;
            }
            LauncherConfig cfg;
            try {
                cfg = LauncherConfig.load(configFile);
            } catch (IOException | RuntimeException invalid) {
                System.err.println("Invalid configuration " + configFile + ": " + invalid.getMessage());
                return 2;
            }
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
            if (!Files.notExists(extensionsDir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                System.err.println("Invalid extensions directory: " + extensionsDir);
                return 2;
            }
            System.out.println("No extensions directory at " + extensionsDir);
            return 0;
        }
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> s = Files.list(extensionsDir)) {
            s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar"))
             .sorted(Comparator.comparing(p -> p.getFileName().toString()))
             .forEach(jars::add);
        }
        if (jars.isEmpty()) {
            System.out.println("No extension JARs found in " + extensionsDir);
            return 0;
        }
        boolean valid = true;
        for (Path jar : jars) {
            try {
                ExtensionMetadata meta = verifyExtensionJar(jar);
                System.out.println(meta.id() + " v" + meta.version() + " (" + jar.getFileName() + ")");
            } catch (Exception e) {
                valid = false;
                System.out.println("INVALID (" + jar.getFileName() + "): " + e.getMessage());
            }
        }
        return valid ? 0 : 1;
    }

    public static ExtensionMetadata verifyExtensionJar(Path jar) throws IOException {
        try (JarFile jf = new JarFile(jar.toFile())) {
            ExtensionMetadata metadata = ExtensionMetadata.verifyJar(jf);
            java.util.Enumeration<java.util.jar.JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                java.util.jar.JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".class") || "module-info.class".equals(name)) continue;
                try (java.io.InputStream in = jf.getInputStream(entry)) {
                    new org.objectweb.asm.ClassReader(in).accept(
                            new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {}, 0);
                } catch (RuntimeException malformed) {
                    throw new IOException("Invalid class structure: " + name, malformed);
                }
            }
            return metadata;
        }
    }

    private static int runDoctor(Path homeDir, LauncherConfig cfg, boolean allowUnsupportedJava) throws Exception {
        Path serverDir = cfg.resolveServerDir(homeDir);
        Path serverJar = cfg.resolveServerJar(homeDir);
        if (!Files.isDirectory(serverDir) || !Files.isRegularFile(serverJar)) {
            System.err.println("Missing server directory or JAR: " + serverDir + ", " + serverJar);
            return 2;
        }
        if (!ChildProcessSupervisor.validAgentPath(homeDir)) return 2;
        System.out.println("MCCExtensions Doctor (" + VERSION + ", API " + ApiVersion.CURRENT + ")");
        System.out.println("Home:       " + homeDir);
        System.out.println("Server dir: " + serverDir);
        System.out.println("Server JAR: " + serverJar);

        boolean javaAvailable = true;
        try {
            Java8Locator.Installation java8 = Java8Locator.locate(cfg.javaExecutable, allowUnsupportedJava);
            System.out.println("Java 8:     OK (" + java8.executable + " -> " + java8.version + ")");
        } catch (Exception e) {
            System.out.println("Java 8:     FAIL (" + e.getMessage() + ")");
            javaAvailable = false;
        }

        ChildProcessSupervisor sup = new ChildProcessSupervisor(homeDir, cfg, false, allowUnsupportedJava);
        ChildProcessSupervisor.AdapterMatch match = sup.selectAdapter(serverJar);
        if (match != null) {
            System.out.println("Adapter:    OK (" + match.adapterId + " v" + match.adapterVersion
                    + " -> " + match.match.status() + " [" + match.match.serverBuildLabel() + "])");
        } else {
            System.out.println("Adapter:    FAIL (incompatible server JAR)");
        }
        if (!javaAvailable) return 2;
        return match == null ? 3 : 0;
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
