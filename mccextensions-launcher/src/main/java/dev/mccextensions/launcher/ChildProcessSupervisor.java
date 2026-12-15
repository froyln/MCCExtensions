package dev.mccextensions.launcher;

import dev.mccextensions.api.SemVer;
import dev.mccextensions.api.adapter.MatchResult;
import dev.mccextensions.api.adapter.ServerAdapter;
import dev.mccextensions.api.service.LifecycleService;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.channels.FileChannel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Supervises the child Java 8 Minecraft server JVM with transparent console passthrough,
 * signal/EOF graceful shutdown, server lockfile, and optional staged backup restores.
 */
public final class ChildProcessSupervisor {
    private final Path homeDir;
    private final LauncherConfig config;
    private final boolean managedByExternal;
    private final boolean allowUnsupportedJava;

    public ChildProcessSupervisor(Path homeDir, LauncherConfig config,
                                  boolean managedByExternal, boolean allowUnsupportedJava) {
        this.homeDir = homeDir.toAbsolutePath().normalize();
        this.config = config;
        this.managedByExternal = managedByExternal;
        this.allowUnsupportedJava = allowUnsupportedJava;
    }

    static boolean validAgentPath(Path home) {
        if (!home.toAbsolutePath().toString().contains("=")) return true;
        System.err.println("Java agent paths cannot contain '='. Choose another --home directory.");
        return false;
    }

    public int run() throws Exception {
        if (!validAgentPath(homeDir)) return 2;
        try (FileChannel home = StagedRestoreExecutor.lock(homeDir.resolve("cache/server.lock"))) {
            RuntimeExtractor.extractWhileLocked(homeDir);
            return runWhileLocked();
        }
    }

    private int runWhileLocked() throws Exception {
        Path serverDir = config.resolveServerDir(homeDir);
        Path serverJar = config.resolveServerJar(homeDir);
        Path extensionsDir = config.resolveExtensionsDir(homeDir);
        Path configDir = config.resolveConfigDir(homeDir);
        Path cacheDir = homeDir.resolve("cache");
        Path logsDir = homeDir.resolve("logs");

        Files.createDirectories(extensionsDir);
        Files.createDirectories(configDir);
        Files.createDirectories(cacheDir);
        Files.createDirectories(logsDir);

        if (!Files.isDirectory(serverDir)) {
            logError("Server directory does not exist: " + serverDir);
            return 2;
        }
        if (!Files.isRegularFile(serverJar)) {
            logError("Server JAR does not exist: " + serverJar);
            return 2;
        }

        String java8Bin;
        try {
            java8Bin = Java8Locator.resolveJava8(config.javaExecutable, allowUnsupportedJava);
        } catch (IllegalStateException e) {
            logError(e.getMessage());
            return 2;
        }

        AdapterMatch selected = selectAdapter(serverJar);
        if (selected == null) {
            return 3;
        }

        try (FileChannel server = StagedRestoreExecutor.lock(serverDir.resolve(".mccextensions.lock"));
             ConsoleInput console = new ConsoleInput(System.in, config.stdinEofStopsServer)) {
            // Apply any previously staged restore before starting (standalone mode only)
            if (!managedByExternal && config.stagedRestoreEnabled && StagedRestoreExecutor.hasPendingRestore(serverDir)) {
                logLauncher("Applying pending staged backup restore before server start...");
                StagedRestoreExecutor.applyWhileLocked(homeDir, serverDir);
            }
            while (true) {
                int exitCode = runSingleAttempt(java8Bin, serverDir, serverJar, extensionsDir, configDir, cacheDir, selected, console);
                if (!managedByExternal && exitCode == LifecycleService.EXIT_CODE_REBOOT) {
                    logLauncher("Server requested reboot. Starting a new child JVM.");
                    continue;
                }
                if (!managedByExternal && config.stagedRestoreEnabled
                        && exitCode == LifecycleService.EXIT_CODE_STAGED_RESTORE
                        && StagedRestoreExecutor.hasPendingRestore(serverDir)) {
                    logLauncher("Child server exited for staged restore (code 75). Applying backup and restarting...");
                    StagedRestoreExecutor.applyWhileLocked(homeDir, serverDir);
                    continue;
                }
                return exitCode;
            }
        }
    }

    private int runSingleAttempt(String java8Bin, Path serverDir, Path serverJar,
                                 Path extensionsDir, Path configDir, Path cacheDir,
                                 AdapterMatch selected, ConsoleInput console) throws Exception {
        Path apiJar = homeDir.resolve("runtime/mccextensions-api.jar").toAbsolutePath().normalize();
        Path runtimeJar = homeDir.resolve("runtime/mccextensions-runtime.jar").toAbsolutePath().normalize();
        Path agentJar = homeDir.resolve("runtime/mccextensions-agent.jar").toAbsolutePath().normalize();
        if (!Files.isRegularFile(agentJar)) {
            logError("Missing agent JAR: " + agentJar);
            return 2;
        }

        String runId = UUID.randomUUID().toString().substring(0, 8);
        Path bootstrapFile = cacheDir.resolve("bootstrap-" + runId + ".properties");

        try (ControlSocketServer control = new ControlSocketServer()) {
            control.startAccepting();
            writeBootstrapFile(bootstrapFile, serverDir, serverJar, apiJar, runtimeJar, selected.adapterJar,
                    selected.adapterId, selected.providerClass, extensionsDir, configDir, control.port(), control.token());

            List<String> cmd = new ArrayList<>();
            cmd.add(java8Bin);
            if (config.minMemory != null && !config.minMemory.isEmpty()) cmd.add("-Xms" + config.minMemory);
            if (config.maxMemory != null && !config.maxMemory.isEmpty()) cmd.add("-Xmx" + config.maxMemory);
            cmd.addAll(config.extraJvmArgs);
            cmd.add("-javaagent:" + agentJar + "=" + bootstrapFile.toAbsolutePath());
            cmd.add("-jar");
            cmd.add(serverJar.toAbsolutePath().toString());
            cmd.addAll(config.serverArgs);

            logLauncher("Launching child JVM (" + selected.match.serverBuildLabel() + ", sha256=" + selected.match.sha256() + ")");
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(serverDir.toFile());
            Process child = pb.start();

            AtomicBoolean shuttingDown = new AtomicBoolean(false);
            Runnable gracefulStop = () -> stopChildGracefully(child, control, shuttingDown);
            Thread shutdownHook = new Thread(gracefulStop, "MCCExtensions-LauncherShutdown");
            Runtime.getRuntime().addShutdownHook(shutdownHook);

            // Always drain both pipes so a muted child cannot block on a full buffer.
            Thread outPump = startPump(child.getInputStream(), System.out, "MCCExtensions-StdoutPump");
            Thread errPump = startPump(child.getErrorStream(), System.err, "MCCExtensions-StderrPump");
            console.attach(child.getOutputStream(), gracefulStop);
            int exitCode;
            try {
                exitCode = child.waitFor();
            } catch (InterruptedException interrupted) {
                gracefulStop.run();
                while (child.isAlive()) {
                    child.destroyForcibly();
                    try {
                        child.waitFor();
                    } catch (InterruptedException again) {
                        interrupted.addSuppressed(again);
                    }
                }
                Thread.currentThread().interrupt();
                throw interrupted;
            } finally {
                console.detach();
                try {
                    Runtime.getRuntime().removeShutdownHook(shutdownHook);
                } catch (IllegalStateException ignored) {
                    // JVM already shutting down
                }
            }
            outPump.join(2000L);
            errPump.join(2000L);
            logLauncher("Child JVM exited with code " + exitCode);
            return exitCode;
        } finally {
            Files.deleteIfExists(bootstrapFile);
        }
    }

    private static void signalAsync(String name, Runnable signal) {
        Thread thread = new Thread(signal, name);
        thread.setDaemon(true);
        thread.start();
    }

    private void stopChildGracefully(Process child, ControlSocketServer control, AtomicBoolean shuttingDown) {
        if (!shuttingDown.compareAndSet(false, true)) {
            return;
        }
        if (!child.isAlive()) {
            return;
        }
        signalAsync("MCCExtensions-ControlStop", control::sendShutdown);
        signalAsync("MCCExtensions-ConsoleStop", () -> {
            try {
                OutputStream os = child.getOutputStream();
                os.write("stop\n".getBytes(StandardCharsets.UTF_8));
                os.flush();
            } catch (IOException ignored) {}
        });

        try {
            if (child.waitFor(config.gracefulShutdownTimeoutSeconds, TimeUnit.SECONDS)) {
                return;
            }
            logError("Child server did not exit within " + config.gracefulShutdownTimeoutSeconds + "s; sending SIGTERM");
            signalAsync("MCCExtensions-Terminate", child::destroy);
            if (child.waitFor(config.forceKillGraceSeconds, TimeUnit.SECONDS)) {
                return;
            }
            logError("Child server ignored SIGTERM; sending SIGKILL");
            child.destroyForcibly();
            child.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            child.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private Thread startPump(InputStream in, OutputStream out, String name) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[4096];
            try {
                int r;
                while ((r = in.read(buf)) != -1) {
                    if (config.passthroughLogs) {
                        out.write(buf, 0, r);
                        out.flush();
                    }
                }
            } catch (IOException ignored) {
            }
        }, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    public AdapterMatch selectAdapter(Path serverJar) throws IOException {
        Path adaptersDir = homeDir.resolve("adapters");
        List<Path> adapterJars = new ArrayList<>();
        if (Files.isDirectory(adaptersDir)) {
            try (java.util.stream.Stream<Path> s = Files.list(adaptersDir)) {
                s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar"))
                 .sorted().forEach(adapterJars::add);
            }
        }

        List<String> failures = new ArrayList<>();
        for (Path jar : adapterJars) {
            try (URLClassLoader cl = new URLClassLoader(new URL[]{jar.toUri().toURL()}, getClass().getClassLoader())) {
                java.util.Iterator<ServerAdapter> providers = ServiceLoader.load(ServerAdapter.class, cl).iterator();
                while (providers.hasNext()) {
                    ServerAdapter adapter;
                    try {
                        adapter = providers.next();
                    } catch (java.util.ServiceConfigurationError | LinkageError failure) {
                        failures.add(jar.getFileName() + ": " + failure);
                        continue;
                    }
                    if (adapter.getClass().getClassLoader() != cl) continue;
                    try {
                        if (!"auto".equalsIgnoreCase(config.adapterId) && !config.adapterId.equals(adapter.id())) {
                            continue;
                        }
                        adapter.checkApiCompatibility();
                        MatchResult result = adapter.inspectJar(serverJar);
                        if (result.isCompatible()) {
                            return new AdapterMatch(adapter, jar.toAbsolutePath().normalize(), result);
                        }
                        failures.add(adapter.id() + ": " + result.diagnostics());
                    } catch (RuntimeException | LinkageError failure) {
                        failures.add(jar.getFileName() + " (" + adapter.getClass().getName() + "): " + failure);
                    }
                }
            } catch (java.util.ServiceConfigurationError | LinkageError | RuntimeException | IOException failure) {
                failures.add(jar.getFileName() + ": " + failure);
            }
        }

        String diagnostics = failures.isEmpty()
                ? "No adapters found for id '" + config.adapterId + "' in " + adaptersDir
                : String.join("\n  - ", failures);
        logError("Incompatible server JAR: " + serverJar + "\nAdapter diagnostics:\n  - " + diagnostics);
        return null;
    }

    private void writeBootstrapFile(Path file, Path serverDir, Path serverJar, Path apiJar,
                                    Path runtimeJar, Path adapterJar, String adapterId, String providerClass,
                                    Path extensionsDir, Path configDir, int controlPort, String controlToken) throws IOException {
        Properties props = new Properties();
        props.setProperty("homeDir", homeDir.toString());
        props.setProperty("serverDir", serverDir.toString());
        props.setProperty("serverJar", serverJar.toString());
        props.setProperty("apiJar", apiJar.toString());
        props.setProperty("runtimeJar", runtimeJar.toString());
        props.setProperty("adapterJar", adapterJar.toString());
        props.setProperty("adapterId", adapterId);
        props.setProperty("providerClass", providerClass);
        props.setProperty("extensionsDir", extensionsDir.toString());
        props.setProperty("configDir", configDir.toString());
        props.setProperty("failurePolicy", config.failurePolicy);
        props.setProperty("strictVerification", Boolean.toString(config.strictVerification));
        props.setProperty("verifyBytecode", Boolean.toString(config.verifyBytecode));
        props.setProperty("syncExtensionRulesToClient", Boolean.toString(config.syncExtensionRulesToClient));
        props.setProperty("managedByExternalSupervisor", Boolean.toString(managedByExternal));
        props.setProperty("allowUnsafeServerInternals", Boolean.toString(config.allowUnsafeServerInternals));
        props.setProperty("feature.lifecycle.stagedRestoreEnabled", Boolean.toString(config.stagedRestoreEnabled));
        props.setProperty("controlPort", Integer.toString(controlPort));
        props.setProperty("controlToken", controlToken);
        for (Map.Entry<String, String> e : config.builtInFeatures.entrySet()) {
            props.setProperty("feature.builtIn." + e.getKey(), e.getValue());
        }
        try (OutputStreamWriter w = new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8)) {
            props.store(w, "MCCExtensions runtime bootstrap");
        }
    }

    private void logLauncher(String msg) {
        try {
            Path logFile = homeDir.resolve("logs/launcher.log");
            Files.createDirectories(logFile.getParent());
            String line = "[" + Instant.now() + "] [INFO] " + msg + "\n";
            Files.write(logFile, line.getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
        if (!config.passthroughLogs && !managedByExternal) {
            System.out.println("[MCCExtensions] " + msg);
        }
    }

    private void logError(String msg) {
        try {
            Path logFile = homeDir.resolve("logs/launcher.log");
            Files.createDirectories(logFile.getParent());
            String line = "[" + Instant.now() + "] [ERROR] " + msg + "\n";
            Files.write(logFile, line.getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
        System.err.println("[MCCExtensions] ERROR: " + msg);
    }

    public static final class AdapterMatch {
        public final String providerClass;
        public final String adapterId;
        public final String adapterVersion;
        public final Path adapterJar;
        public final MatchResult match;

        public AdapterMatch(ServerAdapter adapter, Path adapterJar, MatchResult match) {
            this.providerClass = adapter.getClass().getName();
            this.adapterId = adapter.id();
            if (adapterId == null || adapterId.trim().isEmpty() || !adapterId.equals(adapterId.trim())) {
                throw new IllegalArgumentException("Invalid adapter ID from " + providerClass);
            }
            this.adapterVersion = adapter.version();
            SemVer.parse(adapterVersion);
            this.adapterJar = adapterJar;
            this.match = match;
        }
    }
}
