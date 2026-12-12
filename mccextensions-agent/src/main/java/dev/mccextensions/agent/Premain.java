package dev.mccextensions.agent;

import dev.mccextensions.api.adapter.AdapterConfig;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.ServerAdapter;
import dev.mccextensions.runtime.MCCExtensionsRuntime;

import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.ServiceLoader;
import java.util.jar.JarFile;

/**
 * Java agent entry point executed in the child JVM before MinecraftServer.main loads.
 */
public final class Premain {
    private Premain() {}

    public static void premain(String agentArgs, Instrumentation inst) {
        if (agentArgs == null || agentArgs.trim().isEmpty()) {
            System.err.println("[MCCExtensions] FATAL: -javaagent requires path to bootstrap properties file");
            System.exit(2);
        }
        try {
            Path bootstrapPath = Paths.get(agentArgs.trim());
            BootstrapConfig cfg = BootstrapConfig.load(bootstrapPath);

            // Append API, runtime, and selected adapter to the application (system) classloader
            inst.appendToSystemClassLoaderSearch(new JarFile(cfg.apiJar().toFile()));
            inst.appendToSystemClassLoaderSearch(new JarFile(cfg.runtimeJar().toFile()));
            inst.appendToSystemClassLoaderSearch(new JarFile(cfg.adapterJar().toFile()));

            initializeRuntime(cfg, inst);
        } catch (Throwable t) {
            System.err.println("[MCCExtensions] FATAL: Agent bootstrap failed: " + t.getMessage());
            t.printStackTrace(System.err);
            System.exit(3);
        }
    }

    // Separated into a helper method so API/runtime/adapter types resolve only AFTER appendToSystemClassLoaderSearch
    private static void initializeRuntime(BootstrapConfig cfg, Instrumentation inst) {
        ServerAdapter selected = null;
        for (ServerAdapter candidate : ServiceLoader.load(ServerAdapter.class, Premain.class.getClassLoader())) {
            if (cfg.adapterId().equals(candidate.id())) {
                selected = candidate;
                break;
            }
        }
        if (selected == null) {
            throw new IllegalStateException("Adapter '" + cfg.adapterId() + "' not found via ServiceLoader in " + cfg.adapterJar());
        }

        selected.checkApiCompatibility();
        AdapterConfig adapterConfig = new AdapterConfig(
                cfg.serverJar(),
                cfg.serverDir(),
                cfg.verifyBytecode(),
                cfg.syncExtensionRulesToClient(),
                cfg.managedByExternalSupervisor(),
                cfg.featureFlags()
        );

        List<ClassPatch> patches = selected.createPatches(adapterConfig);
        TransformAudit audit = new TransformAudit();
        AdapterClassFileTransformer transformer = new AdapterClassFileTransformer(
                patches, audit, cfg.strictVerification(), cfg.verifyBytecode()
        );

        MCCExtensionsRuntime runtime = new MCCExtensionsRuntime(
                cfg.homeDir(),
                cfg.extensionsDir(),
                cfg.configDir(),
                cfg.failurePolicy(),
                cfg.allowUnsafeServerInternals(),
                selected,
                adapterConfig,
                () -> audit.assertAllRequiredApplied(cfg.strictVerification())
        );
        MCCExtensionsRuntime.install(runtime);

        inst.addTransformer(transformer, false);

        new ParentLivenessWatchdog(cfg.controlPort(), cfg.controlToken()).start();
    }
}
