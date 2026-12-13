package dev.mccextensions.launcher;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class LauncherTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void configDefaultRoundTripAndPathResolution() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path home = root.resolve("mccextensions");
        Path cfgFile = home.resolve("config.yml");
        LauncherConfig.writeDefaultConfig(cfgFile);
        LauncherConfig cfg = LauncherConfig.load(cfgFile);
        assertEquals(root.resolve("server"), cfg.resolveServerDir(home));
        assertEquals(root.resolve("server/server.jar"), cfg.resolveServerJar(home));
        assertTrue(cfg.builtInFeatures.isEmpty());
    }

    @Test
    public void stagedRestoreExtractsSafelyAndBacksUpExistingWorld() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        Path worldDir = serverDir.resolve("world");
        Files.createDirectories(worldDir);
        Files.write(worldDir.resolve("level.dat"), "old-world".getBytes(StandardCharsets.UTF_8));

        byte[] restored = levelData();
        Path archive = root.resolve("backup.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(archive.toFile()))) {
            zos.putNextEntry(new ZipEntry("level.dat"));
            zos.write(restored);
            zos.closeEntry();
        }

        String manifest = "{\"backupArchive\":\"" + serverDir.relativize(archive) + "\",\"worldFolderName\":\"world\",\"createPreRestoreBackup\":true}";
        Files.write(serverDir.resolve(StagedRestoreExecutor.MANIFEST_FILE), manifest.getBytes(StandardCharsets.UTF_8));

        try (java.nio.channels.FileChannel held = StagedRestoreExecutor.lock(serverDir.resolve(".mccextensions.lock"))) {
            assertThrows(java.io.IOException.class, () -> StagedRestoreExecutor.applyPendingRestore(home, serverDir));
            assertTrue(StagedRestoreExecutor.hasPendingRestore(serverDir));
            assertEquals("old-world", new String(Files.readAllBytes(worldDir.resolve("level.dat")), StandardCharsets.UTF_8));
        }
        assertTrue(StagedRestoreExecutor.applyPendingRestore(home, serverDir));
        assertArrayEquals(restored, Files.readAllBytes(worldDir.resolve("level.dat")));
        assertFalse(StagedRestoreExecutor.hasPendingRestore(serverDir));
        assertTrue(Files.isDirectory(home.resolve("rollback")));
    }

    public static class Demo implements dev.mccextensions.api.Extension {
        public void onInitialize(dev.mccextensions.api.ExtensionContext context) {}
    }

    private Path entryJar(Class<?> type) throws Exception {
        Path root = tmp.newFolder().toPath();
        Path jar = root.resolve("demo-1.0.0.jar");
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jar.toFile()))) {
            jos.putNextEntry(new JarEntry("mccextension.json"));
            String meta = "{\"schemaVersion\":1,\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0.0\","
                    + "\"javaVersion\":8,\"entrypoint\":\"" + type.getName() + "\",\"apiVersion\":\"^1.0.0\"}";
            jos.write(meta.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
            jos.putNextEntry(new JarEntry(type.getName().replace('.', '/') + ".class"));
            try (java.io.InputStream in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
                byte[] bytes = new byte[4096];
                int count;
                while ((count = in.read(bytes)) != -1) jos.write(bytes, 0, count);
            }
            jos.closeEntry();
        }
        return jar;
    }

    @Test
    public void verifyJarAndListExtensionsInspectLocalJars() throws Exception {
        Path jar = entryJar(Demo.class);
        assertEquals("demo", Main.verifyExtensionJar(jar).id());
        assertEquals(0, Main.execute(new String[]{"verify-jar", jar.toString()}));
    }

    @Test
    public void rejectsMissingEntrypoint() throws Exception {
        Path file = tmp.newFile("empty.jar").toPath();
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(file))) {
            jar.putNextEntry(new JarEntry("mccextension.json"));
            jar.write("{\"id\":\"demo\",\"name\":\"Demo\",\"entrypoint\":\"a.B\",\"version\":\"1.0.0\",\"apiVersion\":\"*\"}"
                    .getBytes(StandardCharsets.UTF_8));
        }
        assertThrows(IllegalStateException.class, () -> Main.verifyExtensionJar(file));
    }

    @Test
    public void invalidConfigDoesNotDisableChecks() throws Exception {
        Path file = tmp.newFile("config.yml").toPath();
        for (String yaml : new String[]{"schemaVersion: 55", "extensions:\n  failurePolicy: fail-fats",
                "adapter:\n  strictVerification: ture", "lifecycle:\n  forceKillGraceSeconds: -1"}) {
            Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
            assertThrows(IllegalArgumentException.class, () -> LauncherConfig.load(file));
        }
    }

    private static byte[] levelData() throws Exception {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(new java.util.zip.GZIPOutputStream(buffer))) {
            out.writeByte(10);
            out.writeUTF("");
            out.writeByte(10);
            out.writeUTF("Data");
            out.writeByte(8);
            out.writeUTF("LevelName");
            out.writeUTF("restored-world");
            out.writeShort(0);
        }
        return buffer.toByteArray();
    }

    @Test
    public void rejectsInvalidAndTruncatedLevelData() throws Exception {
        Path file = tmp.newFile("level.dat").toPath();
        byte[] valid = levelData();
        for (byte[] invalid : new byte[][]{{0}, java.util.Arrays.copyOf(valid, valid.length - 3)}) {
            Files.write(file, invalid);
            assertThrows(java.io.IOException.class, () -> LevelData.validate(file));
        }
    }

    @Test
    public void consoleInputFollowsRestartAndEof() throws Exception {
        java.io.PipedInputStream input = new java.io.PipedInputStream();
        java.io.PipedOutputStream writer = new java.io.PipedOutputStream(input);
        java.io.ByteArrayOutputStream first = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream second = new java.io.ByteArrayOutputStream();
        java.util.concurrent.CountDownLatch stopped = new java.util.concurrent.CountDownLatch(1);
        try (ConsoleInput console = new ConsoleInput(input, true)) {
            console.attach(first, () -> fail("Stopped old child"));
            console.detach();
            writer.write("stop\n".getBytes(StandardCharsets.UTF_8));
            writer.close();
            console.attach(second, stopped::countDown);
            assertTrue(stopped.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0, first.size());
            assertEquals("stop\n", second.toString("UTF-8"));
        }
    }

    @Test
    public void rejectQuotedBackupFlag() throws Exception {
        Path dir = tmp.newFolder().toPath();
        Path manifest = dir.resolve(StagedRestoreExecutor.MANIFEST_FILE);
        Files.write(manifest, "{\"backupArchive\":\"x\",\"createPreRestoreBackup\":\"true\"}".getBytes(StandardCharsets.UTF_8));
        Exception error = assertThrows(java.io.IOException.class, () -> StagedRestoreExecutor.applyWhileLocked(dir, dir));
        assertTrue(error.getMessage().contains("createPreRestoreBackup"));
        assertTrue(Files.exists(manifest));
    }

    @Test
    public void retainInvalidManifest() throws Exception {
        Path dir = tmp.newFolder().toPath();
        Path manifest = dir.resolve(StagedRestoreExecutor.MANIFEST_FILE);
        Files.write(manifest, "{}".getBytes(StandardCharsets.UTF_8));
        assertThrows(java.io.IOException.class, () -> StagedRestoreExecutor.applyWhileLocked(dir, dir));
        assertTrue(Files.exists(manifest));
    }

    @Test
    public void rejectWrongConfigTypes() throws Exception {
        Path file = tmp.newFile().toPath();
        for (String input : new String[]{"extensions: invalid", "jvm:\n  extraArgs: -Xmx128M", "server:\n  args: nogui"}) {
            Files.write(file, input.getBytes(StandardCharsets.UTF_8));
            assertThrows(IllegalArgumentException.class, () -> LauncherConfig.load(file));
        }
    }

    @Test
    public void rejectNonExtensionEntrypoint() throws Exception {
        Path jar = entryJar(LauncherTest.class);
        assertThrows(IllegalStateException.class, () -> Main.verifyExtensionJar(jar));
    }

    @Test
    public void lockedHomeBlocksExtraction() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path jar = Files.createDirectories(home.resolve("runtime")).resolve("mccextensions-api.jar");
        Files.write(jar, new byte[]{1});
        try (java.nio.channels.FileChannel lock = StagedRestoreExecutor.lock(home.resolve("cache/server.lock"))) {
            assertThrows(java.io.IOException.class, () -> RuntimeExtractor.ensureExtracted(home));
            assertArrayEquals(new byte[]{1}, Files.readAllBytes(jar));
        }
    }

    @Test
    public void rejectInvalidWorldFolders() throws Exception {
        Path dir = tmp.newFolder().toPath();
        Path manifest = dir.resolve(StagedRestoreExecutor.MANIFEST_FILE);
        for (String value : new String[]{"false", "null", "\"  \""}) {
            String json = "{\"backupArchive\":\"x\",\"worldFolderName\":" + value + "}";
            Files.write(manifest, json.getBytes(StandardCharsets.UTF_8));
            Exception error = assertThrows(java.io.IOException.class, () -> StagedRestoreExecutor.applyWhileLocked(dir, dir));
            assertTrue(error.getMessage().contains("worldFolderName"));
            assertTrue(Files.exists(manifest));
        }
    }

    @Test
    public void restoreAcrossFileStores() throws Exception {
        Path server = tmp.newFolder().toPath();
        Path other = java.nio.file.Paths.get("/dev/shm");
        org.junit.Assume.assumeTrue(Files.isDirectory(other) && Files.isWritable(other)
                && !Files.getFileStore(other).equals(Files.getFileStore(server)));
        Path home = Files.createTempDirectory(other, "mcce-test-");
        try {
            Files.createDirectories(server.resolve("world"));
            Files.createFile(server.resolve("world/old"));
            Path archive = server.resolve("backup.zip");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
                zip.putNextEntry(new ZipEntry("level.dat"));
                zip.write(levelData());
            }
            String json = "{\"backupArchive\":\"" + archive + "\"}";
            Files.write(server.resolve(StagedRestoreExecutor.MANIFEST_FILE), json.getBytes(StandardCharsets.UTF_8));
            assertTrue(StagedRestoreExecutor.applyWhileLocked(home, server));
            assertTrue(Files.exists(server.resolve("world/level.dat")));
            try (java.util.stream.Stream<Path> backups = Files.list(server.resolve(".mccextensions-rollback"))) {
                assertTrue(backups.anyMatch(p -> Files.exists(p.resolve("old"))));
            }
        } finally {
            Files.deleteIfExists(home.resolve("rollback"));
            Files.deleteIfExists(home);
        }
    }

    @Test
    public void resolveRelativeJavaExecutable() throws Exception {
        Path cwd = java.nio.file.Paths.get("").toAbsolutePath();
        Path exe = java.nio.file.Paths.get(System.getProperty("java.home"), "bin", "java");
        String resolved = Java8Locator.resolveJava8(cwd.relativize(exe).toString(), true);
        assertTrue(java.nio.file.Paths.get(resolved).isAbsolute());
        assertTrue(Files.isSameFile(exe, java.nio.file.Paths.get(resolved)));
    }

    @Test
    public void invalidArgumentsReturnUsageStatus() throws Exception {
        assertEquals(2, Main.execute(new String[]{"list", "--config"}));
        assertEquals(2, Main.execute(new String[]{"list", "--home", "--version"}));
        assertEquals(2, Main.execute(new String[]{"run", "--typo"}));
        assertEquals(2, Main.execute(new String[]{"list", "unused"}));
    }

    @Test
    public void explicitConfigMustExist() throws Exception {
        Path home = tmp.newFolder().toPath();
        assertEquals(2, Main.execute(new String[]{"list", "--config", home.resolve("missing.yml").toString()}));
        assertEquals(0, Main.execute(new String[]{"list", "--home", home.toString()}));
    }

    @Test
    public void invalidConfigExitCode() throws Exception {
        Path file = tmp.newFile().toPath();
        Files.write(file, "schemaVersion: 8".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, Main.execute(new String[]{"list", "--config", file.toString()}));
    }

    @Test
    public void verifyWithBrokenHomeConfig() throws Exception {
        Path home = tmp.newFolder().toPath();
        Files.write(home.resolve("config.yml"), "schemaVersion: 8".getBytes(StandardCharsets.UTF_8));
        assertEquals(0, Main.execute(new String[]{"--home", home.toString(), "verify-jar", entryJar(Demo.class).toString()}));
    }

    @Test
    public void invalidArgumentItemsIncludeIndex() throws Exception {
        Path file = tmp.newFile().toPath();
        for (String item : new String[]{"null", "[nogui]", "{bad: value}"}) {
            Files.write(file, ("server:\n  args: [first, " + item + "]").getBytes(StandardCharsets.UTF_8));
            Exception error = assertThrows(IllegalArgumentException.class, () -> LauncherConfig.load(file));
            assertTrue(error.getMessage().contains("args[1]"));
        }
    }

    @Test
    public void scanContinuesAfterMalformedProvider() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path adapters = Files.createDirectory(home.resolve("adapters"));
        for (String name : new String[]{"first", "second"}) {
            try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(adapters.resolve(name + ".jar")))) {
                jar.putNextEntry(new JarEntry("META-INF/services/dev.mccextensions.api.adapter.ServerAdapter"));
                jar.write(("missing." + name).getBytes(StandardCharsets.UTF_8));
            }
        }
        ChildProcessSupervisor supervisor = new ChildProcessSupervisor(home, new LauncherConfig(), false, false);
        assertNull(supervisor.selectAdapter(home.resolve("server.jar")));
        String log = new String(Files.readAllBytes(home.resolve("logs/launcher.log")), StandardCharsets.UTF_8);
        assertTrue(log.contains("first.jar"));
        assertTrue(log.contains("second.jar"));
    }

    @Test
    public void restorePreservesRegularFileTargets() throws Exception {
        Path server = tmp.newFolder().toPath();
        Path target = Files.write(server.resolve("existing"), new byte[]{1, 2});
        Path archive = tmp.newFile("world.zip").toPath();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("level.dat"));
            zip.write(levelData());
        }
        String request = "{\"backupArchive\":\"" + archive + "\",\"worldFolderName\":\"existing\",\"createPreRestoreBackup\":false}";
        Files.write(server.resolve(StagedRestoreExecutor.MANIFEST_FILE), request.getBytes(StandardCharsets.UTF_8));
        assertThrows(java.io.IOException.class, () -> StagedRestoreExecutor.applyPendingRestore(server, server));
        assertArrayEquals(new byte[]{1, 2}, Files.readAllBytes(target));
        assertTrue(StagedRestoreExecutor.hasPendingRestore(server));
    }

    @Test
    public void duplicateConfigKeysFail() throws Exception {
        Path cfg = tmp.newFile().toPath();
        for (String yaml : new String[]{"lifecycle:\n  stagedRestoreEnabled: false\nlifecycle:\n  stdinEofStopsServer: false",
                "server:\n  directory: one\n  directory: two"}) {
            Files.write(cfg, yaml.getBytes(StandardCharsets.UTF_8));
            assertThrows(org.yaml.snakeyaml.error.YAMLException.class, () -> LauncherConfig.load(cfg));
        }
    }

    @Test
    public void scalarSettingsRejectMapsAndLists() throws Exception {
        Path cfg = tmp.newFile().toPath();
        for (String yaml : new String[]{"server:\n  directory: [prod]", "jvm:\n  maxMemory: {size: 2G}",
                "features:\n  builtIn:\n    other: [value]"}) {
            Files.write(cfg, yaml.getBytes(StandardCharsets.UTF_8));
            assertThrows(IllegalArgumentException.class, () -> LauncherConfig.load(cfg));
        }
    }

    @Test
    public void versionProbeRequiresSuccessfulTimelyExit() throws Exception {
        org.junit.Assume.assumeTrue(Files.isExecutable(java.nio.file.Paths.get("/bin/sh")));
        Path probe = tmp.newFile("probe").toPath();
        String banner = "#!/bin/sh\necho 'java version \"1.8.0_999\"'\n";
        Files.write(probe, (banner + "exit 7\n").getBytes(StandardCharsets.UTF_8));
        org.junit.Assume.assumeTrue(probe.toFile().setExecutable(true));
        assertNull(Java8Locator.detectVersion(probe.toString()));
        Files.write(probe, (banner + "exec sleep 5\n").getBytes(StandardCharsets.UTF_8));
        assertNull(Java8Locator.detectVersion(probe.toString(), 150));
    }

    @Test
    public void doctorRejectsMissingServerBeforeAdapterSelection() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path server = home.resolve("server");
        String[] args = {"doctor", "--home", home.toString(), "--server-dir", server.toString()};
        assertEquals(2, Main.execute(args));
        Files.createDirectory(server);
        assertEquals(2, Main.execute(args));
    }

    @Test
    public void configDirectoryIsNotAnAbsentConfig() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path config = Files.createDirectory(home.resolve("config.yml"));
        assertThrows(java.io.IOException.class, () -> LauncherConfig.load(config));
        for (String command : new String[]{"init", "list", "run"}) {
            assertEquals(2, Main.execute(new String[]{command, "--home", home.toString()}));
        }
        assertTrue(Files.isDirectory(config));
    }

    @Test
    public void doctorReturnsConfigurationErrorForMissingJava() throws Exception {
        Path home = tmp.newFolder().toPath();
        Files.createFile(home.resolve("server.jar"));
        Files.write(home.resolve("config.yml"), "jvm:\n  javaExecutable: ./absent-java-fixture\n"
                .getBytes(StandardCharsets.UTF_8));
        assertEquals(2, Main.execute(new String[]{"doctor", "--home", home.toString(),
                "--server-dir", home.toString()}));
    }

    @Test
    public void doctorUsesOneVersionProbe() throws Exception {
        org.junit.Assume.assumeTrue(Files.isExecutable(java.nio.file.Paths.get("/bin/sh")));
        Path home = tmp.newFolder().toPath();
        Path executable = home.resolve("probe");
        Files.write(executable, ("#!/bin/sh\necho run >> \"$0.calls\"\necho 'java version \"1.8.0_111\"'\n")
                .getBytes(StandardCharsets.UTF_8));
        org.junit.Assume.assumeTrue(executable.toFile().setExecutable(true));
        Files.createFile(home.resolve("server.jar"));
        Files.write(home.resolve("config.yml"), ("jvm:\n  javaExecutable: \"" + executable + "\"\n")
                .getBytes(StandardCharsets.UTF_8));
        assertEquals(3, Main.execute(new String[]{"doctor", "--home", home.toString(),
                "--server-dir", home.toString()}));
        assertFalse(Files.exists(home.resolve("runtime")));
        assertEquals(1, Files.readAllLines(home.resolve("probe.calls")).size());
    }

    @Test
    public void rejectUnknownCoreKeysButKeepAdapterFeaturesOpen() throws Exception {
        Path file = tmp.newFile().toPath();
        Files.write(file, "lifecycle:\n  stagedRestoreEnable: false".getBytes(StandardCharsets.UTF_8));
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> LauncherConfig.load(file));
        assertTrue(failure.getMessage().contains("lifecycle.stagedRestoreEnable"));
        Files.write(file, "features:\n  builtIn:\n    custom: enabled".getBytes(StandardCharsets.UTF_8));
        assertEquals("enabled", LauncherConfig.load(file).builtInFeatures.get("custom"));
    }

    @Test
    public void explicitNullIsNotAnOmittedScalarSetting() throws Exception {
        Path file = tmp.newFile().toPath();
        for (String yaml : new String[]{"server:\n  jar: null", "extensions:\n  failurePolicy: ~",
                "features:\n  builtIn:\n    custom: null"}) {
            Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
            assertThrows(IllegalArgumentException.class, () -> LauncherConfig.load(file));
        }
        Files.write(file, "server: {}".getBytes(StandardCharsets.UTF_8));
        assertEquals("server.jar", LauncherConfig.load(file).serverJar);
    }

    @Test
    public void preserveArgumentSpellingAcrossYamlTypeInference() throws Exception {
        Path file = tmp.newFile().toPath();
        String yaml = "server:\n  args: [on, off, 001, 1.00, 'null']\njvm:\n  extraArgs: [yes, 012]";
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        LauncherConfig cfg = LauncherConfig.load(file);
        assertEquals(java.util.Arrays.asList("on", "off", "001", "1.00", "null"), cfg.serverArgs);
        assertEquals(java.util.Arrays.asList("yes", "012"), cfg.extraJvmArgs);
    }

    @Test
    public void rejectsUnrepresentableJavaAgentPaths() throws Exception {
        Path home = tmp.newFolder("eq=home").toPath();
        assertEquals(2, Main.execute(new String[]{"run", "--home", home.toString()}));
        assertFalse(Files.exists(home.resolve("runtime")));
    }

    @Test
    public void preservesScalarPathSpelling() throws Exception {
        Path file = tmp.newFile().toPath();
        Files.write(file, "server:\n  directory: on\n  jar: 001\n".getBytes(StandardCharsets.UTF_8));
        LauncherConfig config = LauncherConfig.load(file);
        assertEquals("on", config.serverDirectory);
        assertEquals("001", config.serverJar);
    }

    @Test
    public void listRejectsRegularFileAsDirectory() throws Exception {
        Path home = tmp.newFolder().toPath();
        Files.createFile(home.resolve("extensions"));
        assertEquals(2, Main.execute(new String[]{"list", "--home", home.toString()}));
    }

    @Test
    public void listSignalsInvalidJars() throws Exception {
        Path home = tmp.newFolder().toPath();
        Files.createFile(Files.createDirectory(home.resolve("extensions")).resolve("broken.JAR"));
        assertEquals(1, Main.execute(new String[]{"list", "--home", home.toString()}));
    }

    @Test
    public void rejectsDirectoryAtManifestPath() throws Exception {
        Path server = tmp.newFolder().toPath();
        Files.createDirectory(server.resolve(StagedRestoreExecutor.MANIFEST_FILE));
        assertThrows(java.io.IOException.class, () -> StagedRestoreExecutor.applyPendingRestore(server, server));
    }

    @Test
    public void acknowledgesCommittedRestoreWithoutReplayingArchive() throws Exception {
        Path server = tmp.newFolder().toPath();
        Path world = Files.createDirectory(server.resolve("world"));
        String attempt = java.util.UUID.randomUUID().toString();
        Path receipt = Files.createFile(world.resolve(".mccextensions-applied-" + attempt));
        Path saved = Files.createFile(world.resolve("later-save"));
        String json = "{\"backupArchive\":\"gone.zip\",\"restoreAttempt\":\"" + attempt + "\"}";
        Files.write(server.resolve(StagedRestoreExecutor.MANIFEST_FILE), json.getBytes(StandardCharsets.UTF_8));
        assertTrue(StagedRestoreExecutor.applyPendingRestore(server, server));
        assertTrue(Files.exists(saved));
        assertFalse(Files.exists(receipt));
        assertFalse(StagedRestoreExecutor.hasPendingRestore(server));
    }

    @Test
    public void verificationRejectsTruncatedHelperClass() throws Exception {
        Path jar = entryJar(Demo.class);
        try (java.nio.file.FileSystem zip = java.nio.file.FileSystems.newFileSystem(jar, (ClassLoader) null)) {
            Files.write(zip.getPath("/Helper.class"), new byte[]{-54, -2, -70, -66, 0, 0, 0, 52});
        }
        assertThrows(java.io.IOException.class, () -> Main.verifyExtensionJar(jar));
    }
}
