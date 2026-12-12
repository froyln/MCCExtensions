package dev.mccextensions.adapter.kisde1122.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.GsonBuilder;
import dev.mccextensions.adapter.kisde1122.NotchMappings1122;
import dev.mccextensions.api.ServerContext;
import dev.mccextensions.api.WorldContext;
import dev.mccextensions.api.adapter.AdapterConfig;
import dev.mccextensions.api.adapter.ServerBridge;
import dev.mccextensions.api.capability.CapabilityRegistry;
import dev.mccextensions.api.capability.ChunkMapTelemetryCapability;
import dev.mccextensions.api.capability.ChunkPregenCapability;
import dev.mccextensions.api.capability.RngManipulationCapability;
import dev.mccextensions.api.command.CommandContext;
import dev.mccextensions.api.command.CommandSender;
import dev.mccextensions.api.command.CommandSpec;
import dev.mccextensions.api.command.TextComponent;
import dev.mccextensions.api.service.LifecycleService;
import dev.mccextensions.api.service.MessageService;
import dev.mccextensions.api.service.ServerExecutor;
import dev.mccextensions.api.service.WorldSaveService;
import dev.mccextensions.runtime.MCCExtensionsRuntime;
import dev.mccextensions.runtime.RuntimeBridge;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Runtime bridge connecting MCCExtensions public API services & capabilities to a live
 * Kisde-Carpet 1.12.2 MinecraftServer instance via verified Notch symbols.
 */
public final class KisdeServerBridge implements ServerBridge {
    private final Object mcServer;
    private final ClassLoader serverCl;
    private final AdapterConfig config;
    private final Set<String> supportedCapabilities;
    private final ExecutorService snapshotWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MCCExtensions-SnapshotIO");
        t.setDaemon(true);
        return t;
    });

    private final Class<?> mcServerClass;
    private final Class<?> iCommandClass;
    private final Class<?> iCommandSenderClass;
    private final Class<?> iTextComponentClass;
    private final Method parseText;
    private final Class<?> playerListClass;
    private final Class<?> worldServerClass;
    private final Class<?> chunkProviderServerClass;
    private final Class<?> entityPlayerMPClass;
    private final Class<?> carpetSettingsClass;

    private final Map<Class<?>, Object> capabilityInstances = new LinkedHashMap<>();

    public KisdeServerBridge(Object minecraftServer, AdapterConfig config, Set<String> supportedCapabilities) {
        this.mcServer = minecraftServer;
        this.serverCl = minecraftServer.getClass().getClassLoader();
        this.config = config;
        this.supportedCapabilities = supportedCapabilities;
        try {
            this.mcServerClass = Class.forName("net.minecraft.server.MinecraftServer", false, serverCl);
            this.iCommandClass = Class.forName(NotchMappings1122.ICOMMAND, false, serverCl);
            this.iCommandSenderClass = Class.forName(NotchMappings1122.ICOMMAND_SENDER, false, serverCl);
            this.iTextComponentClass = Class.forName(NotchMappings1122.ITEXT_COMPONENT, false, serverCl);
            this.parseText = Class.forName(NotchMappings1122.ITEXT_COMPONENT + "$a", false, serverCl)
                    .getMethod("a", String.class);
            this.playerListClass = Class.forName(NotchMappings1122.PLAYER_LIST, false, serverCl);
            this.worldServerClass = Class.forName(NotchMappings1122.WORLD_SERVER, false, serverCl);
            this.chunkProviderServerClass = Class.forName(NotchMappings1122.CHUNK_PROVIDER_SERVER, false, serverCl);
            this.entityPlayerMPClass = Class.forName(NotchMappings1122.ENTITY_PLAYER_MP, false, serverCl);
            this.carpetSettingsClass = Class.forName("carpet.CarpetSettings", false, serverCl);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed resolving Kisde-Carpet 1.12.2 classes", e);
        }

        MCCExtensionsRuntime.get().rules().setBuiltInRuleChecker(KisdeCarpetConfHelper::invokeCarpetHasRule);
        capabilityInstances.put(ChunkPregenCapability.class, createChunkPregenCapability());
        capabilityInstances.put(ChunkMapTelemetryCapability.class, createChunkMapTelemetryCapability());
        if (supportedCapabilities.contains("rng.manipulation")) {
            capabilityInstances.put(RngManipulationCapability.class, createRngCapability());
        }
    }

    @Override
    public ServerExecutor executor() {
        return new ServerExecutor() {
            @Override
            public boolean isMainThread() {
                try {
                    Method m = mcServerClass.getMethod("aF");
                    return Boolean.TRUE.equals(m.invoke(mcServer));
                } catch (Exception e) {
                    return false;
                }
            }

            @Override
            public Future<?> runOnMainThread(Runnable task) {
                return callOnMainThread(() -> {
                    task.run();
                    return null;
                });
            }

            @Override
            @SuppressWarnings("unchecked")
            public <V> Future<V> callOnMainThread(Callable<V> task) {
                try {
                    Method m = mcServerClass.getMethod("a", Callable.class);
                    return (Future<V>) m.invoke(mcServer, task);
                } catch (Exception e) {
                    CompletableFuture<V> f = new CompletableFuture<>();
                    f.completeExceptionally(e);
                    return f;
                }
            }

            @Override
            public int executeConsoleCommand(String commandLine) {
                try {
                    Object cmdMgr = mcServerClass.getMethod("N").invoke(mcServer);
                    Method exec = cmdMgr.getClass().getMethod("a", iCommandSenderClass, String.class);
                    return ((Integer) exec.invoke(cmdMgr, mcServer, commandLine)).intValue();
                } catch (Exception e) {
                    throw new RuntimeException("Failed executing console command: " + commandLine, e);
                }
            }
        };
    }

    @Override
    public MessageService messages() {
        return new MessageService() {
            @Override
            public void broadcast(TextComponent message) {
                broadcast(message, null);
            }

            @Override
            public void broadcast(TextComponent message, String originTag) {
                Runnable send = () -> {
                    RuntimeBridge.setActiveBroadcastOrigin(originTag);
                    try {
                        Object playerList = mcServerClass.getMethod("am").invoke(mcServer);
                        if (playerList != null) {
                            Object mcComp = toMinecraftText(message);
                            Method sendMsg = playerListClass.getMethod("a", iTextComponentClass, boolean.class);
                            sendMsg.invoke(playerList, mcComp, Boolean.FALSE);
                        }
                    } catch (Exception e) {
                        System.err.println("[MCCExtensions] Failed broadcasting message: " + e);
                    } finally {
                        RuntimeBridge.setActiveBroadcastOrigin(null);
                    }
                };
                if (executor().isMainThread()) send.run();
                else executor().runOnMainThread(send);
            }

            @Override
            public void send(CommandSender target, TextComponent message) {
                target.sendMessage(message);
            }
        };
    }

    @Override
    public WorldSaveService worldSave() {
        return offThreadAction -> {
            assertMainThread("WorldSaveService.withConsistentSnapshot must be initiated on the server thread");
            Object[] worlds = getWorldsArray();
            boolean[] prevDisable = new boolean[worlds.length];
            Field disableField = worldServerClass.getField("b"); // disableLevelSaving
            Method saveAllChunks = worldServerClass.getMethod("a", boolean.class, Class.forName(NotchMappings1122.IPROGRESS_UPDATE, false, serverCl));
            Method flushToDisk = worldServerClass.getMethod("q");

            Object playerList = mcServerClass.getMethod("am").invoke(mcServer);
            if (playerList != null) {
                playerListClass.getMethod("j").invoke(playerList); // saveAllPlayerData
            }
            int captured = 0;
            try {
                for (int i = 0; i < worlds.length; i++) {
                    if (worlds[i] == null) continue;
                    prevDisable[i] = disableField.getBoolean(worlds[i]);
                    captured = i + 1;
                    disableField.setBoolean(worlds[i], false);
                    saveAllChunks.invoke(worlds[i], Boolean.TRUE, null);
                    flushToDisk.invoke(worlds[i]);
                    disableField.setBoolean(worlds[i], true);
                }

                Path worldDir = worldContext().worldDirectory();
                CompletableFuture.runAsync(() -> {
                    try {
                        offThreadAction.run(worldDir);
                    } catch (Exception e) {
                        throw new java.util.concurrent.CompletionException(e);
                    }
                }, snapshotWorker).join();
            } finally {
                for (int i = 0; i < captured; i++) {
                    if (worlds[i] != null) disableField.setBoolean(worlds[i], prevDisable[i]);
                }
            }
        };
    }

    @Override
    public LifecycleService lifecycle() {
        return new LifecycleService() {
            @Override
            public boolean isManagedByExternalSupervisor() {
                return config.managedByExternalSupervisor();
            }

            @Override
            public void requestShutdown() {
                initiateServerShutdown();
            }

            @Override
            public void requestStagedRestore(Path backupArchive, String worldFolderName, boolean createPreRestoreBackup) {
                if (config.managedByExternalSupervisor()) {
                    throw new IllegalStateException(
                            "Live backup restore is disabled under an external supervisor (MCDReforged). "
                                    + "Stop the server and run: java -jar mccextensions.jar backup-apply");
                }
                try {
                    Path cacheDir = config.serverDir().getParent().resolve("mccextensions").resolve("cache");
                    MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
                    if (rt != null) {
                        cacheDir = config.serverDir().resolve(".mccextensions-pending-restore.json");
                    } else {
                        cacheDir = config.serverDir().resolve(".mccextensions-pending-restore.json");
                    }
                    Map<String, Object> manifest = new LinkedHashMap<>();
                    manifest.put("backupArchive", backupArchive.toAbsolutePath().toString());
                    manifest.put("worldFolderName", worldFolderName);
                    manifest.put("createPreRestoreBackup", createPreRestoreBackup);
                    Gson gson = new GsonBuilder().setPrettyPrinting().create();
                    Files.write(cacheDir, gson.toJson(manifest).getBytes(StandardCharsets.UTF_8));
                    RuntimeBridge.recordFailureExitCode(EXIT_CODE_STAGED_RESTORE);
                    initiateServerShutdown();
                } catch (Exception e) {
                    throw new RuntimeException("Failed staging backup restore", e);
                }
            }
        };
    }

    @Override
    public CapabilityRegistry capabilities() {
        return new CapabilityRegistry() {
            @Override public boolean has(String capabilityName) { return supportedCapabilities.contains(capabilityName); }
            @Override @SuppressWarnings("unchecked")
            public <T> Optional<T> get(Class<T> capabilityType) {
                return Optional.ofNullable((T) capabilityInstances.get(capabilityType));
            }
            @Override public Set<String> supportedNames() { return supportedCapabilities; }
        };
    }

    @Override
    public ServerContext serverContext() {
        return new ServerContext() {
            @Override public String serverModName() { return "Kisde-Carpet"; }
            @Override public String minecraftVersion() { return "1.12.2"; }
            @Override public String adapterId() { return "kisde-carpet-1.12.2"; }
            @Override public int onlinePlayerCount() { return onlinePlayerNames().size(); }
        };
    }

    @Override
    public WorldContext worldContext() {
        return new WorldContext() {
            @Override
            public String levelName() {
                try {
                    String f = (String) mcServerClass.getMethod("S").invoke(mcServer);
                    return f == null ? "world" : f;
                } catch (Exception e) {
                    return "world";
                }
            }

            @Override
            public Path worldDirectory() {
                return config.serverDir().resolve(levelName());
            }

            @Override
            public int dimensionCount() {
                try {
                    return getWorldsArray().length;
                } catch (Exception e) {
                    return 3;
                }
            }
        };
    }

    @Override
    public Path carpetConfPath() {
        try {
            Object anvil = mcServerClass.getMethod("W").invoke(mcServer); // getActiveAnvilConverter
            String folder = (String) mcServerClass.getMethod("S").invoke(mcServer); // getFolderName
            if (anvil != null && folder != null) {
                Method getFile = anvil.getClass().getMethod("b", String.class, String.class);
                File f = (File) getFile.invoke(anvil, folder, "carpet.conf");
                if (f != null) return f.toPath();
            }
        } catch (Exception ignored) {
        }
        return worldContext().worldDirectory().resolve("carpet.conf");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Runnable registerCommand(CommandSpec spec) {
        try {
            Object cmdHandler = mcServerClass.getMethod("N").invoke(mcServer);
            KisdeCommandDelegate delegate = new KisdeCommandDelegate() {
                @Override public String getName() { return spec.name(); }
                @Override public String getUsage(Object sender) { return spec.usage(); }
                @Override public List<String> getAliases() { return spec.aliases(); }
                @Override public int getRequiredPermissionLevel() { return spec.requiredOpLevel(); }

                @Override
                public boolean checkPermission(Object server, Object rawSender) {
                    CommandSender sender = wrapSender(rawSender);
                    if (spec.requiredOpLevel() > 0 && !sender.hasPermission(spec.requiredOpLevel(), spec.name())) {
                        return false;
                    }
                    return true;
                }

                @Override
                public void execute(Object server, Object rawSender, String[] args) {
                    CommandSender sender = wrapSender(rawSender);
                    if (spec.permissionRule() != null && !isPermittedByRule(spec.permissionRule(), sender, spec.name())) {
                        sender.sendMessage(TextComponent.plain("Command is disabled in carpet settings (" + spec.permissionRule() + ")"));
                        return;
                    }
                    try {
                        spec.executor().execute(buildCommandContext(sender, spec.name(), args));
                    } catch (Throwable t) {
                        sender.sendMessage(TextComponent.plain("Error executing /" + spec.name() + ": " + t.getMessage()));
                    }
                }

                @Override
                public List<String> getTabCompletions(Object server, Object rawSender, String[] args, Object blockPos) {
                    CommandSender sender = wrapSender(rawSender);
                    if (spec.permissionRule() != null && !isPermittedByRule(spec.permissionRule(), sender, spec.name())) {
                        return Collections.emptyList();
                    }
                    List<String> res = spec.completer().complete(buildCommandContext(sender, spec.name(), args));
                    return res == null ? Collections.<String>emptyList() : res;
                }
            };

            Object proxy = KisdeCommandProxyFactory.createProxy(delegate, serverCl);
            Class<?> handlerBase = Class.forName(NotchMappings1122.COMMAND_HANDLER, false, serverCl);
            Field mapField = handlerBase.getDeclaredField("b");
            mapField.setAccessible(true);
            Map<String, Object> commands = (Map<String, Object>) mapField.get(cmdHandler);
            if (commands.containsKey(spec.name()) || !Collections.disjoint(commands.keySet(), spec.aliases())) {
                throw new IllegalStateException("Command name or alias already registered: " + spec.name());
            }
            Method reg = handlerBase.getMethod("a", iCommandClass);
            reg.invoke(cmdHandler, proxy);

            return () -> {
                try {
                    Field setField = handlerBase.getDeclaredField("c"); // commandSet
                    setField.setAccessible(true);
                    Map<String, Object> cmdMap = (Map<String, Object>) mapField.get(cmdHandler);
                    Set<Object> cmdSet = (Set<Object>) setField.get(cmdHandler);
                    cmdSet.remove(proxy);
                    if (cmdMap.get(spec.name()) == proxy) {
                        cmdMap.remove(spec.name());
                    }
                    for (String alias : spec.aliases()) {
                        if (cmdMap.get(alias) == proxy) {
                            cmdMap.remove(alias);
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[MCCExtensions] Failed unregistering command /" + spec.name() + ": " + e);
                }
            };
        } catch (Exception e) {
            throw new RuntimeException("Failed registering command /" + spec.name(), e);
        }
    }

    @Override
    public void notifyCarpetClientRuleChanged(String ruleName, String value) {
        try {
            Class<?> changer = Class.forName("carpet.carpetclient.CarpetClientRuleChanger", false, serverCl);
            Method m = changer.getMethod("updateCarpetClientsRule", String.class, String.class);
            m.invoke(null, ruleName, value);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void initiateServerShutdown() {
        try {
            mcServerClass.getMethod("x").invoke(mcServer); // initiateShutdown()
        } catch (Exception e) {
            System.err.println("[MCCExtensions] Failed calling initiateShutdown: " + e);
        }
    }

    @Override
    public List<String> onlinePlayerNames() {
        try {
            Object pl = mcServerClass.getMethod("am").invoke(mcServer);
            if (pl == null) return Collections.emptyList();
            String[] names = (String[]) playerListClass.getMethod("f").invoke(pl);
            return names == null ? Collections.<String>emptyList() : Arrays.asList(names);
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private CommandSender wrapSender(Object rawSender) {
        return new CommandSender() {
            @Override
            public String name() {
                try {
                    return (String) iCommandSenderClass.getMethod("h_").invoke(rawSender);
                } catch (Exception e) {
                    return "Unknown";
                }
            }

            @Override
            public boolean isPlayer() {
                return entityPlayerMPClass.isInstance(rawSender);
            }

            @Override
            public UUID playerUuid() {
                if (!isPlayer()) return null;
                try {
                    return (UUID) rawSender.getClass().getMethod("bm").invoke(rawSender);
                } catch (Exception e) {
                    return null;
                }
            }

            @Override
            public boolean hasPermission(int opLevel, String commandName) {
                try {
                    Method m = iCommandSenderClass.getMethod("a", int.class, String.class);
                    return Boolean.TRUE.equals(m.invoke(rawSender, opLevel, commandName));
                } catch (Exception e) {
                    return false;
                }
            }

            @Override
            public void sendMessage(TextComponent message) {
                try {
                    Object mcComp = toMinecraftText(message);
                    iCommandSenderClass.getMethod("a", iTextComponentClass).invoke(rawSender, mcComp);
                } catch (Exception e) {
                    System.err.println("[MCCExtensions] Failed sending command message: " + e);
                }
            }
        };
    }

    private CommandContext buildCommandContext(CommandSender sender, String name, String[] args) {
        return new CommandContext() {
            @Override public CommandSender sender() { return sender; }
            @Override public String commandName() { return name; }
            @Override public String[] args() { return args; }
            @Override public boolean isPermittedByRule(String ruleName) {
                return KisdeServerBridge.this.isPermittedByRule(ruleName, sender, name);
            }
            @Override public ServerExecutor server() { return executor(); }
            @Override public MessageService messages() { return KisdeServerBridge.this.messages(); }
            @Override public List<String> onlinePlayerNames() { return KisdeServerBridge.this.onlinePlayerNames(); }
        };
    }

    private boolean isPermittedByRule(String ruleName, CommandSender sender, String cmdName) {
        try {
            String level = (String) carpetSettingsClass.getMethod("get", String.class).invoke(null, ruleName);
            if ("true".equalsIgnoreCase(level) || "0".equals(level)) return true;
            if ("false".equalsIgnoreCase(level)) return false;
            if ("ops".equalsIgnoreCase(level)) return sender.hasPermission(2, cmdName);
            if (level != null && level.matches("[0-4]")) {
                return sender.hasPermission(Integer.parseInt(level), cmdName);
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private Object toMinecraftText(TextComponent component) throws Exception {
        return parseText.invoke(null, textJson(component).toString());
    }

    static JsonObject textJson(TextComponent component) {
        JsonObject json = new JsonObject();
        json.addProperty("text", component.text());
        if (component.color() != null) json.addProperty("color", component.color().name().toLowerCase(Locale.ROOT));
        if (component.bold()) json.addProperty("bold", true);
        if (component.italic()) json.addProperty("italic", true);
        if (component.underlined()) json.addProperty("underlined", true);
        if (component.hoverText() != null) {
            JsonObject hover = new JsonObject();
            hover.addProperty("action", "show_text");
            hover.addProperty("value", component.hoverText());
            json.add("hoverEvent", hover);
        }
        if (component.clickAction() != null && component.clickValue() != null) {
            JsonObject click = new JsonObject();
            click.addProperty("action", component.clickAction().name().toLowerCase(Locale.ROOT));
            click.addProperty("value", component.clickValue());
            json.add("clickEvent", click);
        }
        if (!component.siblings().isEmpty()) {
            JsonArray extra = new JsonArray();
            for (TextComponent child : component.siblings()) extra.add(textJson(child));
            json.add("extra", extra);
        }
        return json;
    }

    private Object[] getWorldsArray() throws Exception {
        Field f = mcServerClass.getField("d");
        Object[] worlds = (Object[]) f.get(mcServer);
        return worlds == null ? new Object[0] : worlds;
    }

    private Object getWorldByDim(int dim) throws Exception {
        return mcServerClass.getMethod("a", int.class).invoke(mcServer, dim);
    }

    private void assertMainThread(String message) {
        if (!executor().isMainThread()) {
            throw new IllegalStateException(message + " (called from " + Thread.currentThread().getName() + ")");
        }
    }

    private ChunkPregenCapability createChunkPregenCapability() {
        return new ChunkPregenCapability() {
            @Override
            public boolean isChunkGenerated(int dimensionId, int chunkX, int chunkZ) {
                assertMainThread("isChunkGenerated requires server thread");
                try {
                    Object world = getWorldByDim(dimensionId);
                    Object cps = worldServerClass.getMethod("r").invoke(world);
                    Object loader = chunkProviderServerClass.getField("d").get(cps);
                    Class<?> anvil = Class.forName(NotchMappings1122.ANVIL_CHUNK_LOADER, false, serverCl);
                    if (anvil.isInstance(loader)) {
                        return Boolean.TRUE.equals(anvil.getMethod("a", int.class, int.class).invoke(loader, chunkX, chunkZ));
                    }
                    return false;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public void generateAndPopulateChunk(int dimensionId, int chunkX, int chunkZ) {
                assertMainThread("generateAndPopulateChunk requires server thread");
                try {
                    Object world = getWorldByDim(dimensionId);
                    Object cps = worldServerClass.getMethod("r").invoke(world);
                    chunkProviderServerClass.getMethod("c", int.class, int.class).invoke(cps, chunkX, chunkZ);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public void queueUnload(int dimensionId, int chunkX, int chunkZ) {
                assertMainThread("queueUnload requires server thread");
                try {
                    Object world = getWorldByDim(dimensionId);
                    Object cps = worldServerClass.getMethod("r").invoke(world);
                    Object chunk = chunkProviderServerClass.getMethod("a", int.class, int.class).invoke(cps, chunkX, chunkZ);
                    if (chunk != null) {
                        Class<?> chunkClass = Class.forName(NotchMappings1122.CHUNK, false, serverCl);
                        chunkProviderServerClass.getMethod("a", chunkClass).invoke(cps, chunk);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public int getLoadedChunkCount(int dimensionId) {
                try {
                    Object world = getWorldByDim(dimensionId);
                    Object cps = worldServerClass.getMethod("r").invoke(world);
                    return ((Integer) chunkProviderServerClass.getMethod("g").invoke(cps)).intValue();
                } catch (Exception e) {
                    return 0;
                }
            }

            @Override
            public double getRecentMspt() {
                try {
                    long[] times = (long[]) mcServerClass.getField("h").get(mcServer);
                    long sum = 0L;
                    for (long t : times) sum += t;
                    return (sum / (double) times.length) * 1.0E-6D;
                } catch (Exception e) {
                    return 0.0D;
                }
            }
        };
    }

    private ChunkMapTelemetryCapability createChunkMapTelemetryCapability() {
        return dimensionId -> {
            assertMainThread("ChunkMapTelemetryCapability.snapshot requires server thread");
            try {
                Object world = getWorldByDim(dimensionId);
                Object cps = worldServerClass.getMethod("r").invoke(world);
                Object loadedMap = chunkProviderServerClass.getField("e").get(cps);
                Set<?> dropped = (Set<?>) chunkProviderServerClass.getField("b").get(cps);
                int loaded = ((Integer) loadedMap.getClass().getMethod("size").invoke(loadedMap)).intValue();
                int capacity = 0;
                try {
                    Field nField = loadedMap.getClass().getDeclaredField("n");
                    nField.setAccessible(true);
                    capacity = nField.getInt(loadedMap);
                } catch (Exception ignored) {
                }
                return new ChunkMapTelemetryCapability.ChunkMapSnapshot(dimensionId, loaded, dropped.size(), capacity);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

    private RngManipulationCapability createRngCapability() {
        return new RngManipulationCapability() {
            @Override
            public long getWorldRandSeed(int dimensionId) {
                assertMainThread("getWorldRandSeed requires server thread");
                try {
                    Object world = getWorldByDim(dimensionId);
                    return ((Long) world.getClass().getMethod("getRandSeed").invoke(world)).longValue();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public long getWorldSeedOverride() {
                try { return carpetSettingsClass.getField("setSeed").getLong(null); } catch (Exception e) { return 0L; }
            }

            @Override
            public void setWorldSeedOverride(long seed) {
                assertMainThread("setWorldSeedOverride requires server thread");
                try { carpetSettingsClass.getField("setSeed").setLong(null, seed); } catch (Exception e) { throw new RuntimeException(e); }
            }

            @Override
            public int getWorldLcg(int dimensionId) {
                assertMainThread("getWorldLcg requires server thread");
                try {
                    Object world = getWorldByDim(dimensionId);
                    Field f = Class.forName(NotchMappings1122.WORLD, false, serverCl).getDeclaredField("l");
                    f.setAccessible(true);
                    return f.getInt(world);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public void setWorldLcg(int dimensionId, int lcg) {
                assertMainThread("setWorldLcg requires server thread");
                try {
                    Object world = getWorldByDim(dimensionId);
                    Field f = Class.forName(NotchMappings1122.WORLD, false, serverCl).getDeclaredField("l");
                    f.setAccessible(true);
                    f.setInt(world, lcg);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public long getEndChunkSeedOverride() {
                try { return carpetSettingsClass.getField("endChunkSeed").getLong(null); } catch (Exception e) { return 0L; }
            }

            @Override
            public void setEndChunkSeedOverride(long seed) {
                assertMainThread("setEndChunkSeedOverride requires server thread");
                try { carpetSettingsClass.getField("endChunkSeed").setLong(null, seed); } catch (Exception e) { throw new RuntimeException(e); }
            }

            @Override
            public void setEndChunkSeedOnce(long seed) {
                assertMainThread("setEndChunkSeedOnce requires server thread");
                try {
                    Object endWorld = getWorldByDim(1);
                    Object cps = worldServerClass.getMethod("r").invoke(endWorld);
                    Object gen = chunkProviderServerClass.getField("c").get(cps);
                    gen.getClass().getMethod("setEndChunkSeed", long.class).invoke(gen, seed);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public boolean isNetherStructureRngEnabled() {
                try { return carpetSettingsClass.getField("netherRNG").getBoolean(null); } catch (Exception e) { return false; }
            }

            @Override
            public void setNetherStructureRngEnabled(boolean enabled) {
                assertMainThread("setNetherStructureRngEnabled requires server thread");
                try { carpetSettingsClass.getField("netherRNG").setBoolean(null, enabled); } catch (Exception e) { throw new RuntimeException(e); }
            }

            @Override
            public boolean isEndStructureRngEnabled() {
                try { return carpetSettingsClass.getField("endRNG").getBoolean(null); } catch (Exception e) { return false; }
            }

            @Override
            public void setEndStructureRngEnabled(boolean enabled) {
                assertMainThread("setEndStructureRngEnabled requires server thread");
                try { carpetSettingsClass.getField("endRNG").setBoolean(null, enabled); } catch (Exception e) { throw new RuntimeException(e); }
            }
        };
    }
}
