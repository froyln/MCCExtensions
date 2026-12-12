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
        assertEquals(root.resolve("server/Kisde-Carpet-1.12.2.jar"), cfg.resolveServerJar(home));
        assertEquals("enabled", cfg.builtInFeatures.get("rng"));
    }

    @Test
    public void stagedRestoreExtractsSafelyAndBacksUpExistingWorld() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        Path worldDir = serverDir.resolve("world");
        Files.createDirectories(worldDir);
        Files.write(worldDir.resolve("level.dat"), "old-world".getBytes(StandardCharsets.UTF_8));

        Path archive = root.resolve("backup.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(archive.toFile()))) {
            zos.putNextEntry(new ZipEntry("level.dat"));
            zos.write("restored-world".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        String manifest = "{\"backupArchive\":\"" + archive.toAbsolutePath() + "\",\"worldFolderName\":\"world\",\"createPreRestoreBackup\":true}";
        Files.write(serverDir.resolve(StagedRestoreExecutor.MANIFEST_FILE), manifest.getBytes(StandardCharsets.UTF_8));

        try (java.nio.channels.FileChannel held = StagedRestoreExecutor.lock(serverDir.resolve(".mccextensions.lock"))) {
            assertThrows(java.io.IOException.class, () -> StagedRestoreExecutor.applyPendingRestore(home, serverDir));
            assertTrue(StagedRestoreExecutor.hasPendingRestore(serverDir));
            assertEquals("old-world", new String(Files.readAllBytes(worldDir.resolve("level.dat")), StandardCharsets.UTF_8));
        }
        assertTrue(StagedRestoreExecutor.applyPendingRestore(home, serverDir));
        assertEquals("restored-world", new String(Files.readAllBytes(worldDir.resolve("level.dat")), StandardCharsets.UTF_8));
        assertFalse(StagedRestoreExecutor.hasPendingRestore(serverDir));
        assertTrue(Files.isDirectory(home.resolve("rollback")));
    }

    @Test
    public void verifyJarAndListExtensionsInspectLocalJars() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path jar = root.resolve("demo-1.0.0.jar");
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jar.toFile()))) {
            jos.putNextEntry(new JarEntry("mccextension.json"));
            String meta = "{\"schemaVersion\":1,\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0.0\","
                    + "\"javaVersion\":8,\"entrypoint\":\"dev.mccextensions.launcher.LauncherTest\",\"apiVersion\":\"^1.0.0\"}";
            jos.write(meta.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("dev/mccextensions/launcher/LauncherTest.class"));
            try (java.io.InputStream in = LauncherTest.class.getResourceAsStream("LauncherTest.class")) {
                byte[] bytes = new byte[4096];
                int count;
                while ((count = in.read(bytes)) != -1) jos.write(bytes, 0, count);
            }
            jos.closeEntry();
        }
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
}
