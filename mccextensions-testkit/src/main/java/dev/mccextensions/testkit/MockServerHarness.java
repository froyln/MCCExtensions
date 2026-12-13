package dev.mccextensions.testkit;

import dev.mccextensions.api.ApiVersion;
import dev.mccextensions.api.SemVer;
import dev.mccextensions.api.Extension;
import dev.mccextensions.api.ExtensionContext;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.RuleSnapshot;
import dev.mccextensions.api.ServerContext;
import dev.mccextensions.api.ShutdownContext;
import dev.mccextensions.api.WorldContext;
import dev.mccextensions.api.capability.CapabilityRegistry;
import dev.mccextensions.api.command.CommandContext;
import dev.mccextensions.api.command.CommandRegistry;
import dev.mccextensions.api.command.CommandSender;
import dev.mccextensions.api.command.CommandSpec;
import dev.mccextensions.api.command.TextComponent;
import dev.mccextensions.api.event.EventBus;
import dev.mccextensions.api.event.EventListener;
import dev.mccextensions.api.event.ServerLifecycleEvent;
import dev.mccextensions.api.event.Subscription;
import dev.mccextensions.api.event.TickEvent;
import dev.mccextensions.api.rule.RuleChangeContext;
import dev.mccextensions.api.rule.RuleChangeListener;
import dev.mccextensions.api.rule.RuleDefinition;
import dev.mccextensions.api.rule.RuleHandle;
import dev.mccextensions.api.rule.RuleRegistry;
import dev.mccextensions.api.rule.ValidationResult;
import dev.mccextensions.api.service.LifecycleService;
import dev.mccextensions.api.service.MessageService;
import dev.mccextensions.api.service.Scheduler;
import dev.mccextensions.api.service.ServerExecutor;
import dev.mccextensions.api.service.WorldSaveService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.logging.Logger;

/**
 * Offline unit-test harness for MCCExtensions authors. Simulates Carpet rule registration,
 * carpet.conf persistence, commands, events, and transactional rollback without a Minecraft JAR.
 */
public final class MockServerHarness {
    private String modName = "Carpet";
    private SemVer providerVersion = SemVer.parse("1.0.0");
    private String providerId = "mock";
    private final Path tempRoot;
    private final Path configDir;
    private final Path worldDir;
    private final Map<String, RuleEntry<?>> rules = new LinkedHashMap<>();
    private final Map<String, CommandSpec> commands = new LinkedHashMap<>();
    private final Map<Class<?>, List<EventListener<?>>> listeners = new LinkedHashMap<>();
    private final Map<String, String> savedCarpetConf = new java.util.TreeMap<>(java.util.Comparator.comparing(key -> key.toLowerCase(Locale.ENGLISH)));
    private final List<MockTask> tickTasks = new ArrayList<>();
    private long tick;
    private long sequence;
    private final java.util.NavigableSet<MockTask> delayedTasks = new java.util.TreeSet<>(
            java.util.Comparator.comparingLong((MockTask task) -> task.due).thenComparingLong(task -> task.order));
    private long elapsedMillis;
    private final List<String> broadcasts = new ArrayList<>();
    private final List<String> consoleCommands = new ArrayList<>();
    private final Map<Class<?>, Object> capabilityInstances = new LinkedHashMap<>();
    private final Set<String> capabilityNames = new LinkedHashSet<>();
    private final List<String> onlinePlayers = new ArrayList<>();
    private boolean managedByExternal = false;
    private Path lastStagedRestoreArchive;
    private boolean shutdownRequested = false;

    public MockServerHarness(Path tempRoot) {
        this.tempRoot = tempRoot;
        this.configDir = tempRoot.resolve("config");
        this.worldDir = tempRoot.resolve("world");
        try {
            Files.createDirectories(configDir);
            Files.createDirectories(worldDir);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        capabilityNames.add("carpet.rules");
        capabilityNames.add("commands");
        capabilityNames.add("events.tick");
        capabilityNames.add("events.chat");
        capabilityNames.add("events.player");
        capabilityNames.add("events.broadcast");
        capabilityNames.add("scheduler");
        capabilityNames.add("world.save");
    }

    public <T> MockServerHarness registerCapability(String name, Class<T> type, T instance) {
        capabilityNames.add(name);
        capabilityInstances.put(type, instance);
        return this;
    }

    public MockServerHarness setServerIdentity(String modName, String adapterId) {
        return setServerIdentity(modName, adapterId, "1.0.0");
    }

    public MockServerHarness setServerIdentity(String modName, String adapterId, String adapterVersion) {
        this.providerVersion = SemVer.parse(adapterVersion);
        this.modName = modName;
        this.providerId = adapterId;
        return this;
    }

    public MockServerHarness setManagedByExternal(boolean managed) {
        this.managedByExternal = managed;
        return this;
    }

    public MockServerHarness addOnlinePlayer(String name) {
        this.onlinePlayers.add(name);
        return this;
    }

    public MockServerHarness putSavedCarpetConf(String ruleName, String value) {
        savedCarpetConf.put(ruleName, value);
        return this;
    }

    public Map<String, String> savedCarpetConf() {
        return Collections.unmodifiableMap(savedCarpetConf);
    }

    private final Map<Extension, List<EventListener<?>>> lifecycleListeners = new java.util.IdentityHashMap<>();
    private final Set<Extension> stopping = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final Set<String> activeIds = new LinkedHashSet<>();
    private final Map<Extension, List<Runnable>> registrations = new java.util.IdentityHashMap<>();

    public boolean loadExtension(Extension extension, ExtensionMetadata metadata) throws Exception {
        if (registrations.containsKey(extension)) throw new IllegalStateException("Extension already loaded");
        if (!ApiVersion.CURRENT_SEMVER.satisfies(metadata.apiVersion())) {
            throw new IllegalStateException("Unsupported API version: " + metadata.apiVersion());
        }
        if (!metadata.adapters().isEmpty()) {
            String range = metadata.adapters().get(providerId);
            if (range == null || !providerVersion.satisfies(range)) {
                throw new IllegalStateException("Incompatible mock adapter: " + providerId + " " + providerVersion);
            }
        }
        for (String required : metadata.capabilities().required()) {
            if (!capabilityNames.contains(required)) {
                throw new IllegalStateException("Extension " + metadata.id() + " requires unsupported capability " + required);
            }
        }
        List<Runnable> undoStack = new ArrayList<>();
        Path extDataDir = tempRoot.resolve("data").resolve(metadata.id());
        Files.createDirectories(extDataDir);

        Set<String> existingRules = new LinkedHashSet<>(rules.keySet());
        ExtensionContext ctx = createContext(extension, metadata, extDataDir, undoStack);
        if (!activeIds.add(metadata.id())) throw new IllegalStateException("Duplicate extension id: " + metadata.id());
        undoStack.add(() -> activeIds.remove(metadata.id()));
        lifecycleListeners.put(extension, new ArrayList<>());
        undoStack.add(() -> lifecycleListeners.remove(extension));
        registrations.put(extension, undoStack);
        boolean loaded = false;
        try {
            extension.onInitialize(ctx);
            if (registrations.get(extension) != undoStack) return false;
            notifyLoaded(extension, existingRules, undoStack);
            loaded = registrations.get(extension) == undoStack;
            return loaded;
        } finally {
            if (!loaded && registrations.get(extension) == undoStack) unregister(extension);
        }
    }

    private void notifyLoaded(Extension extension, Set<String> existingRules, List<Runnable> registration) {
        // Apply saved carpet.conf values
        for (Map.Entry<String, String> e : new LinkedHashMap<>(savedCarpetConf).entrySet()) {
            if (!existingRules.contains(e.getKey().toLowerCase(Locale.ENGLISH))) {
                if (registrations.get(extension) != registration) return;
                setRule(e.getKey(), e.getValue(), true, DefaultAction.NONE);
            }
        }
        if (registrations.get(extension) != registration) return;
        notifyObserver("onRulesApplied", () -> extension.onRulesApplied(snapshot()));
        if (registrations.get(extension) != registration) return;
        notifyObserver("onServerLoaded", () -> extension.onServerLoaded(new ServerContext() {
            @Override public String serverModName() { return modName; }
            @Override public String minecraftVersion() { return "1.12.2"; }
            @Override public String adapterId() { return providerId; }
            @Override public int onlinePlayerCount() { return onlinePlayers.size(); }
        }));
        if (registrations.get(extension) != registration) return;
        dispatch(new ServerLifecycleEvent(ServerLifecycleEvent.Stage.SERVER_LOADED), lifecycleListeners.get(extension));
        if (registrations.get(extension) != registration) return;
        notifyObserver("onWorldsLoaded", () -> extension.onWorldsLoaded(new WorldContext() {
            @Override public String levelName() { return "world"; }
            @Override public Path worldDirectory() { return worldDir; }
            @Override public int dimensionCount() { return 3; }
        }));
        if (registrations.get(extension) != registration) return;
        dispatch(new ServerLifecycleEvent(ServerLifecycleEvent.Stage.WORLDS_LOADED), lifecycleListeners.get(extension));
    }

    private static void notifyObserver(String stage, Runnable callback) {
        try {
            callback.run();
        } catch (Throwable failure) {
            Logger.getLogger("mccextensions.test").log(java.util.logging.Level.WARNING, stage + " failed", failure);
        }
    }

    private void unregister(Extension extension) {
        List<Runnable> undo = registrations.remove(extension);
        if (undo == null) return;
        for (int i = undo.size() - 1; i >= 0; i--) undo.get(i).run();
        undo.clear();
    }

    public void shutdownExtension(Extension extension) {
        if (!registrations.containsKey(extension) || !stopping.add(extension)) return;
        try {
            dispatch(new ServerLifecycleEvent(ServerLifecycleEvent.Stage.SHUTTING_DOWN), lifecycleListeners.get(extension));
            notifyObserver("onShutdown", () -> extension.onShutdown(() -> "test-shutdown"));
        } finally {
            unregister(extension);
            stopping.remove(extension);
        }
    }

    public boolean setRule(String ruleName, String value) {
        return setRule(ruleName, value, false, DefaultAction.NONE);
    }

    public boolean setRuleDefault(String ruleName, String value) {
        return setRule(ruleName, value, false, DefaultAction.SAVE);
    }

    public boolean removeRuleDefault(String ruleName) {
        RuleEntry<?> entry = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        if (entry == null) return false;
        return setRule(ruleName, RuleDefinition.formatValue(entry.def.defaultValue()), false, DefaultAction.REMOVE);
    }

    private enum DefaultAction { NONE, SAVE, REMOVE }

    @SuppressWarnings("unchecked")
    private boolean setRule(String ruleName, String value, boolean fromConfig, DefaultAction action) {
        RuleEntry<Object> entry = (RuleEntry<Object>) rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        if (entry == null) return false;
        Object parsed = RuleDefinition.parseValue(entry.def.type(), value);
        if (parsed == null || (action == DefaultAction.SAVE && !RuleDefinition.canPersistValue(RuleDefinition.formatValue(parsed)))) return false;
        RuleChangeContext changeCtx = new RuleChangeContext() {
            @Override public String ruleName() { return entry.def.name(); }
            @Override public String rawValue() { return value; }
            @Override public boolean fromConfig() { return fromConfig; }
        };
        if (entry.def.validator() != null) {
            try {
                ValidationResult res = entry.def.validator().validate(changeCtx, parsed);
                if (res == null || !res.isValid()) return false;
            } catch (Throwable failure) {
                Logger.getLogger("mccextensions.test").log(java.util.logging.Level.WARNING,
                        "Validator failed for " + ruleName, failure);
                return false;
            }
        }
        if (action == DefaultAction.SAVE) savedCarpetConf.put(entry.def.name(), RuleDefinition.formatValue(parsed));
        if (action == DefaultAction.REMOVE) savedCarpetConf.remove(entry.def.name());
        Object old = entry.value;
        entry.value = parsed;
        for (RuleChangeListener<Object> l : entry.listeners) {
            try {
                l.onChanged(changeCtx, old, parsed);
            } catch (Throwable failure) {
                Logger.getLogger("mccextensions.test").log(java.util.logging.Level.WARNING,
                        "Rule listener failed for " + ruleName, failure);
            }
        }
        return true;
    }

    public boolean hasRule(String name) {
        return rules.containsKey(name.toLowerCase(Locale.ENGLISH));
    }

    public String getRule(String name) {
        RuleEntry<?> e = rules.get(name.toLowerCase(Locale.ENGLISH));
        return e == null ? "false" : RuleDefinition.formatValue(e.value);
    }

    public String actualRuleName(String name) {
        RuleEntry<?> e = rules.get(name.toLowerCase(Locale.ENGLISH));
        return e == null ? name : e.def.name();
    }

    public boolean hasCommand(String name) {
        return commands.containsKey(name.toLowerCase(Locale.ENGLISH));
    }

    public void executeCommand(CommandSender sender, String line) throws Exception {
        String trimmed = line.startsWith("/") ? line.substring(1).trim() : line.trim();
        String[] parts = trimmed.split("\\s+");
        String cmdName = parts[0].toLowerCase(Locale.ENGLISH);
        CommandSpec spec = commands.get(cmdName);
        if (spec == null) {
            throw new IllegalArgumentException("Unknown command: " + cmdName);
        }
        String denial = permissionDenial(spec, sender);
        if (denial != null) throw new SecurityException(denial);
        String[] args = new String[Math.max(0, parts.length - 1)];
        if (args.length > 0) System.arraycopy(parts, 1, args, 0, args.length);
        spec.executor().execute(buildCommandContext(sender, spec.name(), args));
    }

    private String permissionDenial(CommandSpec spec, CommandSender sender) {
        if (spec.requiredOpLevel() > 0 && (sender == null || !sender.hasPermission(spec.requiredOpLevel(), spec.name()))) {
            return "Permission denied for /" + spec.name();
        }
        if (spec.permissionRule() != null && !checkRulePermission(spec.permissionRule(), sender, spec.name())) {
            return "Command disabled by Carpet rule " + spec.permissionRule();
        }
        return null;
    }

    public List<String> completeCommand(CommandSender sender, String cmdName, String... args) {
        CommandSpec spec = commands.get(cmdName.toLowerCase(Locale.ENGLISH));
        if (spec == null || permissionDenial(spec, sender) != null) return Collections.emptyList();
        return spec.completer().complete(buildCommandContext(sender, spec.name(), args));
    }

    public void advanceTimeMillis(long millis) {
        if (millis < 0) throw new IllegalArgumentException("Time cannot move backwards");
        long end = Math.addExact(elapsedMillis, millis);
        while (!delayedTasks.isEmpty() && delayedTasks.first().due <= end) {
            MockTask task = delayedTasks.pollFirst();
            task.owner.remove(task);
            elapsedMillis = task.due;
            task.run();
        }
        elapsedMillis = Math.max(elapsedMillis, end);
    }

    public <T> void fireEvent(T event) {
        if (event instanceof TickEvent && ((TickEvent) event).phase() == TickEvent.Phase.START) {
            tick++;
            for (MockTask task : new ArrayList<>(tickTasks)) {
                if (!task.cancelled && task.due <= tick) {
                    task.due = tick + task.period;
                    task.run();
                }
            }
        }
        dispatch(event, listeners.get(event.getClass()));
    }

    @SuppressWarnings("unchecked")
    private <T> void dispatch(T event, List<EventListener<?>> list) {
        if (list == null) return;
        for (EventListener<?> listener : new ArrayList<>(list)) {
            try {
                ((EventListener<T>) listener).onEvent(event);
            } catch (Throwable failure) {
                Logger.getLogger("mccextensions.test").log(java.util.logging.Level.WARNING,
                        "Listener failed for " + event.getClass().getName(), failure);
            }
        }
    }

    public List<String> broadcasts() { return Collections.unmodifiableList(broadcasts); }
    public List<String> consoleCommands() { return Collections.unmodifiableList(consoleCommands); }
    public Path configDirectory() { return configDir; }
    public Path worldDirectory() { return worldDir; }
    public Path lastStagedRestoreArchive() { return lastStagedRestoreArchive; }
    public boolean isShutdownRequested() { return shutdownRequested; }

    private boolean checkRulePermission(String ruleName, CommandSender sender, String cmdName) {
        String val = getRule(ruleName);
        if ("true".equalsIgnoreCase(val) || "0".equals(val)) return true;
        if ("false".equalsIgnoreCase(val)) return false;
        if ("ops".equalsIgnoreCase(val)) return sender != null && sender.hasPermission(2, cmdName);
        if (val.matches("[0-4]")) return sender != null && sender.hasPermission(Integer.parseInt(val), cmdName);
        return false;
    }

    private RuleSnapshot snapshot() {
        Map<String, String> snap = new java.util.TreeMap<>(java.util.Comparator.comparing(key -> key.toLowerCase(Locale.ENGLISH)));
        for (RuleEntry<?> e : rules.values()) {
            snap.put(e.def.name(), RuleDefinition.formatValue(e.value));
        }
        return new RuleSnapshot() {
            @Override public String get(String ruleName) { return snap.getOrDefault(ruleName, "false"); }
            @Override public Map<String, String> allValues() { return Collections.unmodifiableMap(snap); }
        };
    }

    private CommandContext buildCommandContext(CommandSender sender, String cmdName, String[] args) {
        return new CommandContext() {
            @Override public CommandSender sender() { return sender; }
            @Override public String commandName() { return cmdName; }
            @Override public String[] args() { return args; }
            @Override public boolean isPermittedByRule(String ruleName) { return checkRulePermission(ruleName, sender, cmdName); }
            @Override public ServerExecutor server() { return mockExecutor(); }
            @Override public MessageService messages() { return mockMessages(); }
            @Override public List<String> onlinePlayerNames() { return Collections.unmodifiableList(onlinePlayers); }
        };
    }

    private ServerExecutor mockExecutor() {
        return new ServerExecutor() {
            @Override public boolean isMainThread() { return true; }
            @Override public Future<?> runOnMainThread(Runnable task) {
                return callOnMainThread(() -> {
                    task.run();
                    return null;
                });
            }
            @Override public <V> Future<V> callOnMainThread(Callable<V> task) {
                try {
                    return CompletableFuture.completedFuture(task.call());
                } catch (Exception e) {
                    CompletableFuture<V> f = new CompletableFuture<>();
                    f.completeExceptionally(e);
                    return f;
                }
            }
            @Override public int executeConsoleCommand(String commandLine) {
                consoleCommands.add(commandLine);
                return 1;
            }
        };
    }

    private MessageService mockMessages() {
        return new MessageService() {
            @Override public void broadcast(TextComponent message) { broadcasts.add(message.toPlainText()); }
            @Override public void broadcast(TextComponent message, String originTag) { broadcasts.add(message.toPlainText()); }
            @Override public void send(CommandSender target, TextComponent message) { target.sendMessage(message); }
        };
    }

    private ExtensionContext createContext(Extension extension, ExtensionMetadata meta, Path extDataDir, List<Runnable> undo) {
        Runnable ensureActive = () -> {
            if (stopping.contains(extension) || registrations.get(extension) != undo) {
                throw new IllegalStateException("Inactive extension: " + meta.id());
            }
        };
        Logger log = Logger.getLogger("mccextensions.test." + meta.id());
        RuleRegistry ruleRegistry = new RuleRegistry() {
            @Override
            public <T> RuleHandle<T> register(RuleDefinition<T> definition) {
                ensureActive.run();
                String key = definition.name().toLowerCase(Locale.ENGLISH);
                if (rules.containsKey(key)) {
                    throw new IllegalStateException("Duplicate rule: " + definition.name());
                }
                RuleEntry<T> entry = new RuleEntry<>(definition);
                rules.put(key, entry);
                undo.add(() -> rules.remove(key));
                return entry;
            }
            @Override public boolean hasRule(String ruleName) { return MockServerHarness.this.hasRule(ruleName); }
            @Override public String getValue(String ruleName) { return MockServerHarness.this.getRule(ruleName); }
        };

        CommandRegistry cmdRegistry = spec -> {
            ensureActive.run();
            String key = spec.name().toLowerCase(Locale.ENGLISH);
            if (commands.containsKey(key)) {
                throw new IllegalStateException("Duplicate command: " + spec.name());
            }
            for (String alias : spec.aliases()) {
                if (commands.containsKey(alias.toLowerCase(Locale.ENGLISH))) {
                    throw new IllegalStateException("Duplicate command alias: " + alias);
                }
            }
            commands.put(key, spec);
            undo.add(() -> commands.remove(key));
            for (String alias : spec.aliases()) {
                String aKey = alias.toLowerCase(Locale.ENGLISH);
                commands.put(aKey, spec);
                undo.add(() -> commands.remove(aKey));
            }
        };

        EventBus eventBus = new EventBus() {
            @Override
            public <T> Subscription subscribe(Class<T> eventType, EventListener<T> listener) {
                ensureActive.run();
                List<EventListener<?>> list = listeners.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>());
                EventListener<T> registration = listener::onEvent;
                list.add(registration);
                List<EventListener<?>> lifecycle = lifecycleListeners.get(extension);
                if (ServerLifecycleEvent.class.equals(eventType)) lifecycle.add(registration);
                Subscription sub = () -> {
                    list.remove(registration);
                    if (ServerLifecycleEvent.class.equals(eventType)) lifecycle.remove(registration);
                };
                undo.add(sub::unsubscribe);
                return sub;
            }
        };

        Set<MockTask> tasks = new LinkedHashSet<>();
        undo.add(() -> new ArrayList<>(tasks).forEach(MockTask::cancel));
        Scheduler scheduler = new Scheduler() {
            @Override public TaskHandle runAsync(Runnable task) {
                ensureActive.run();
                notifyObserver("Scheduled task", task);
                return new DummyTaskHandle();
            }
            @Override public TaskHandle scheduleAsync(Runnable task, long delayMillis) {
                ensureActive.run();
                if (delayMillis <= 0) return runAsync(task);
                return new MockTask(task, Math.addExact(elapsedMillis, delayMillis), 0, delayedTasks, tasks);
            }
            @Override public TaskHandle scheduleRepeatingTicks(Runnable task, int initialDelayTicks, int periodTicks) {
                ensureActive.run();
                if (periodTicks <= 0) throw new IllegalArgumentException("periodTicks must be > 0");
                return new MockTask(task, tick + 1 + Math.max(0, initialDelayTicks), periodTicks, tickTasks, tasks);
            }
        };

        WorldSaveService saveService = offThreadAction -> offThreadAction.run(worldDir);

        LifecycleService lifecycleService = new LifecycleService() {
            @Override public boolean isManagedByExternalSupervisor() { return managedByExternal; }
            @Override public void requestShutdown() {
                ensureActive.run();
                shutdownRequested = true;
            }
            @Override public void requestStagedRestore(Path backupArchive, String worldFolderName, boolean createPreRestoreBackup) {
                ensureActive.run();
                if (managedByExternal) {
                    throw new IllegalStateException("Staged restore is disabled under external supervisor (MCDR)");
                }
                lastStagedRestoreArchive = backupArchive;
                shutdownRequested = true;
            }
        };

        CapabilityRegistry capRegistry = new CapabilityRegistry() {
            @Override public boolean has(String capabilityName) { return capabilityNames.contains(capabilityName); }
            @Override @SuppressWarnings("unchecked")
            public <T> Optional<T> get(Class<T> capabilityType) {
                return Optional.ofNullable((T) capabilityInstances.get(capabilityType));
            }
            @Override public Set<String> supportedNames() { return Collections.unmodifiableSet(capabilityNames); }
        };

        return new ExtensionContext() {
            @Override public ExtensionMetadata metadata() { return meta; }
            @Override public Path configDirectory() { return configDir; }
            @Override public Path dataDirectory() { return extDataDir; }
            @Override public Logger logger() { return log; }
            @Override public RuleRegistry rules() { return ruleRegistry; }
            @Override public CommandRegistry commands() { return cmdRegistry; }
            @Override public EventBus events() { return eventBus; }
            @Override public Scheduler scheduler() { return scheduler; }
            @Override public ServerExecutor server() { return mockExecutor(); }
            @Override public MessageService messages() { return mockMessages(); }
            @Override public WorldSaveService worldSave() { return saveService; }
            @Override public LifecycleService lifecycle() { return lifecycleService; }
            @Override public CapabilityRegistry capabilities() { return capRegistry; }
        };
    }

    private final class MockTask implements Scheduler.TaskHandle {
        private final long order = sequence++;
        private final Runnable action;
        private final int period;
        private final java.util.Collection<MockTask> queue;
        private final Set<MockTask> owner;
        private long due;
        private boolean cancelled;

        MockTask(Runnable action, long due, int period, java.util.Collection<MockTask> queue, Set<MockTask> owner) {
            this.action = action;
            this.due = due;
            this.period = period;
            this.queue = queue;
            this.owner = owner;
            queue.add(this);
            owner.add(this);
        }

        void run() {
            try {
                action.run();
            } catch (Throwable failure) {
                Logger.getLogger("mccextensions.test").log(java.util.logging.Level.WARNING,
                        "Scheduled task failed", failure);
            }
        }

        @Override public void cancel() {
            if (cancelled) return;
            cancelled = true;
            queue.remove(this);
            owner.remove(this);
        }

        @Override public boolean isCancelled() { return cancelled; }
    }

    private static final class DummyTaskHandle implements Scheduler.TaskHandle {
        private boolean cancelled;
        @Override public void cancel() { cancelled = true; }
        @Override public boolean isCancelled() { return cancelled; }
    }

    private static final class RuleEntry<T> implements RuleHandle<T> {
        final RuleDefinition<T> def;
        volatile T value;
        final List<RuleChangeListener<T>> listeners = new CopyOnWriteArrayList<>();

        RuleEntry(RuleDefinition<T> def) {
            this.def = def;
            this.value = def.defaultValue();
        }

        @Override public String name() { return def.name(); }
        @Override public Class<T> type() { return def.type(); }
        @Override public T get() { return value; }
        @Override public String getAsString() { return RuleDefinition.formatValue(value); }
        @Override public T getDefault() { return def.defaultValue(); }
        @Override public String getDefaultAsString() { return RuleDefinition.formatValue(def.defaultValue()); }
        @Override public boolean isDefault() { return get().equals(getDefault()); }
        @Override public Subscription onChange(RuleChangeListener<T> listener) {
            RuleChangeListener<T> registration = listener::onChanged;
            listeners.add(registration);
            return () -> listeners.remove(registration);
        }
    }
}
