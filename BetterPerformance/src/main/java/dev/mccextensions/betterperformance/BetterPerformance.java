package dev.mccextensions.betterperformance;

import dev.mccextensions.api.Extension;
import dev.mccextensions.api.ExtensionContext;
import dev.mccextensions.api.ServerContext;
import dev.mccextensions.api.capability.OptimizationCapability;

public final class BetterPerformance implements Extension {
    private ExtensionContext context;

    @Override
    public void onInitialize(ExtensionContext context) {
        this.context = context;
    }

    @Override
    public void onServerLoaded(ServerContext server) {
        context.capabilities().get(OptimizationCapability.class)
                .orElseThrow(() -> new IllegalStateException("Missing server.allocationOptimizations"))
                .enableAllocationOptimizations();
        context.logger().info("BetterPerformance enabled allocation optimizations");
    }
}
