package dev.mccextensions.launcher;

import dev.mccextensions.launcher.catalogue.CatalogueManager;
import dev.mccextensions.launcher.catalogue.LockfileStore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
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

        assertTrue(StagedRestoreExecutor.applyPendingRestore(home, serverDir));
        assertEquals("restored-world", new String(Files.readAllBytes(worldDir.resolve("level.dat")), StandardCharsets.UTF_8));
        assertFalse(StagedRestoreExecutor.hasPendingRestore(serverDir));
        assertTrue(Files.isDirectory(home.resolve("rollback")));
    }

    @Test
    public void catalogueInstallUpdateRemoveAndRollbackLifecycle() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path home = root.resolve("mccextensions");
        Files.createDirectories(home);

        // Create two mock Java 8 extension JARs (v1.0.0 and v1.1.0)
        Path jarV1 = createMockExtJar(root.resolve("demo-1.0.0.jar"), "demo", "1.0.0");
        Path jarV2 = createMockExtJar(root.resolve("demo-1.1.0.jar"), "demo", "1.1.0");
        String sha1 = sha256(jarV1);
        String sha2 = sha256(jarV2);

        String catJson = "{\"schemaVersion\":1,\"extensions\":[{\"id\":\"demo\",\"name\":\"Demo\",\"summary\":\"Demo ext\","
                + "\"releases\":["
                + "{\"version\":\"1.0.0\",\"downloadUrl\":\"" + jarV1.toUri() + "\",\"sha256\":\"" + sha1 + "\",\"apiVersion\":\"^1.0.0\"},"
                + "{\"version\":\"1.1.0\",\"downloadUrl\":\"" + jarV2.toUri() + "\",\"sha256\":\"" + sha2 + "\",\"apiVersion\":\"^1.0.0\"}"
                + "]}]}";
        Path catFile = root.resolve("catalogue.json");
        Files.write(catFile, catJson.getBytes(StandardCharsets.UTF_8));

        LauncherConfig cfg = new LauncherConfig();
        cfg.catalogueUrls.clear();
        cfg.catalogueUrls.add(catFile.toUri().toString());
        cfg.serverDirectory = root.resolve("server").toString();

        CatalogueManager mgr = new CatalogueManager(home, cfg);
        mgr.refresh();
        assertEquals(1, mgr.search("demo").size());

        // Install v1.0.0
        LockfileStore.InstalledRecord r1 = mgr.install("demo@1.0.0", true);
        assertEquals("1.0.0", r1.version);
        assertTrue(Files.isRegularFile(home.resolve("extensions/demo-1.0.0.jar")));

        // Update to v1.1.0
        LockfileStore.InstalledRecord r2 = mgr.install("demo", true);
        assertEquals("1.1.0", r2.version);
        assertTrue(Files.isRegularFile(home.resolve("extensions/demo-1.1.0.jar")));
        assertFalse(Files.exists(home.resolve("extensions/demo-1.0.0.jar")));

        // Rollback to v1.0.0
        LockfileStore.InstalledRecord rb = mgr.rollback("demo", "1.0.0", true);
        assertEquals("1.0.0", rb.version);
        assertTrue(Files.isRegularFile(home.resolve("extensions/demo-1.0.0.jar")));

        // Remove
        assertTrue(mgr.remove("demo", true));
        assertFalse(Files.exists(home.resolve("extensions/demo-1.0.0.jar")));
    }

    private static Path createMockExtJar(Path path, String id, String ver) throws Exception {
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(path.toFile()))) {
            jos.putNextEntry(new JarEntry("mccextension.json"));
            String meta = "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"" + ver
                    + "\",\"javaVersion\":8,\"entrypoint\":\"com.example.Demo\",\"apiVersion\":\"^1.0.0\"}";
            jos.write(meta.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        return path;
    }

    private static String sha256(Path file) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
