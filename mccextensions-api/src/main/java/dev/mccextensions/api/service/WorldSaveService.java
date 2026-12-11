package dev.mccextensions.api.service;

import java.nio.file.Path;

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
}
