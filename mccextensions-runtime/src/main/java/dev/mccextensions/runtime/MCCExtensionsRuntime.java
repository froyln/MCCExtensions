package dev.mccextensions.runtime;

import dev.mccextensions.api.Extension;
import dev.mccextensions.api.ExtensionContext;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.RuleSnapshot;
import dev.mccextensions.api.ShutdownContext;
import dev.mccextensions.api.adapter.AdapterConfig;
import dev.mccextensions.api.adapter.ServerAdapter;
import dev.mccextensions.api.adapter.ServerBridge;
import dev.mccextensions.api.capability.CapabilityRegistry;
import dev.mccextensions.api.command.CommandRegistry;
import dev.mccextensions.api.command.CommandSpec;
import dev.mccextensions.api.event.EventBus;
import dev.mccextensions.api.event.EventListener;
import dev.mccextensions.api.event.PlayerChatEvent;
import dev.mccextensions.api.event.PlayerJoinEvent;
import dev.mccextensions.api.event.PlayerLeaveEvent;
import dev.mccextensions.api.event.ServerBroadcastEvent;
import dev.mccextensions.api.event.ServerLifecycleEvent;
import dev.mccextensions.api.event.Subscription;
import dev.mccextensions.api.event.TickEvent;
import dev.mccextensions.api.event.WorldSaveEvent;
import dev.mccextensions.api.rule.RuleDefinition;
import dev.mccextensions.api.rule.RuleHandle;
import dev.mccextensions.api.rule.RuleRegistry;
import dev.mccextensions.api.service.LifecycleService;
import dev.mccextensions.api.service.MessageService;
import dev.mccextensions.api.service.Scheduler;
import dev.mccextensions.api.service.ServerExecutor;
import dev.mccextensions.api.service.WorldSaveService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

public final class MCCExtensionsRuntime {
    private static volatile MCCExtensionsRuntime INSTANCE;

    private final Path homeDir;
    private final Path extensionsDir;
    private final Path configDir;
    private final String failurePolicy;
    private final boolean allowUnsafeServerInternals;
    private final ServerAdapter adapter;
    private final AdapterConfig adapterConfig;
    private final Runnable transformAuditVerifier;

    private final ExtensionRuleRegistry ruleRegistry = new ExtensionRuleRegistry();
    private final LosslessCarpetConfStore confStore = new LosslessCarpetConfStore();
    private volatile RuntimeEventBus eventBus = new RuntimeEventBus();
    private volatile RuntimeScheduler scheduler = new RuntimeScheduler();

    private final List<LoadedExtension> loadedExtensions = new ArrayList<>();
    private final AtomicBoolean initialized = new AtomicBoolean(false);
    private final AtomicBoolean shutdownDone = new AtomicBoolean(false);
    private final AtomicBoolean managing = new AtomicBoolean();
    private volatile ServerBridge bridge;
    private volatile int recordedExitCode = 0;

    private static final class LoadedExtension {
        final ExtensionMetadata metadata;
        final Extension instance;
        final ExtensionClassLoader classLoader;
        final RegistrationTransaction transaction;

        LoadedExtension(ExtensionMetadata metadata, Extension instance,
                        ExtensionClassLoader classLoader, RegistrationTransaction transaction) {
            this.metadata = metadata;
            this.instance = instance;
            this.classLoader = classLoader;
            this.transaction = transaction;
        }
    }

    public MCCExtensionsRuntime(Path homeDir, Path extensionsDir, Path configDir,
                                String failurePolicy, boolean allowUnsafeServerInternals,
                                ServerAdapter adapter, AdapterConfig adapterConfig,
                                Runnable transformAuditVerifier) {
        this.homeDir = homeDir;
        this.extensionsDir = extensionsDir;
        this.configDir = configDir;
        this.failurePolicy = failurePolicy == null ? "fail-fast" : failurePolicy;
        this.allowUnsafeServerInternals = allowUnsafeServerInternals;
        this.adapter = adapter;
        this.adapterConfig = adapterConfig;
        this.transformAuditVerifier = transformAuditVerifier;
        this.ruleRegistry.setGlobalClientSync(adapterConfig.syncExtensionRulesToClient());
    }

    public static void install(MCCExtensionsRuntime runtime) {
        INSTANCE = runtime;
    }

    public static MCCExtensionsRuntime get() {
        return INSTANCE;
    }

    public ExtensionRuleRegistry rules() { return ruleRegistry; }
    public LosslessCarpetConfStore confStore() { return confStore; }
    public RuntimeEventBus events() { return eventBus; }
    public ServerBridge bridge() { return bridge; }
    public AdapterConfig adapterConfig() { return adapterConfig; }
    public int recordedExitCode() { return recordedExitCode; }
    public void recordExitCode(int code) {
        if (code != 0) {
            this.recordedExitCode = code;
        }
    }

    public void onCarpetInit(Object minecraftServer) {
        this.bridge = adapter.createRuntimeBridge(minecraftServer, adapterConfig);
        this.ruleRegistry.setClientNotifier((name, val) -> {
            ServerBridge b = this.bridge;
            if (b != null) {
                b.notifyCarpetClientRuleChanged(name, val);
            }
        });
    }

    /**
     * Invoked at the start of CarpetServer.onServerLoaded BEFORE CarpetSettings.applySettingsFromConf.
     * Validates all required ASM transforms, discovers/sorts extensions, and runs transactional onInitialize().
     */
    public void onBeforeApplyCarpetConf(Object minecraftServer) {
        if (!initialized.compareAndSet(false, true)) {
            return;
        }
        if (this.bridge == null) {
            onCarpetInit(minecraftServer);
        }

        if (transformAuditVerifier != null) {
            try {
                transformAuditVerifier.run();
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] FATAL: Bytecode transformation audit failed: " + t.getMessage());
                t.printStackTrace(System.err);
                System.exit(3);
            }
        }

        try {
            if (adapter.supportedCapabilities(adapterConfig).contains("commands")) {
                bridge.registerCommand(adminCommand());
            }
            loadAndInitializeExtensions(discoverExtensions());
        } catch (Throwable t) {
            System.err.println("[MCCExtensions] FATAL: Extension initialization failed: " + t.getMessage());
            t.printStackTrace(System.err);
            System.exit(4);
        }
    }

    CommandSpec adminCommand() {
        return CommandSpec.builder("MCCExtensions").aliases("mccextensions")
                .usage("/MCCExtensions <reload|reboot>").requiredOpLevel(4)
                .completer(ctx -> {
                    List<String> matches = new ArrayList<>();
                    if (ctx.args().length <= 1) {
                        String prefix = ctx.args().length == 0 ? "" : ctx.args()[0].toLowerCase(java.util.Locale.ROOT);
                        for (String action : new String[]{"reload", "reboot"}) {
                            if (action.startsWith(prefix)) matches.add(action);
                        }
                    }
                    return matches;
                })
                .executor(ctx -> {
                    if (!ctx.sender().hasPermission(4, "MCCExtensions")) {
                        ctx.sender().sendMessage("Operator level 4 required.");
                        return;
                    }
                    String action = ctx.args().length == 1 ? ctx.args()[0] : "";
                    if (!"reload".equalsIgnoreCase(action) && !"reboot".equalsIgnoreCase(action)) {
                        ctx.sender().sendMessage("Usage: /MCCExtensions <reload|reboot>");
                        return;
                    }
                    if (shutdownDone.get() || recordedExitCode != 0 || !managing.compareAndSet(false, true)) {
                        ctx.sender().sendMessage("A server lifecycle operation is already in progress.");
                        return;
                    }
                    try {
                        if ("reload".equalsIgnoreCase(action)) {
                            ctx.sender().sendMessage(reloadExtensions());
                        } else if (adapterConfig.managedByExternalSupervisor() || bridge.lifecycle().isManagedByExternalSupervisor()) {
                            ctx.sender().sendMessage("Restart the server through its external supervisor.");
                        } else {
                            if (scheduler.busy()) {
                                ctx.sender().sendMessage("Extension tasks are running. Retry reboot when they finish.");
                                return;
                            }
                            ctx.sender().sendMessage("Rebooting server. Reconnect after startup.");
                            recordExitCode(LifecycleService.EXIT_CODE_REBOOT);
                            try {
                                bridge.lifecycle().requestShutdown();
                            } catch (RuntimeException failure) {
                                recordedExitCode = 0;
                                throw failure;
                            }
                        }
                    } finally {
                        managing.set(false);
                    }
                }).build();
    }

    private String reloadExtensions() throws IOException {
        if (!Files.isDirectory(extensionsDir) || !Files.isReadable(extensionsDir)) throw new IOException("Missing extensions directory");
        List<ExtensionDiscovery.DiscoveredExtension> ordered = discoverExtensions();
        LosslessCarpetConfStore.ParsedConf conf = confStore.read(bridge.carpetConfPath());
        if (!scheduler.pauseIfIdle()) return "Extension tasks are running. Retry reload when they finish.";
        unloadExtensions("extension-reload");
        eventBus = new RuntimeEventBus();
        scheduler = new RuntimeScheduler();
        try {
            loadAndInitializeExtensions(ordered);
            ruleRegistry.applySavedRules(conf);
            onAfterApplyCarpetConf();
            onServerLoaded();
            onWorldsLoaded();
        } catch (Exception | LinkageError failure) {
            unloadExtensions("reload-failed");
            eventBus = new RuntimeEventBus();
            scheduler = new RuntimeScheduler();
            throw new IOException("Reload failed. Extensions are offline. Fix the error and retry: " + failure, failure);
        }
        return "Reloaded " + loadedExtensions.size() + " of " + ordered.size() + " extensions.";
    }

    private List<ExtensionDiscovery.DiscoveredExtension> discoverExtensions() throws IOException {
        ExtensionDiscovery discovery = new ExtensionDiscovery();
        Set<String> supportedCaps = adapter.supportedCapabilities(adapterConfig);
        List<ExtensionDiscovery.DiscoveredExtension> discovered = discovery.discover(
                extensionsDir, adapter.id(), adapter.version(), supportedCaps);

        return new DependencyResolver().resolve(discovered);
    }

    private void loadAndInitializeExtensions(List<ExtensionDiscovery.DiscoveredExtension> ordered) throws IOException {
        if (ordered.isEmpty()) {
            System.out.println("[MCCExtensions] No extensions found in " + extensionsDir);
            return;
        }

        Map<String, ExtensionClassLoader> loadersById = new LinkedHashMap<>();
        Set<String> failedIds = new LinkedHashSet<>();

        for (ExtensionDiscovery.DiscoveredExtension ext : ordered) {
            ExtensionMetadata meta = ext.metadata();
            String missingDep = findFailedDependency(meta, failedIds);
            if (missingDep != null) {
                System.err.println("[MCCExtensions] Skipping extension '" + meta.id()
                        + "' because required dependency '" + missingDep + "' failed to initialize");
                failedIds.add(meta.id());
                continue;
            }

            List<Map.Entry<String, ExtensionClassLoader>> depExports = new ArrayList<>();
            Set<String> providers = new LinkedHashSet<>(meta.dependencies().required().keySet());
            providers.addAll(meta.dependencies().optional().keySet());
            for (String depId : providers) {
                ExtensionClassLoader depLoader = loadersById.get(depId);
                if (depLoader != null) {
                    for (ExtensionDiscovery.DiscoveredExtension candidate : ordered) {
                        if (candidate.metadata().id().equals(depId)) {
                            for (String pkg : candidate.metadata().exports()) {
                                String prefix = pkg.endsWith(".") ? pkg : pkg + ".";
                                depExports.add(new java.util.AbstractMap.SimpleImmutableEntry<>(prefix, depLoader));
                            }
                        }
                    }
                }
            }

            boolean allowUnsafe = allowUnsafeServerInternals
                    && (meta.capabilities().required().contains("unsafe.server-internals")
                    || meta.capabilities().optional().contains("unsafe.server-internals"));

            ExtensionClassLoader cl = new ExtensionClassLoader(
                    meta.id(),
                    ext.jarPath().toUri().toURL(),
                    MCCExtensionsRuntime.class.getClassLoader(),
                    depExports,
                    allowUnsafe
            );

            RegistrationTransaction tx = new RegistrationTransaction(meta.id());
            try {
                Class<?> entryClass = Class.forName(meta.entrypoint(), true, cl);
                Object raw = entryClass.getDeclaredConstructor().newInstance();
                if (!(raw instanceof Extension)) {
                    throw new IllegalStateException("Entrypoint " + meta.entrypoint()
                            + " does not implement " + Extension.class.getName());
                }
                Extension instance = (Extension) raw;
                ExtensionContext ctx = createContext(meta, tx);
                instance.onInitialize(ctx);
                loadedExtensions.add(new LoadedExtension(meta, instance, cl, tx));
                loadersById.put(meta.id(), cl);
                System.out.println("[MCCExtensions] Initialized extension " + meta.id() + " v" + meta.version());
                tx.commit();
            } catch (Throwable t) {
                tx.rollback();
                closeQuietly(cl);
                failedIds.add(meta.id());
                System.err.println("[MCCExtensions] Extension '" + meta.id()
                        + "' failed during initialization (all registrations rolled back): " + t);
                t.printStackTrace(System.err);
                if ("fail-fast".equalsIgnoreCase(failurePolicy)) {
                    throw new IllegalStateException("Extension '" + meta.id() + "' failed under fail-fast policy", t);
                }
            }
        }
    }

    private static String findFailedDependency(ExtensionMetadata meta, Set<String> failedIds) {
        for (String req : meta.dependencies().required().keySet()) {
            if (failedIds.contains(req)) {
                return req;
            }
        }
        return null;
    }

    public void onAfterApplyCarpetConf() {
        if (loadedExtensions.isEmpty()) return;
        RuleSnapshot snapshot = ruleRegistry.snapshot();
        for (LoadedExtension ext : loadedExtensions) {
            try {
                ext.instance.onRulesApplied(snapshot);
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] onRulesApplied failed for '" + ext.metadata.id() + "': " + t);
            }
        }
    }

    public void onServerLoaded() {
        for (LoadedExtension ext : loadedExtensions) {
            try {
                ext.instance.onServerLoaded(bridge.serverContext());
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] onServerLoaded failed for '" + ext.metadata.id() + "': " + t);
            }
        }
        eventBus.post(new ServerLifecycleEvent(ServerLifecycleEvent.Stage.SERVER_LOADED));
    }

    public void onWorldsLoaded() {
        for (LoadedExtension ext : loadedExtensions) {
            try {
                ext.instance.onWorldsLoaded(bridge.worldContext());
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] onWorldsLoaded failed for '" + ext.metadata.id() + "': " + t);
            }
        }
        eventBus.post(new ServerLifecycleEvent(ServerLifecycleEvent.Stage.WORLDS_LOADED));
    }

    public void onTickStart(int tickCounter) {
        scheduler.onServerTick();
        eventBus.post(new TickEvent(tickCounter, TickEvent.Phase.START));
    }

    public void onTickEnd(int tickCounter) {
        eventBus.post(new TickEvent(tickCounter, TickEvent.Phase.END));
    }

    public void onPlayerConnected(String name, UUID uuid) {
        eventBus.post(new PlayerJoinEvent(name, uuid));
    }

    public void onPlayerDisconnected(String name, UUID uuid) {
        eventBus.post(new PlayerLeaveEvent(name, uuid));
    }

    public void onPlayerChat(String name, UUID uuid, String message) {
        eventBus.post(new PlayerChatEvent(name, uuid, message));
    }

    public void onServerBroadcast(String plainText, boolean systemMessage, String originTag) {
        eventBus.post(new ServerBroadcastEvent(plainText, systemMessage, originTag));
    }

    public void onWorldsSaved() {
        eventBus.post(new WorldSaveEvent(false));
    }

    /**
     * Idempotent shutdown hook executed at most once even if MinecraftServer.stopServer()
     * is called twice (run() finally + JVM Server Shutdown Thread).
     */
    public void onServerStopping(String reason) {
        if (!shutdownDone.compareAndSet(false, true)) {
            return;
        }
        unloadExtensions(reason);
    }

    private void unloadExtensions(String reason) {
        eventBus.post(new ServerLifecycleEvent(ServerLifecycleEvent.Stage.SHUTTING_DOWN));
        eventBus.close();
        ShutdownContext ctx = () -> reason == null ? "server-stop" : reason;
        for (int i = loadedExtensions.size() - 1; i >= 0; i--) {
            LoadedExtension ext = loadedExtensions.get(i);
            try {
                ext.instance.onShutdown(ctx);
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] onShutdown failed for '" + ext.metadata.id() + "': " + t);
            }
        }
        scheduler.shutdown();
        for (int i = loadedExtensions.size() - 1; i >= 0; i--) {
            LoadedExtension ext = loadedExtensions.get(i);
            ext.transaction.unload();
            closeQuietly(ext.classLoader);
        }
        loadedExtensions.clear();
    }

    private void ensureActive(RegistrationTransaction tx) {
        tx.ensureActive();
        if (shutdownDone.get()) throw new IllegalStateException("Runtime is stopping");
    }

    private ExtensionContext createContext(ExtensionMetadata meta, RegistrationTransaction tx) throws IOException {
        Path extDataDir = homeDir.resolve("data").resolve(meta.id());
        Files.createDirectories(configDir);
        Files.createDirectories(extDataDir);
        Logger logger = Logger.getLogger("MCCExtensions." + meta.id());

        RuleRegistry scopedRules = new RuleRegistry() {
            @Override
            public <T> RuleHandle<T> register(RuleDefinition<T> definition) {
                synchronized (tx) {
                    ensureActive(tx);
                    RuleHandle<T> handle = ruleRegistry.register(meta.id(), definition);
                    tx.recordRegistration(() -> ruleRegistry.unregister(definition.name()));
                    return handle;
                }
            }
            @Override public boolean hasRule(String ruleName) { return ruleRegistry.hasExtensionRule(ruleName); }
            @Override public String getValue(String ruleName) {
                String v = ruleRegistry.get(ruleName);
                return v == null ? "false" : v;
            }
        };

        CommandRegistry scopedCommands = spec -> {
            synchronized (tx) {
                ensureActive(tx);
                Runnable undo = bridge.registerCommand(spec);
                tx.recordRegistration(undo);
            }
        };

        EventBus scopedEvents = new EventBus() {
            @Override
            public <T> Subscription subscribe(Class<T> eventType, EventListener<T> listener) {
                synchronized (tx) {
                    ensureActive(tx);
                    Subscription sub = eventBus.subscribe(eventType, listener);
                    tx.recordUndo(sub::unsubscribe);
                    return sub;
                }
            }
        };

        Scheduler scopedScheduler = new Scheduler() {
            @Override public TaskHandle runAsync(Runnable task) {
                synchronized (tx) {
                    ensureActive(tx);
                    TaskHandle h = scheduler.runAsync(task);
                    tx.recordUndo(h::cancel);
                    return h;
                }
            }
            @Override public TaskHandle scheduleAsync(Runnable task, long delayMillis) {
                synchronized (tx) {
                    ensureActive(tx);
                    TaskHandle h = scheduler.scheduleAsync(task, delayMillis);
                    tx.recordUndo(h::cancel);
                    return h;
                }
            }
            @Override public TaskHandle scheduleRepeatingTicks(Runnable task, int initialDelayTicks, int periodTicks) {
                synchronized (tx) {
                    ensureActive(tx);
                    TaskHandle h = scheduler.scheduleRepeatingTicks(task, initialDelayTicks, periodTicks);
                    tx.recordUndo(h::cancel);
                    return h;
                }
            }
        };

        LifecycleService scopedLifecycle = new LifecycleService() {
            @Override public boolean isManagedByExternalSupervisor() {
                return bridge.lifecycle().isManagedByExternalSupervisor();
            }
            @Override public void requestShutdown() {
                synchronized (tx) {
                    ensureActive(tx);
                    bridge.lifecycle().requestShutdown();
                }
            }
            @Override public void requestStagedRestore(Path archive, String world, boolean backup) {
                synchronized (tx) {
                    ensureActive(tx);
                    bridge.lifecycle().requestStagedRestore(archive, world, backup);
                }
            }
        };

        return new ExtensionContext() {
            @Override public ExtensionMetadata metadata() { return meta; }
            @Override public Path configDirectory() { return configDir; }
            @Override public Path dataDirectory() { return extDataDir; }
            @Override public Logger logger() { return logger; }
            @Override public RuleRegistry rules() { return scopedRules; }
            @Override public CommandRegistry commands() { return scopedCommands; }
            @Override public EventBus events() { return scopedEvents; }
            @Override public Scheduler scheduler() { return scopedScheduler; }
            @Override public ServerExecutor server() { return bridge.executor(); }
            @Override public MessageService messages() { return bridge.messages(); }
            @Override public WorldSaveService worldSave() { return bridge.worldSave(); }
            @Override public LifecycleService lifecycle() { return scopedLifecycle; }
            @Override public CapabilityRegistry capabilities() { return bridge.capabilities(); }
        };
    }

    private static void closeQuietly(ExtensionClassLoader cl) {
        try {
            cl.close();
        } catch (IOException ignored) {
        }
    }
}
