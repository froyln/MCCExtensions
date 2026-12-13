package dev.mccextensions.launcher;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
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
        return !Files.notExists(serverDir.resolve(MANIFEST_FILE), java.nio.file.LinkOption.NOFOLLOW_LINKS);
    }

    public static boolean applyPendingRestore(Path homeDir, Path serverDir) throws IOException {
        if (!hasPendingRestore(serverDir)) return false;
        try (FileChannel home = lock(homeDir.resolve("cache/server.lock"));
             FileChannel server = lock(serverDir.resolve(".mccextensions.lock"))) {
            return applyWhileLocked(homeDir, serverDir);
        }
    }

    static FileChannel lock(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (channel.tryLock() != null) return channel;
        } catch (OverlappingFileLockException ignored) {
            // Another supervisor in this JVM already owns the lock.
        } catch (IOException | RuntimeException failure) {
            channel.close();
            throw failure;
        }
        channel.close();
        throw new IOException("Server already in use: " + file);
    }

    static boolean applyWhileLocked(Path homeDir, Path serverDir) throws IOException {
        Path manifestPath = serverDir.resolve(MANIFEST_FILE);
        if (!hasPendingRestore(serverDir)) return false;
        if (!Files.isRegularFile(manifestPath)) {
            throw new IOException("Invalid restore manifest: " + manifestPath);
        }
        Type t = new TypeToken<Map<String, Object>>() {}.getType();
        Map<String, Object> manifest = new Gson().fromJson(
                new String(Files.readAllBytes(manifestPath), StandardCharsets.UTF_8), t);
        if (manifest == null || !(manifest.get("backupArchive") instanceof String)
                || ((String) manifest.get("backupArchive")).trim().isEmpty()) {
            throw new IOException("Missing or invalid backupArchive in " + manifestPath);
        }

        Path archive = serverDir.resolve((String) manifest.get("backupArchive")).normalize();
        Object folder = manifest.getOrDefault("worldFolderName", "world");
        if (!(folder instanceof String) || ((String) folder).trim().isEmpty()) {
            throw new IOException("worldFolderName must be a nonblank string");
        }
        String worldName = (String) folder;
        Object backupFlag = manifest.getOrDefault("createPreRestoreBackup", Boolean.TRUE);
        if (!(backupFlag instanceof Boolean)) {
            throw new IOException("createPreRestoreBackup must be a boolean");
        }
        boolean preBackup = (Boolean) backupFlag;

        Path worldDir = serverDir.resolve(worldName).normalize();
        if (worldDir.equals(serverDir.normalize()) || !worldDir.startsWith(serverDir.normalize())) {
            throw new SecurityException("Invalid worldFolderName escaping server directory: " + worldName);
        }

        if (Files.exists(worldDir, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                && !Files.isDirectory(worldDir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Restore destination is not a world directory: " + worldDir);
        }
        Object previousAttempt = manifest.get("restoreAttempt");
        if (previousAttempt instanceof String) {
            String marker = ".mccextensions-applied-" + java.util.UUID.fromString((String) previousAttempt);
            if (Files.isRegularFile(worldDir.resolve(marker))) {
                acknowledge(manifestPath, worldDir.resolve(marker));
                return true;
            }
        }
        if (!Files.isRegularFile(archive)) {
            throw new IOException("Staged backup archive does not exist: " + archive);
        }

        Files.createDirectories(worldDir.getParent());
        Path staged = Files.createTempDirectory(worldDir.getParent(), ".restore-");
        try {
            extractZipSafe(archive, staged);
            LevelData.validate(staged.resolve("level.dat"));
            // The receipt moves with the world even if manifest removal is interrupted.
            String attempt = java.util.UUID.randomUUID().toString();
            String marker = ".mccextensions-applied-" + attempt;
            Files.createFile(staged.resolve(marker));
            manifest.put("restoreAttempt", attempt);
            Path updated = Files.createTempFile(serverDir, ".restore-request-", ".tmp");
            try {
                Files.write(updated, new Gson().toJson(manifest).getBytes(StandardCharsets.UTF_8));
                Files.move(updated, manifestPath, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(updated);
            }
            Path previous = null;
            if (Files.exists(worldDir)) {
                Path parent = preBackup ? homeDir.resolve("rollback") : worldDir.getParent();
                Files.createDirectories(parent);
                if (preBackup && !Files.getFileStore(parent).equals(Files.getFileStore(worldDir.getParent()))) {
                    parent = Files.createDirectories(worldDir.getParent().resolve(".mccextensions-rollback"));
                    System.err.println("[MCCExtensions] Keeping rollback on the world filesystem in " + parent);
                }
                previous = parent.resolve("pre-restore-" + Instant.now().toEpochMilli());
                Files.move(worldDir, previous);
            }
            try {
                Files.move(staged, worldDir);
            } catch (IOException failure) {
                if (previous != null) Files.move(previous, worldDir);
                throw failure;
            }
            if (!preBackup && previous != null) deleteRecursive(previous);
            acknowledge(manifestPath, worldDir.resolve(marker));
        } finally {
            deleteRecursive(staged);
        }
        return true;
    }

    private static void acknowledge(Path manifest, Path marker) throws IOException {
        Files.deleteIfExists(manifest);
        Files.deleteIfExists(marker);
    }

    private static void extractZipSafe(Path zipFile, Path targetDir) throws IOException {
        Path normalizedTarget = targetDir.toAbsolutePath().normalize();
        try (ZipFile archive = new ZipFile(zipFile.toFile());
             InputStream fis = Files.newInputStream(zipFile);
             ZipInputStream zis = new ZipInputStream(fis)) {
            int count = 0;
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                count++;
                Path out = normalizedTarget.resolve(entry.getName()).normalize();
                if (!out.startsWith(normalizedTarget)) {
                    throw new SecurityException("Zip entry escapes target directory: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out);
                }
                zis.closeEntry();
            }
            if (count != archive.size()) throw new IOException("Incomplete ZIP archive");
        }
    }

    private static void deleteRecursive(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException failure) {
                    System.err.println("[MCCExtensions] Restore cleanup retained " + p + ": " + failure);
                }
            });
        }
    }
}
