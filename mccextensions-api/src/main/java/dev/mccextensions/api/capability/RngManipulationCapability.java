package dev.mccextensions.api.capability;

public interface RngManipulationCapability {
    long getWorldRandSeed(int dimensionId);
    long getWorldSeedOverride();
    void setWorldSeedOverride(long seed);
    int getWorldLcg(int dimensionId);
    void setWorldLcg(int dimensionId, int lcg);
    long getEndChunkSeedOverride();
    void setEndChunkSeedOverride(long seed);
    void setEndChunkSeedOnce(long seed);
    boolean isNetherStructureRngEnabled();
    void setNetherStructureRngEnabled(boolean enabled);
    boolean isEndStructureRngEnabled();
    void setEndStructureRngEnabled(boolean enabled);
}
