package dev.mccextensions.api.capability;

public interface ChunkMapTelemetryCapability {
    final class ChunkMapSnapshot {
        private final int dimensionId;
        private final int loadedChunkCount;
        private final int droppedQueueSize;
        private final int hashTableCapacity;

        public ChunkMapSnapshot(int dimensionId, int loadedChunkCount, int droppedQueueSize, int hashTableCapacity) {
            this.dimensionId = dimensionId;
            this.loadedChunkCount = loadedChunkCount;
            this.droppedQueueSize = droppedQueueSize;
            this.hashTableCapacity = hashTableCapacity;
        }

        public int dimensionId() { return dimensionId; }
        public int loadedChunkCount() { return loadedChunkCount; }
        public int droppedQueueSize() { return droppedQueueSize; }
        public int hashTableCapacity() { return hashTableCapacity; }
    }

    ChunkMapSnapshot snapshot(int dimensionId);
}
