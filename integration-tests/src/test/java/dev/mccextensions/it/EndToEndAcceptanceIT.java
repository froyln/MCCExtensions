package dev.mccextensions.it;

import dev.mccextensions.api.adapter.AdapterConfig;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.MatchResult;
import dev.mccextensions.api.adapter.PatchContext;
import dev.mccextensions.api.adapter.ServerAdapter;
import dev.mccextensions.api.adapter.ServerBridge;
import dev.mccextensions.runtime.MCCExtensionsRuntime;
import dev.mccextensions.runtime.RuntimeBridge;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.Assert.*;

/**
 * Full end-to-end acceptance verification suite running against a REAL, UNMODIFIED
 * Kisde-Carpet 1.12.2 server JAR on OpenJDK 8.
 */
public class EndToEndAcceptanceIT {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Path kisdeJar() {
        return Paths.get(System.getProperty("mccextensions.kisdeJar",
                "../../Kisde-carpet/build/distributions/Kisde-Carpet-1.12.2-end-portal-fix.jar"));
    }

    private static Path launcherJar() {
        return Paths.get(System.getProperty("mccextensions.launcherJar"));
    }

    private static Path apiJar() {
        return Paths.get(System.getProperty("mccextensions.apiJar"));
    }

    private static String java8Bin() {
        return System.getProperty("mccextensions.java8Bin", "/usr/lib/jvm/java-8-openjdk/bin/java");
    }

    @Test
    public void gnembonRulesSurviveRestart() throws Exception {
        String fixture = System.getProperty("mccextensions.gnembonJar");
        Assume.assumeNotNull(fixture);
        assertNotNull("Set -PgnembonAdapterJar with -PgnembonJar", System.getProperty("mccextensions.gnembonAdapterJar"));
        Path jar = Paths.get(fixture);
        String before = sha256(jar);
        Path home = tmp.newFolder("home").toPath();
        Path server = tmp.newFolder("server").toPath();
        prepareServerDir(server);
        writeConfig(home, server, jar, "fail-fast", "enabled", true);
        Path probe = compileExtensionJar(tmp.newFolder().toPath(), "probe/Demo.java",
                "package probe; import dev.mccextensions.api.*; import dev.mccextensions.api.rule.*;"
                        + "import dev.mccextensions.api.command.*; public class Demo implements Extension {"
                        + "public void onInitialize(ExtensionContext ctx) {"
                        + "RuleHandle<Integer> count = ctx.rules().register(RuleDefinition.integer(\"adapterCount\", 1)"
                        + ".desc(\"Count\").options(1,5).build());"
                        + "ctx.commands().register(CommandSpec.builder(\"adapterprobe\").executor(c -> "
                        + "System.out.println(\"PROBE count=\" + count.get())).build()); }}",
                "{\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0.0\",\"apiVersion\":\"*\","
                        + "\"entrypoint\":\"probe.Demo\",\"adapters\":{\"gnembon-carpet-1.12.2\":\"^1.0.0\"}}", "demo.jar");
        Files.copy(probe, Files.createDirectories(home.resolve("extensions")).resolve("demo.jar"));
        for (int boot = 0; boot < 2; boot++) {
            if (boot == 1) {
                Path config = home.resolve("config.yml");
                String yaml = new String(Files.readAllBytes(config), StandardCharsets.UTF_8);
                Files.write(config, yaml.replace("id: \"auto\"", "id: \"gnembon-carpet-1.12.2\"").getBytes(StandardCharsets.UTF_8));
            }
            ManagedServerRun run = startLauncher(home, false);
            try {
                if (!run.waitForLog("Done (", 60)) fail(run.logs());
                if (boot == 0) run.sendLine("carpet setDefault adapterCount 5");
                run.sendLine("adapterprobe");
                if (!run.waitForLog("PROBE count=5", 10)) fail(run.logs());
            } finally {
                if (run.process.isAlive()) run.sendLine("stop");
            }
            assertEquals(0, run.waitForExit(30));
        }
        assertEquals(before, sha256(jar));
    }

    @Test
    public void externalAdapterBootsItsOwnServer() throws Exception {
        Path root = tmp.newFolder("external-adapter").toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        Files.createDirectories(serverDir);
        Files.createDirectories(home.resolve("adapters"));

        Path server = serverDir.resolve("fixture-server.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(server))) {
            writeEntry(jar, "META-INF/MANIFEST.MF",
                    "Manifest-Version: 1.0\nMain-Class: " + FixtureServer.class.getName() + "\n\n");
            writeClass(jar, FixtureServer.class);
        }
        Path adapter = home.resolve("adapters/other-server.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(adapter))) {
            writeEntry(jar, "META-INF/services/" + ServerAdapter.class.getName(),
                    ThrowingAdapter.class.getName() + "\n" + InvalidVersionAdapter.class.getName() + "\n"
                            + FixtureAdapter.class.getName() + "\n");
            writeClass(jar, InvalidVersionAdapter.class);
            writeClass(jar, ThrowingAdapter.class);
            writeClass(jar, FixtureIdentity.class);
            writeClass(jar, FixtureAdapter.class);
            writeClass(jar, FixturePatch.class);
        }
        writeConfig(home, serverDir, server, "fail-fast", "disabled", true);

        ManagedServerRun run = startLauncher(home, false);
        assertEquals(0, run.waitForExit(20));
        assertTrue(run.logs(), run.logs().contains("Fixture adapter initialized"));

        Path config = home.resolve("config.yml");
        String yaml = new String(Files.readAllBytes(config), StandardCharsets.UTF_8);
        Files.write(config, yaml.replace("id: \"auto\"", "id: \"bad-version\"").getBytes(StandardCharsets.UTF_8));
        assertEquals(3, runCli(home, "doctor"));
        Files.write(config, yaml.replace("passthroughLogs: true", "passthroughLogs: false").getBytes(StandardCharsets.UTF_8));
        ManagedServerRun muted = startLauncher(home, false);
        assertEquals(0, muted.waitForExit(20));
        assertFalse(muted.logs(), muted.logs().contains("Fixture adapter initialized"));
    }

    private static void writeEntry(JarOutputStream jar, String name, String contents) throws Exception {
        jar.putNextEntry(new JarEntry(name));
        jar.write(contents.getBytes(StandardCharsets.UTF_8));
        jar.closeEntry();
    }

    private static void writeClass(JarOutputStream jar, Class<?> type) throws Exception {
        String entry = type.getName().replace('.', '/') + ".class";
        jar.putNextEntry(new JarEntry(entry));
        try (InputStream in = type.getClassLoader().getResourceAsStream(entry)) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                jar.write(buffer, 0, count);
            }
        }
        jar.closeEntry();
    }

    public static final class FixtureIdentity {
        public static String id() { return "fixture"; }
    }

    public static final class InvalidVersionAdapter extends FixtureAdapter {
        @Override public String id() { return "bad-version"; }
        @Override public String version() { return "latest"; }
    }

    public static final class ThrowingAdapter extends FixtureAdapter {
        @Override public String id() { return "throwing"; }
        @Override public MatchResult inspectJar(Path serverJar) {
            throw new IllegalArgumentException("Unsupported build");
        }
    }

    public static class FixtureAdapter implements ServerAdapter {
        @Override public String id() { return FixtureIdentity.id(); }
        @Override public String version() { return "1.0.0"; }
        @Override public String supportedApiVersionRange() { return "^1.0.0"; }
        @Override public Set<String> supportedCapabilities(AdapterConfig config) { return Collections.emptySet(); }

        @Override
        public MatchResult inspectJar(Path serverJar) {
            try (JarFile jar = new JarFile(serverJar.toFile())) {
                Manifest manifest = jar.getManifest();
                boolean compatible = manifest != null && FixturePatch.target().replace('/', '.').equals(
                        manifest.getMainAttributes().getValue("Main-Class"));
                return new MatchResult(compatible ? MatchResult.Status.MATCHED_STRUCTURAL : MatchResult.Status.INCOMPATIBLE,
                        "fixture", version(), "fixture-server", "fixture", Collections.emptyList());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public List<ClassPatch> createPatches(AdapterConfig config) {
            return Collections.singletonList(new FixturePatch());
        }

        @Override
        public ServerBridge createRuntimeBridge(Object instance, AdapterConfig config) {
            return (ServerBridge) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ServerBridge.class},
                    (proxy, method, args) -> { throw new UnsupportedOperationException(method.getName()); });
        }
    }

    public static final class FixturePatch implements ClassPatch {
        public static String target() {
            return "dev/mccextensions/it/EndToEndAcceptanceIT$FixtureServer";
        }

        @Override public String targetInternalName() { return target(); }
        @Override public boolean required() { return true; }
        @Override public boolean requiredAtStartup() { return true; }
        @Override public List<String> expectedHookIds() { return Collections.singletonList("fixture.main"); }

        @Override
        public byte[] transform(byte[] original, ClassLoader loader, PatchContext context) {
            context.recordHookHit("fixture.main");
            return original;
        }
    }

    public static final class FixtureServer {
        public static void main(String[] args) {
            RuntimeBridge.onBeforeApplyCarpetConf(new FixtureServer());
            if (MCCExtensionsRuntime.get().bridge() == null || RuntimeBridge.isRuleSuppressed("commandRNG")) {
                throw new IllegalStateException("Unexpected fixture adapter state");
            }
            System.out.println("Fixture adapter initialized");
        }
    }

    @Test
    public void emptyExtensionsDirectLaunchAndUnchangedChecksum() throws Exception {
        Assume.assumeNotNull(System.getProperty("mccextensions.kisdeAdapterJar"));
        Assume.assumeTrue(Files.isRegularFile(kisdeJar()));
        String shaBefore = sha256(kisdeJar());

        // 1. Managed launch with empty extensions/ and verifyBytecode=true
        Path root = tmp.newFolder("empty-ext").toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        prepareServerDir(serverDir);
        writeConfig(home, serverDir, kisdeJar(), "fail-fast", "enabled", true);

        ManagedServerRun run = startLauncher(home, false);
        assertTrue("Server failed to boot:\n" + run.logs(), run.waitForLog("Done (", 45));
        run.sendLine("carpet pushLimit");
        assertTrue("carpet command output missing:\n" + run.logs(), run.waitForLog("pushLimit is set to: 12", 10));
        run.sendLine("stop");
        assertEquals("Expected clean exit 0:\n" + run.logs(), 0, run.waitForExit(30));

        // 2. Direct launch without MCCExtensions
        Path directDir = tmp.newFolder("direct-server").toPath();
        prepareServerDir(directDir);
        ManagedServerRun direct = startDirectServer(directDir, kisdeJar());
        assertTrue("Direct server failed to boot:\n" + direct.logs(), direct.waitForLog("Done (", 45));
        direct.sendLine("carpet commandRNG");
        assertTrue("Direct server missing built-in commandRNG:\n" + direct.logs(), direct.waitForLog("commandRNG is set to: true", 10));
        direct.sendLine("stop");
        assertEquals(0, direct.waitForExit(30));

        // 3. Bit-identical server JAR SHA-256 check
        assertEquals("Kisde-Carpet JAR was modified on disk!", shaBefore, sha256(kisdeJar()));
    }

    @Test
    public void populatedExtensionRulesCommandsRemovalPreservationAndReinstall() throws Exception {
        Assume.assumeNotNull(System.getProperty("mccextensions.kisdeAdapterJar"));
        Assume.assumeTrue(Files.isRegularFile(kisdeJar()));
        Path root = tmp.newFolder("populated-ext").toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        prepareServerDir(serverDir);
        writeConfig(home, serverDir, kisdeJar(), "fail-fast", "enabled", true);

        Files.createDirectories(home.resolve("adapters"));
        try (java.util.jar.JarOutputStream empty = new java.util.jar.JarOutputStream(
                Files.newOutputStream(home.resolve("adapters/000-unrelated.jar")))) {
            empty.finish();
        }
        Files.write(home.resolve("config.yml"), "  stagedRestoreEnabled: false\n".getBytes(StandardCharsets.UTF_8),
                java.nio.file.StandardOpenOption.APPEND);
        Path sampleExtJar = buildSampleExtensionJar(tmp.newFolder("build-sample").toPath());
        Path installedJar = home.resolve("extensions/sample-ext-1.0.0.jar");
        Files.createDirectories(installedJar.getParent());
        Files.copy(sampleExtJar, installedJar);
        Path provider = compileExtensionJar(tmp.newFolder("provider").toPath(), "fixture/shared/Provider.java",
                "package fixture.shared; public class Provider implements dev.mccextensions.api.Extension {"
                        + "private dev.mccextensions.api.ExtensionContext context;"
                        + "public void onInitialize(dev.mccextensions.api.ExtensionContext c) { context = c; }"
                        + "public void onRulesApplied(dev.mccextensions.api.RuleSnapshot snap) {"
                        + "context.rules().register(dev.mccextensions.api.rule.RuleDefinition"
                        + ".bool(\"afterCapture\", true).desc(\"Late rule\").build()); } }",
                "{\"id\":\"shared\",\"name\":\"Shared\",\"version\":\"1.0.0\",\"apiVersion\":\"*\","
                        + "\"entrypoint\":\"fixture.shared.Provider\",\"exports\":[\"fixture.shared\"]}", "provider.jar");
        Files.copy(provider, installedJar.resolveSibling("provider.jar"));

        // Run 1: extension installed — set persistent Carpet rules & run extension command
        ManagedServerRun run1 = startLauncher(home, false);
        assertTrue("Run 1 failed to boot:\n" + run1.logs(), run1.waitForLog("Done (", 45));
        assertTrue(run1.logs(), run1.waitForLog("SHARED_RULE_SNAPSHOT", 5));
        assertFalse(Files.exists(serverDir.resolve(".mccextensions-pending-restore.json")));
        Path blockedWrite = serverDir.resolve("world/carpet.conf");
        Path original = blockedWrite.resolveSibling("original.conf");
        if (Files.exists(blockedWrite)) Files.move(blockedWrite, original);
        Files.createDirectory(blockedWrite);
        run1.sendLine("carpet setDefault sampleExtLimit 5");
        assertTrue(run1.waitForLog("Failed updating carpet.conf", 10));
        Files.delete(blockedWrite);
        if (Files.exists(original)) Files.move(original, blockedWrite);
        run1.sendLine("carpet setDefault sampleExtEnabled true");
        assertTrue(run1.waitForLog("sampleExtEnabled will default to: true", 10));
        run1.sendLine("carpet setDefault sampleExtLimit 25");
        assertTrue(run1.waitForLog("sampleExtLimit will default to: 25", 10));
        // Invalid value rejected by typed validator (< 1)
        run1.sendLine("carpet sampleExtLimit 0");
        assertTrue(run1.waitForLog("Usage:", 10));
        run1.sendLine("snapshotprobe");
        assertTrue("Snapshot processing blocked the server or failed", run1.waitForLog("SNAPSHOT_READY", 20));
        run1.sendLine("samplecmd ping");
        assertTrue("Extension command failed:\n" + run1.logs(), run1.waitForLog("SAMPLECMD_PONG limit=25", 10));
        run1.sendLine("stop");
        assertEquals(0, run1.waitForExit(30));

        Path carpetConf = serverDir.resolve("world/carpet.conf");
        assertFalse(run1.logs().contains("sampleExtLimit will default to: 5"));
        String confAfterRun1 = new String(Files.readAllBytes(carpetConf), StandardCharsets.UTF_8);
        assertTrue(confAfterRun1.contains("sampleExtEnabled true"));
        assertTrue(confAfterRun1.contains("sampleExtLimit 25"));

        // Run 2: REMOVE extension -> rules & commands hidden, modify another built-in rule -> carpet.conf preserves removed ext rules!
        Files.delete(installedJar);
        ManagedServerRun run2 = startLauncher(home, false);
        assertTrue("Run 2 failed to boot:\n" + run2.logs(), run2.waitForLog("Done (", 45));
        run2.sendLine("carpet sampleExtEnabled");
        assertTrue("Removed rule still visible:\n" + run2.logs(), run2.waitForLog("Unknown setting: sampleExtEnabled", 10));
        run2.sendLine("samplecmd ping");
        assertTrue("Removed command still registered:\n" + run2.logs(), run2.waitForLog("Unknown command", 10));
        run2.sendLine("carpet setDefault pushLimit 20");
        assertTrue(run2.waitForLog("pushLimit will default to: 20", 10));
        run2.sendLine("stop");
        assertEquals(0, run2.waitForExit(30));

        String confAfterRun2 = new String(Files.readAllBytes(carpetConf), StandardCharsets.UTF_8);
        assertTrue("Lost sampleExtEnabled in carpet.conf:\n" + confAfterRun2, confAfterRun2.contains("sampleExtEnabled true"));
        assertTrue("Lost sampleExtLimit in carpet.conf:\n" + confAfterRun2, confAfterRun2.contains("sampleExtLimit 25"));
        assertTrue("Missing pushLimit 20 in carpet.conf:\n" + confAfterRun2, confAfterRun2.contains("pushLimit 20"));

        // Run 3: REINSTALL extension -> saved values automatically restored before onRulesApplied!
        Files.copy(sampleExtJar, installedJar);
        ManagedServerRun run3 = startLauncher(home, false);
        assertTrue("Run 3 failed to boot:\n" + run3.logs(), run3.waitForLog("Done (", 45));
        assertTrue("Did not restore saved rules:\n" + run3.logs(),
                run3.waitForLog("SAMPLE_RULES_APPLIED enabled=true limit=25", 10));
        assertTrue(run3.waitForLog("LIMIT_CHANGE=25 config=true", 5));
        run3.sendLine("carpet sampleExtEnabled");
        assertTrue(run3.waitForLog("sampleExtEnabled is set to: true", 10));
        run3.sendLine("carpet pushLimit");
        assertTrue(run3.waitForLog("pushLimit is set to: 20", 10));
        run3.sendLine("stop");
        assertEquals(0, run3.waitForExit(30));
    }

    @Test
    public void incompatibleBuildRejectedFailFastWithoutTouchingWorld() throws Exception {
        Path root = tmp.newFolder("bad-jar").toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        prepareServerDir(serverDir);

        Path fakeJar = serverDir.resolve("not-kisde.jar");
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(fakeJar.toFile()))) {
            jos.putNextEntry(new JarEntry("META-INF/MANIFEST.MF"));
            jos.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        writeConfig(home, serverDir, fakeJar, "fail-fast", "enabled", false);

        ManagedServerRun run = startLauncher(home, false);
        int code = run.waitForExit(20);
        assertEquals("Expected exit code 3 for incompatible build:\n" + run.logs(), 3, code);
        assertTrue(run.logs().contains("Incompatible server JAR"));
        assertFalse("world/ should not be created on rejected build", Files.exists(serverDir.resolve("world")));
    }

    @Test
    public void failedExtensionRollsBackCleanlyUnderBothPolicies() throws Exception {
        Assume.assumeNotNull(System.getProperty("mccextensions.kisdeAdapterJar"));
        Assume.assumeTrue(Files.isRegularFile(kisdeJar()));
        Path failingJar = buildFailingExtensionJar(tmp.newFolder("build-failing").toPath());

        // 1. fail-fast exits 4
        Path root1 = tmp.newFolder("fail-fast-ext").toPath();
        Path home1 = root1.resolve("mccextensions");
        Path serverDir1 = root1.resolve("server");
        prepareServerDir(serverDir1);
        writeConfig(home1, serverDir1, kisdeJar(), "fail-fast", "enabled", false);
        Files.createDirectories(home1.resolve("extensions"));
        Files.copy(failingJar, home1.resolve("extensions/failing-ext-1.0.0.jar"));

        ManagedServerRun run1 = startLauncher(home1, false);
        int exit1 = run1.waitForExit(35);
        assertEquals("Expected exit code 4 under fail-fast:\n" + run1.logs(), 4, exit1);

        // 2. isolate-optional boots cleanly with zero leaked rule or command
        Path root2 = tmp.newFolder("isolate-ext").toPath();
        Path home2 = root2.resolve("mccextensions");
        Path serverDir2 = root2.resolve("server");
        prepareServerDir(serverDir2);
        writeConfig(home2, serverDir2, kisdeJar(), "isolate-optional", "enabled", false);
        Files.createDirectories(home2.resolve("extensions"));
        Files.copy(failingJar, home2.resolve("extensions/failing-ext-1.0.0.jar"));

        ManagedServerRun run2 = startLauncher(home2, false);
        assertTrue("Server should boot under isolate-optional:\n" + run2.logs(), run2.waitForLog("Done (", 45));
        assertTrue(run2.waitForLog("COMMAND_COLLISION_REJECTED", 5));
        run2.sendLine("carpet leakedRule");
        assertTrue("Leaked rule was not rolled back:\n" + run2.logs(), run2.waitForLog("Unknown setting: leakedRule", 10));
        run2.sendLine("leakedcmd");
        assertTrue("Leaked command was not rolled back:\n" + run2.logs(), run2.waitForLog("Unknown command", 10));
        run2.sendLine("stop");
        assertEquals(0, run2.waitForExit(30));
    }

    @Test
    public void builtInRngDisabledHidesCommandAndRules() throws Exception {
        Assume.assumeNotNull(System.getProperty("mccextensions.kisdeAdapterJar"));
        Assume.assumeTrue(Files.isRegularFile(kisdeJar()));
        Path root = tmp.newFolder("rng-disabled").toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        prepareServerDir(serverDir);
        writeConfig(home, serverDir, kisdeJar(), "fail-fast", "disabled", true);

        ManagedServerRun run = startLauncher(home, false);
        assertTrue("Server failed to boot:\n" + run.logs(), run.waitForLog("Done (", 45));
        run.sendLine("carpet commandRNG");
        assertTrue("commandRNG should be hidden:\n" + run.logs(), run.waitForLog("Unknown setting: commandRNG", 10));
        run.sendLine("carpet netherRNG");
        assertTrue("netherRNG should be hidden:\n" + run.logs(), run.waitForLog("Unknown setting: netherRNG", 10));
        run.sendLine("rng getLCG");
        assertTrue("/rng command should be absent:\n" + run.logs(), run.waitForLog("Unknown command", 10));
        run.sendLine("stop");
        assertEquals(0, run.waitForExit(30));
    }

    @Test
    public void mcdrPassthroughStdinEofAndParentSigkillLeaveZeroOrphans() throws Exception {
        Assume.assumeNotNull(System.getProperty("mccextensions.kisdeAdapterJar"));
        Assume.assumeTrue(Files.isRegularFile(kisdeJar()));

        // Case A: --managed-by-external + stdin EOF (simulating MCDR pipe close) shuts down cleanly
        Path rootA = tmp.newFolder("mcdr-eof").toPath();
        Path homeA = rootA.resolve("mccextensions");
        Path serverDirA = rootA.resolve("server");
        prepareServerDir(serverDirA);
        writeConfig(homeA, serverDirA, kisdeJar(), "fail-fast", "enabled", false);

        ManagedServerRun runA = startLauncher(homeA, true);
        assertTrue("MCDR mode boot failed:\n" + runA.logs(), runA.waitForLog("Done (", 45));
        runA.closeStdin();
        assertEquals("Expected clean exit 0 on stdin EOF:\n" + runA.logs(), 0, runA.waitForExit(30));

        // Case B: Hard kill (SIGKILL) launcher -> child server watchdog shuts down with zero orphan JVM left behind!
        Path rootB = tmp.newFolder("mcdr-sigkill").toPath();
        Path homeB = rootB.resolve("mccextensions");
        Path serverDirB = rootB.resolve("server");
        int portB = prepareServerDir(serverDirB);
        writeConfig(homeB, serverDirB, kisdeJar(), "fail-fast", "enabled", false);

        ManagedServerRun runB = startLauncher(homeB, true);
        assertTrue("Boot failed before SIGKILL test:\n" + runB.logs(), runB.waitForLog("Done (", 45));
        runB.process.destroyForcibly(); // SIGKILL launcher!
        runB.process.waitFor(10, TimeUnit.SECONDS);

        // Wait up to 20s for child JVM watchdog to stop server and release TCP port
        boolean portReleased = false;
        long deadline = System.currentTimeMillis() + 20000L;
        while (System.currentTimeMillis() < deadline) {
            try (ServerSocket ss = new ServerSocket(portB)) {
                portReleased = true;
                break;
            } catch (Exception busy) {
                Thread.sleep(300L);
            }
        }
        assertTrue("Orphaned child Minecraft server still bound to port " + portB + " after launcher SIGKILL!", portReleased);
    }

    @Test
    public void firstPartyExtensionsChatBridgeBackupsAndDelegatedRng() throws Exception {
        Assume.assumeNotNull(System.getProperty("mccextensions.kisdeAdapterJar"));
        Assume.assumeTrue(Files.isRegularFile(kisdeJar()));
        Path chatBridgeJar = Paths.get("../../MCCExtensions-ChatBridge/build/libs/chatbridge-1.0.0.jar");
        Path backupsJar = Paths.get("../../MCCExtensions-Backups/build/libs/backups-1.0.0.jar");
        Path rngJar = Paths.get("../../MCCExtensions-RNG/build/libs/rng-1.0.0.jar");
        Assume.assumeTrue(Files.isRegularFile(chatBridgeJar) && Files.isRegularFile(backupsJar) && Files.isRegularFile(rngJar));

        String shaBefore = sha256(kisdeJar());

        Path root = tmp.newFolder("first-party-e2e").toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        prepareServerDir(serverDir);
        writeConfig(home, serverDir, kisdeJar(), "fail-fast", "delegated", true);

        Path extDir = home.resolve("extensions");
        Files.createDirectories(extDir);
        Files.copy(chatBridgeJar, extDir.resolve("chatbridge-1.0.0.jar"));
        Files.copy(backupsJar, extDir.resolve("backups-1.0.0.jar"));
        Files.copy(rngJar, extDir.resolve("rng-1.0.0.jar"));

        // 1. Run doctor and list via launcher CLI
        assertEquals(0, runCli(home, "doctor"));
        assertEquals(0, runCli(home, "list"));

        // 2. Boot real Kisde-Carpet with all three first-party extensions + delegated /rng
        ManagedServerRun run = startLauncher(home, false);
        assertTrue("Boot with first-party extensions failed:\n" + run.logs(), run.waitForLog("Done (", 45));

        run.sendLine("chatbridge status");
        assertTrue("ChatBridge status missing:\n" + run.logs(), run.waitForLog("[ChatBridge] enabled=false", 10));

        run.sendLine("backup make e2e-test");
        assertTrue("Backups make failed:\n" + run.logs(), run.waitForLog("[Backups] Created backup slot:", 15));

        run.sendLine("rng setSeed 777");
        assertTrue("Delegated RNG setSeed failed:\n" + run.logs(), run.waitForLog("[RNG-Ext] RNG seed set to 777", 10));

        run.sendLine("rng status");
        assertTrue("Delegated RNG status failed:\n" + run.logs(), run.waitForLog("[RNG-Ext] setSeed=777", 10));

        run.sendLine("stop");
        assertEquals("Expected clean exit 0:\n" + run.logs(), 0, run.waitForExit(30));

        // 3. Server JAR checksum unchanged
        assertEquals(shaBefore, sha256(kisdeJar()));
    }

    @Test
    public void betterPerformancePreservesVanillaRulesAndTransfers() throws Exception {
        Assume.assumeNotNull(System.getProperty("mccextensions.kisdeAdapterJar"));
        Assume.assumeTrue(Files.isRegularFile(kisdeJar()));
        Path root = tmp.newFolder("betterperformance").toPath();
        Path home = root.resolve("mccextensions");
        Path server = root.resolve("server");
        prepareServerDir(server);
        writeConfig(home, server, kisdeJar(), "fail-fast", "enabled", true);
        Files.createDirectories(home.resolve("extensions"));
        Files.copy(Paths.get(System.getProperty("betterPerformanceJar")), home.resolve("extensions/BetterPerformance.jar"));
        Path conf = server.resolve("world/carpet.conf");
        Files.createDirectories(conf.getParent());
        byte[] original = "# keep operator settings\npushLimit 12\n".getBytes(StandardCharsets.UTF_8);
        Files.write(conf, original);
        ManagedServerRun run = startLauncher(home, false);
        try {
            boolean ready = run.waitForLog("Done (", 45);
            assertTrue(run.logs(), ready);
            assertTrue(run.logs(), run.logs().contains("BetterPerformance enabled allocation optimizations"));
            for (String option : Arrays.asList("enable false", "LightOptimization false", "enable true",
                    "all false", "all true")) {
                run.sendLine("BetterPerformance " + option);
                assertTrue(run.logs(), run.waitForLog("BetterPerformance " + option.replace(' ', '='), 5));
            }
            for (String rule : Arrays.asList("redstoneDustAlgorithm", "optimizedTileEntities", "newLight",
                    "optimizedTileEntityRemoval", "optimizedDespawnRange")) {
                run.sendLine("carpet " + rule);
                String value = rule.equals("redstoneDustAlgorithm") ? "vanilla" : "false";
                assertTrue(run.logs(), run.waitForLog(rule + " is set to: " + value, 5));
            }
            run.sendLine("chunk load 1000 0");
            run.sendLine("chunk load 1001 0");
            run.sendLine("setblock 16008 65 8 chest");
            run.sendLine("setblock 16008 66 8 hopper 0 replace {Items:[{Slot:4b,id:\"minecraft:stone\",Count:1b}]}");
            run.sendLine("fill 16014 64 8 16016 64 8 stone");
            run.sendLine("setblock 16016 65 8 piston 5");
            run.sendLine("setblock 16015 65 8 redstone_wire");
            run.sendLine("chunk unload 1001 0");
            assertTrue(run.logs(), run.waitForLog("Chunk is queue to unload", 5));
            awaitBlock(run, "16016 65 8 piston", "Cannot test for block outside of the world");
            run.sendLine("setblock 16014 65 8 redstone_block");
            awaitBlock(run, "16017 65 8 piston_head", "Successfully found the block at 16017, 65, 8");
            awaitBlock(run, "16008 65 8 chest -1 {Items:[{id:\"minecraft:stone\",Count:1b}]}",
                    "Successfully found the block at 16008, 65, 8");
            assertFalse(run.logs(), run.logs().contains("Failed transforming"));
            assertFalse(run.logs(), run.logs().contains("Skipping allocation optimization"));
        } finally {
            run.sendLine("stop");
            assertEquals(0, run.waitForExit(30));
        }
        assertArrayEquals(original, Files.readAllBytes(conf));
    }

    private static void awaitBlock(ManagedServerRun run, String query, String expected) throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            run.sendLine("testforblock " + query);
            if (run.waitForLog(expected, 1)) return;
        }
        fail(run.logs());
    }

    private int runCli(Path home, String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(java8Bin());
        cmd.add("-jar");
        cmd.add(launcherJar().toAbsolutePath().toString());
        cmd.add("--home");
        cmd.add(home.toAbsolutePath().toString());
        Collections.addAll(cmd, args);
        Process p = new ProcessBuilder(cmd).directory(home.toFile()).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = br.readLine()) != null) out.append(l).append('\n');
        }
        int code = p.waitFor();
        if (code != 0) {
            System.err.println("CLI failed (" + Arrays.toString(args) + "):\n" + out);
        }
        return code;
    }

    // ===== Helpers =====

    private int prepareServerDir(Path serverDir) throws Exception {
        Files.createDirectories(serverDir);
        Files.write(serverDir.resolve("eula.txt"), "eula=true\n".getBytes(StandardCharsets.UTF_8));
        int freePort;
        try (ServerSocket ss = new ServerSocket(0)) {
            freePort = ss.getLocalPort();
        }
        String props = "server-port=" + freePort + "\n"
                + "online-mode=false\n"
                + "level-type=FLAT\n"
                + "spawn-protection=0\n"
                + "max-tick-time=60000\n"
                + "view-distance=3\n"
                + "enable-snooper=false\n";
        Files.write(serverDir.resolve("server.properties"), props.getBytes(StandardCharsets.UTF_8));
        return freePort;
    }

    private void writeConfig(Path home, Path serverDir, Path jar, String failurePolicy,
                             String rngMode, boolean verifyBytecode) throws Exception {
        Files.createDirectories(home);
        for (String key : new String[]{"kisdeAdapterJar", "gnembonAdapterJar"}) {
            String adapter = System.getProperty("mccextensions." + key);
            if (adapter != null) {
                Path source = Paths.get(adapter);
                Path target = Files.createDirectories(home.resolve("adapters")).resolve(source.getFileName());
                Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        String cfg = "schemaVersion: 1\n"
                + "server:\n"
                + "  directory: \"" + serverDir.toAbsolutePath() + "\"\n"
                + "  jar: \"" + jar.toAbsolutePath() + "\"\n"
                + "  args: [\"nogui\"]\n"
                + "jvm:\n"
                + "  javaExecutable: \"" + java8Bin() + "\"\n"
                + "  minMemory: \"256M\"\n"
                + "  maxMemory: \"512M\"\n"
                + "  extraArgs: []\n"
                + "adapter:\n"
                + "  id: \"auto\"\n"
                + "  strictVerification: true\n"
                + "  verifyBytecode: " + verifyBytecode + "\n"
                + "  syncExtensionRulesToClient: true\n"
                + "extensions:\n"
                + "  directory: \"extensions\"\n"
                + "  configDirectory: \"config\"\n"
                + "  failurePolicy: \"" + failurePolicy + "\"\n"
                + "features:\n"
                + "  builtIn:\n"
                + "    rng: \"" + rngMode + "\"\n"
                + "lifecycle:\n"
                + "  gracefulShutdownTimeoutSeconds: 20\n"
                + "  forceKillGraceSeconds: 5\n"
                + "  stdinEofStopsServer: true\n"
                + "  passthroughLogs: true\n";
        Files.write(home.resolve("config.yml"), cfg.getBytes(StandardCharsets.UTF_8));
    }

    private ManagedServerRun startLauncher(Path home, boolean managedByExternal) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(java8Bin());
        cmd.add("-jar");
        cmd.add(launcherJar().toAbsolutePath().toString());
        cmd.add("run");
        cmd.add("--home");
        cmd.add(home.toAbsolutePath().toString());
        if (managedByExternal) {
            cmd.add("--managed-by-external");
        }
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(home.toFile());
        pb.redirectErrorStream(true);
        return new ManagedServerRun(pb.start());
    }

    private ManagedServerRun startDirectServer(Path serverDir, Path jar) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(java8Bin(), "-Xms256M", "-Xmx512M", "-jar", jar.toAbsolutePath().toString(), "nogui");
        pb.directory(serverDir.toFile());
        pb.redirectErrorStream(true);
        return new ManagedServerRun(pb.start());
    }

    private Path buildSampleExtensionJar(Path workDir) throws Exception {
        String source = "package com.test.sample;\n"
                + "import dev.mccextensions.api.*;\n"
                + "import dev.mccextensions.api.command.*;\n"
                + "import dev.mccextensions.api.rule.*;\n"
                + "public class SampleExtension implements Extension {\n"
                + "  private RuleHandle<Boolean> enabled;\n"
                + "  private RuleHandle<Integer> limit;\n"
                + "  private ExtensionContext context;\n"
                + "  public void onInitialize(ExtensionContext ctx) {\n"
                + "    context = ctx;\n"
                + "    try { ctx.lifecycle().requestStagedRestore(ctx.dataDirectory().resolve(\"disabled.zip\"), \"world\", true);\n"
                + "      throw new AssertionError(\"Disabled restore was accepted\"); } catch (IllegalStateException expected) {}\n"
                + "    try { Class.forName(\"fixture.shared.Provider\"); } catch (ClassNotFoundException e) { throw new AssertionError(e); }\n"
                + "    try { ctx.rules().register(RuleDefinition.integer(\"pushLimit\", 42).desc(\"collision\").build());\n"
                + "      throw new AssertionError(\"Built-in rule was replaced\"); } catch (IllegalStateException expected) {}\n"
                + "    enabled = ctx.rules().register(RuleDefinition.bool(\"sampleExtEnabled\", false)\n"
                + "      .desc(\"Sample boolean rule\").categories(RuleCategoryTag.FEATURE).tags(\"sample\").build());\n"
                + "    limit = ctx.rules().register(RuleDefinition.integer(\"sampleExtLimit\", 10)\n"
                + "      .desc(\"Sample int rule\").options(5, 10, 25)\n"
                + "      .validator((c, v) -> v >= 1 ? ValidationResult.accept() : ValidationResult.reject(\"must be >= 1\")).build());\n"
                + "    limit.onChange((c, old, val) -> System.out.println(\"LIMIT_CHANGE=\" + val + \" config=\" + c.fromConfig()));\n"
                + "    ctx.commands().register(CommandSpec.builder(\"snapshotprobe\").executor(c -> {\n"
                + "      ctx.worldSave().withConsistentSnapshotAsync(copy -> {\n"
                + "        if (!java.nio.file.Files.isRegularFile(copy.resolve(\"level.dat\"))) throw new AssertionError();\n"
                + "        ctx.server().runOnMainThread(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);\n"
                + "      }).whenComplete((v, error) -> { if (error == null) System.out.println(\"SNAPSHOT_READY\");\n"
                + "        else error.printStackTrace(); });\n"
                + "    }).build());\n"
                + "    ctx.commands().register(CommandSpec.builder(\"samplecmd\")\n"
                + "      .usage(\"/samplecmd ping\").permissionRule(\"sampleExtEnabled\")\n"
                + "      .executor(c -> c.messages().send(c.sender(), TextComponent.plain(\"SAMPLECMD_PONG limit=\" + limit.get()))).build());\n"
                + "  }\n"
                + "  public void onRulesApplied(RuleSnapshot snap) {\n"
                + "    if (context.rules().hasRule(\"afterCapture\") && !snap.allValues().containsKey(\"afterCapture\"))\n"
                + "      System.out.println(\"SHARED_RULE_SNAPSHOT\");\n"
                + "    System.out.println(\"SAMPLE_RULES_APPLIED enabled=\" + enabled.get() + \" limit=\" + limit.get());\n"
                + "  }\n"
                + "}\n";
        String meta = "{\"schemaVersion\":1,\"id\":\"sample-ext\",\"name\":\"SampleExt\",\"version\":\"1.0.0\","
                + "\"javaVersion\":8,\"entrypoint\":\"com.test.sample.SampleExtension\",\"apiVersion\":\"^1.0.0\","
                + "\"dependencies\":{\"optional\":{\"shared\":\"^1.0.0\"}},"
                + "\"adapters\":{\"kisde-carpet-1.12.2\":\"^1.0.0\"},\"capabilities\":{\"required\":[\"carpet.rules\",\"commands\"]}}";
        return compileExtensionJar(workDir, "com/test/sample/SampleExtension.java", source, meta, "sample-ext-1.0.0.jar");
    }

    private Path buildFailingExtensionJar(Path workDir) throws Exception {
        String source = "package com.test.failing;\n"
                + "import dev.mccextensions.api.*;\n"
                + "import dev.mccextensions.api.command.*;\n"
                + "import dev.mccextensions.api.rule.*;\n"
                + "public class FailingExtension implements Extension {\n"
                + "  public void onInitialize(ExtensionContext ctx) {\n"
                + "    ctx.rules().register(RuleDefinition.bool(\"leakedRule\", false).desc(\"Should rollback\").build());\n"
                + "    ctx.commands().register(CommandSpec.builder(\"leakedcmd\").executor(c -> {}).build());\n"
                + "    try { ctx.commands().register(CommandSpec.builder(\"list\").executor(c -> {}).build()); }\n"
                + "    catch (RuntimeException expected) { System.out.println(\"COMMAND_COLLISION_REJECTED\"); }\n"
                + "    throw new IllegalStateException(\"Intentional mid-init failure\");\n"
                + "  }\n"
                + "}\n";
        String meta = "{\"schemaVersion\":1,\"id\":\"failing-ext\",\"name\":\"FailingExt\",\"version\":\"1.0.0\","
                + "\"javaVersion\":8,\"entrypoint\":\"com.test.failing.FailingExtension\",\"apiVersion\":\"^1.0.0\"}";
        return compileExtensionJar(workDir, "com/test/failing/FailingExtension.java", source, meta, "failing-ext-1.0.0.jar");
    }

    private Path compileExtensionJar(Path workDir, String relJavaPath, String javaSource, String metaJson, String jarName) throws Exception {
        Path srcFile = workDir.resolve("src").resolve(relJavaPath);
        Path classesDir = workDir.resolve("classes");
        Files.createDirectories(srcFile.getParent());
        Files.createDirectories(classesDir);
        Files.write(srcFile, javaSource.getBytes(StandardCharsets.UTF_8));

        // Compile using javac from Java 8 JDK so classfile major version is 52
        Path javac8 = Paths.get(java8Bin()).resolveSibling("javac");
        Process p = new ProcessBuilder(
                javac8.toString(),
                "-source", "8", "-target", "8",
                "-cp", apiJar().toAbsolutePath().toString(),
                "-d", classesDir.toAbsolutePath().toString(),
                srcFile.toAbsolutePath().toString()
        ).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = br.readLine()) != null) out.append(l).append('\n');
        }
        assertEquals("javac8 failed:\n" + out, 0, p.waitFor());

        Path jarOut = workDir.resolve(jarName);
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarOut.toFile()))) {
            jos.putNextEntry(new JarEntry("mccextension.json"));
            jos.write(metaJson.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();

            Files.walk(classesDir).filter(Files::isRegularFile).forEach(cls -> {
                try {
                    String entry = classesDir.relativize(cls).toString().replace('\\', '/');
                    jos.putNextEntry(new JarEntry(entry));
                    jos.write(Files.readAllBytes(cls));
                    jos.closeEntry();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        return jarOut;
    }

    private static String sha256(Path file) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static final class ManagedServerRun {
        final Process process;
        final List<String> lines = new CopyOnWriteArrayList<>();

        ManagedServerRun(Process process) {
            this.process = process;
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String l;
                    while ((l = br.readLine()) != null) {
                        lines.add(l);
                    }
                } catch (Exception ignored) {
                }
            }, "IT-LogReader");
            reader.setDaemon(true);
            reader.start();
        }

        boolean waitForLog(String substring, int timeoutSeconds) throws InterruptedException {
            long end = System.currentTimeMillis() + timeoutSeconds * 1000L;
            while (System.currentTimeMillis() < end) {
                for (String l : lines) {
                    if (l.contains(substring)) return true;
                }
                if (!process.isAlive()) break;
                Thread.sleep(100L);
            }
            for (String l : lines) {
                if (l.contains(substring)) return true;
            }
            return false;
        }

        void sendLine(String cmd) throws Exception {
            OutputStream os = process.getOutputStream();
            os.write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
        }

        void closeStdin() throws Exception {
            process.getOutputStream().close();
        }

        int waitForExit(int timeoutSeconds) throws Exception {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                fail("Process timed out after " + timeoutSeconds + "s:\n" + logs());
            }
            return process.exitValue();
        }

        String logs() {
            return String.join("\n", lines);
        }
    }
}
