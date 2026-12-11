package dev.mccextensions.launcher;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Executes a staged backup restore safely while the child Minecraft JVM is completely stopped.
 */
public final class StagedRestoreExecutor {
    public static final String MANIFEST_FILE = ".mccextensions-pending-restore.json";

    private StagedRestoreExecutor() {}

    public static boolean hasPendingRestore(Path serverDir) {
        return Files.isRegularFile(serverDir.resolve(MANIFEST_FILE));
    }

    public static boolean applyPendingRestore(Path homeDir, Path serverDir) throws IOException {
        Path manifestPath = serverDir.resolve(MANIFEST_FILE);
        if (!Files.isRegularFile(manifestPath)) {
            return false;
        }
        Type t = new TypeToken<Map<String, Object>>() {}.getType();
        Map<String, Object> manifest = new Gson().fromJson(
                new String(Files.readAllBytes(manifestPath), StandardCharsets.UTF_8), t);
        if (manifest == null || manifest.get("backupArchive") == null) {
            Files.deleteIfExists(manifestPath);
            return false;
        }

        Path archive = Paths.get(String.valueOf(manifest.get("backupArchive")));
        String worldName = manifest.get("worldFolderName") == null ? "world" : String.valueOf(manifest.get("worldFolderName"));
        boolean preBackup = manifest.get("createPreRestoreBackup") == null || Boolean.TRUE.equals(manifest.get("createPreRestoreBackup"));

        if (!Files.isRegularFile(archive)) {
            throw new IOException("Staged backup archive does not exist: " + archive);
        }

        Path worldDir = serverDir.resolve(worldName).normalize();
        if (!worldDir.startsWith(serverDir.normalize())) {
            throw new SecurityException("Invalid worldFolderName escaping server directory: " + worldName);
        }

        if (Files.exists(worldDir)) {
            if (preBackup) {
                Path preDir = homeDir.resolve("rollback").resolve("pre-restore-" + Instant.now().toEpochMilli());
                Files.createDirectories(preDir.getParent());
                Files.move(worldDir, preDir, StandardCopyOption.REPLACE_EXISTING);
            } else {
                deleteRecursive(worldDir);
            }
        }

        Files.createDirectories(worldDir);
        extractZipSafe(archive, worldDir);
        Files.deleteIfExists(manifestPath);
        return true;
    }

    private static void extractZipSafe(Path zipFile, Path targetDir) throws IOException {
        Path normalizedTarget = targetDir.toAbsolutePath().normalize();
        try (InputStream fis = Files.newInputStream(zipFile);
             ZipInputStream zis = new ZipInputStream(fis)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path out = normalizedTarget.resolve(entry.getName()).normalize();
                if (!out.startsWith(normalizedTarget)) {
                    throw new SecurityException("Zip entry escapes target directory: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    private static void deleteRecursive(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        }
    }
}
