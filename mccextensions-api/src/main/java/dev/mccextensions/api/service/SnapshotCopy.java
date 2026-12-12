package dev.mccextensions.api.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

final class SnapshotCopy implements AutoCloseable {
    private final Path directory;

    private SnapshotCopy() throws IOException {
        directory = Files.createTempDirectory("mccextensions-snapshot-");
    }

    static CompletableFuture<Void> process(WorldSaveService service, WorldSaveService.SnapshotAction action) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        try {
            SnapshotCopy copy = new SnapshotCopy();
            try {
                service.withConsistentSnapshot(copy::capture);
                CompletableFuture.runAsync(() -> {
                    try (SnapshotCopy pending = copy) {
                        action.run(pending.directory);
                    } catch (Throwable failure) {
                        result.completeExceptionally(failure);
                        return;
                    }
                    result.complete(null);
                });
            } catch (Throwable failure) {
                try {
                    copy.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
        }
        return result;
    }

    private void capture(Path world) throws IOException {
        if (directory.toRealPath().startsWith(world.toRealPath())) {
            throw new IOException("Snapshot directory must be outside the world");
        }
        try (Stream<Path> paths = Files.walk(world)) {
            for (Path source : (Iterable<Path>) paths::iterator) {
                if (world.equals(source) || "session.lock".equals(source.getFileName().toString())) continue;
                if (Files.isSymbolicLink(source)) throw new IOException("Cannot snapshot symbolic link: " + source);
                Files.copy(source, directory.resolve(world.relativize(source)));
            }
        }
    }

    @Override public void close() throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path file : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(file);
            }
        }
    }
}
