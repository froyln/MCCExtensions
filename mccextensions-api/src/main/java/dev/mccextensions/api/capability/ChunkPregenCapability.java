package dev.mccextensions.api.capability;

public interface ChunkPregenCapability {
    boolean isChunkGenerated(int dimensionId, int chunkX, int chunkZ);
    void generateAndPopulateChunk(int dimensionId, int chunkX, int chunkZ);
    void queueUnload(int dimensionId, int chunkX, int chunkZ);
    int getLoadedChunkCount(int dimensionId);
    double getRecentMspt();
}
