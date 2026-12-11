package dev.mccextensions.launcher;

import dev.mccextensions.api.ApiVersion;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.launcher.catalogue.CatalogueIndex;
import dev.mccextensions.launcher.catalogue.CatalogueManager;
import dev.mccextensions.launcher.catalogue.LockfileStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
            boolean force = false;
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
                } else if ("--force".equals(a)) {
                    force = true;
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

            if ("run".equals(cmd)) {
                ChildProcessSupervisor sup = new ChildProcessSupervisor(homeDir, cfg, managedByExternal, allowUnsupportedJava);
                return sup.run();
            }

            if ("doctor".equals(cmd) || "check".equals(cmd)) {
                return runDoctor(homeDir, cfg, allowUnsupportedJava);
            }

            if ("backup-apply".equals(cmd)) {
                boolean applied = StagedRestoreExecutor.applyPendingRestore(homeDir, cfg.resolveServerDir(homeDir));
                System.out.println(applied ? "Staged backup restore applied cleanly." : "No pending staged backup restore found.");
                return 0;
            }

            if ("verify-jar".equals(cmd) && positional.size() >= 2) {
                Path jar = Paths.get(positional.get(1));
                CatalogueManager.verifyExtensionJarQuick(jar, null, null);
                ExtensionMetadata meta = CatalogueManager.readMetadata(jar);
                System.out.println("VALID: " + meta.id() + " v" + meta.version() + " (Java 8, API " + meta.apiVersion() + ")");
                return 0;
            }

            CatalogueManager cat = new CatalogueManager(homeDir, cfg);
            switch (cmd) {
                case "catalogue":
                    if (positional.size() >= 2 && "refresh".equals(positional.get(1))) {
                        CatalogueIndex idx = cat.refresh();
                        System.out.println("Refreshed catalogue (" + idx.extensions.size() + " extensions).");
                        return 0;
                    }
                    printUsage();
                    return 2;
                case "search":
                    String q = positional.size() >= 2 ? positional.get(1) : "";
                    for (CatalogueIndex.Entry e : cat.search(q)) {
                        System.out.println(e.id + " - " + e.name + ": " + e.summary);
                    }
                    return 0;
                case "info":
                    if (positional.size() < 2) {
                        System.err.println("Usage: info <id>");
                        return 2;
                    }
                    CatalogueIndex.Entry e = cat.loadOrRefresh().findById(positional.get(1));
                    if (e == null) {
                        System.err.println("Unknown extension: " + positional.get(1));
                        return 1;
                    }
                    System.out.println(e.name + " (" + e.id + ")");
                    System.out.println("Summary: " + e.summary);
                    System.out.println("Repository: " + e.repository);
                    System.out.println("Releases:");
                    for (CatalogueIndex.Release r : e.releases) {
                        System.out.println("  - " + r.version + (r.yanked ? " [YANKED]" : "") + " (API " + r.apiVersion + ")");
                    }
                    return 0;
                case "install":
                    if (positional.size() < 2) {
                        System.err.println("Usage: install <id[@version]> [...]");
                        return 2;
                    }
                    for (int i = 1; i < positional.size(); i++) {
                        LockfileStore.InstalledRecord rec = cat.install(positional.get(i), force);
                        System.out.println("Installed " + rec.id + " v" + rec.version + " (" + rec.jarFileName + ")");
                    }
                    return 0;
                case "update": {
                    LockfileStore.Lockfile lf = new LockfileStore().read(cat.lockfilePath());
                    cat.refresh();
                    if (positional.size() >= 2 && !"--all".equals(positional.get(1))) {
                        LockfileStore.InstalledRecord rec = cat.install(positional.get(1), force);
                        System.out.println("Updated " + rec.id + " -> v" + rec.version);
                    } else {
                        for (String id : new ArrayList<>(lf.installed.keySet())) {
                            LockfileStore.InstalledRecord rec = cat.install(id, force);
                            System.out.println("Updated " + rec.id + " -> v" + rec.version);
                        }
                    }
                    return 0;
                }
                case "remove":
                    if (positional.size() < 2) {
                        System.err.println("Usage: remove <id>");
                        return 2;
                    }
                    boolean removed = cat.remove(positional.get(1), force);
                    System.out.println(removed ? "Removed " + positional.get(1) + " (moved to rollback/; carpet.conf preserved)"
                            : "Extension not installed: " + positional.get(1));
                    return removed ? 0 : 1;
                case "rollback":
                    if (positional.size() < 2) {
                        System.err.println("Usage: rollback <id> [version]");
                        return 2;
                    }
                    String targetVer = positional.size() >= 3 ? positional.get(2) : null;
                    LockfileStore.InstalledRecord rolled = cat.rollback(positional.get(1), targetVer, force);
                    System.out.println("Rolled back " + rolled.id + " to v" + rolled.version);
                    return 0;
                case "list": {
                    LockfileStore.Lockfile lf = new LockfileStore().read(cat.lockfilePath());
                    if (lf.installed.isEmpty()) {
                        System.out.println("No catalogue-managed extensions installed.");
                    } else {
                        for (Map.Entry<String, LockfileStore.InstalledRecord> ent : lf.installed.entrySet()) {
                            System.out.println(ent.getKey() + " v" + ent.getValue().version + " (" + ent.getValue().jarFileName + ")");
                        }
                    }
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
        System.out.println("MCCExtensions " + VERSION + " - Standalone Java 8 Launcher & Extension Manager\n"
                + "Usage: java -jar mccextensions.jar [options] <command>\n\n"
                + "Commands:\n"
                + "  init                      Initialize default mccextensions/ layout and config.yml\n"
                + "  run                       Launch the managed Minecraft server child JVM\n"
                + "  doctor | check            Run Java 8, server JAR, and adapter compatibility checks\n"
                + "  catalogue refresh         Refresh cached extension catalogue index\n"
                + "  search [query]            Search catalogue extensions\n"
                + "  info <id>                 Show extension details and releases\n"
                + "  install <id[@ver]>        Install extension(s) with SHA-256 & compatibility checks\n"
                + "  update [id|--all]         Update installed extension(s)\n"
                + "  remove <id>               Remove extension (preserves carpet.conf & keeps rollback copy)\n"
                + "  rollback <id> [ver]       Roll back an extension to a previous version\n"
                + "  list                      List installed extensions\n"
                + "  backup-apply              Apply a pending staged backup restore while server is stopped\n"
                + "  verify-jar <jar>          Verify an extension JAR (Java 8, metadata, structure)\n\n"
                + "Options:\n"
                + "  --home <dir>              MCCExtensions home directory\n"
                + "  --config <file>           Path to config.yml\n"
                + "  --server-dir <dir>        Override server directory\n"
                + "  --server-jar <jar>        Override server JAR path\n"
                + "  --managed-by-external     Transparent supervisor mode (for MCDReforged)\n"
                + "  --force                   Override running-server lock check\n");
    }
}
