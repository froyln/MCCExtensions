package dev.mccextensions.api.service;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public interface WorldSaveService {
    @FunctionalInterface
    interface SnapshotAction {
        void run(Path worldDirectory) throws Exception;
    }

    /**
     * Flushes player data, chunks, and region I/O on the main server thread, temporarily suspends
     * level saving, runs the provided snapshot action on an off-thread worker, and restores prior
     * saving flags back on the main thread.
     */
    void withConsistentSnapshot(SnapshotAction offThreadAction) throws Exception;

    /**
     * Captures an isolated copy before returning, then processes it after saving resumes.
     * The directory is valid only during the callback. Do not wait on the server thread.
     */
    default CompletableFuture<Void> withConsistentSnapshotAsync(SnapshotAction action) {
        return SnapshotCopy.process(this, action);
    }
}
