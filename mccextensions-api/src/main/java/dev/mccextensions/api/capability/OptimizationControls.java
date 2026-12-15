package dev.mccextensions.api.capability;

import java.util.Set;

/** Session controls for adapters advertising server.optimizationControls. */
public interface OptimizationControls {
    enum Group {
        LIGHT, HOPPER, REDSTONE, PISTON, MOB_SPAWNING, EQUIPMENT,
        COLLISION, PALETTE, FLUID, BLOCK, PATHFINDING, WORLD_GENERATION
    }

    /** Replace the active groups atomically. An empty set restores the original paths. */
    void setEnabled(Set<Group> groups);
}
