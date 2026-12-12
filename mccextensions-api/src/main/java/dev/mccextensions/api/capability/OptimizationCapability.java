package dev.mccextensions.api.capability;

public interface OptimizationCapability {
    /** Enables allocation reductions for this server session without changing gameplay rules. */
    void enableAllocationOptimizations();
}
