package dev.mccextensions.adapter.kisde1122;

import dev.mccextensions.adapter.kisde1122.bridge.KisdeServerBridge;
import dev.mccextensions.adapter.kisde1122.patches.CarpetClientMessageHandlerPatch;
import dev.mccextensions.adapter.kisde1122.patches.CarpetCommandsPatch;
import dev.mccextensions.adapter.kisde1122.patches.CarpetServerPatch;
import dev.mccextensions.adapter.kisde1122.patches.CarpetSettingsPatch;
import dev.mccextensions.adapter.kisde1122.patches.CommandCarpetPatch;
import dev.mccextensions.adapter.kisde1122.patches.DedicatedServerPatch;
import dev.mccextensions.adapter.kisde1122.patches.LoggerRegistryPatch;
import dev.mccextensions.adapter.kisde1122.patches.MinecraftServerPatch;
import dev.mccextensions.adapter.kisde1122.patches.NetHandlerPlayServerPatch;
import dev.mccextensions.adapter.kisde1122.patches.PlayerListPatch;
import dev.mccextensions.api.adapter.AdapterConfig;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.MatchResult;
import dev.mccextensions.api.adapter.ServerAdapter;
import dev.mccextensions.api.adapter.ServerBridge;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class Kisde1122Adapter implements ServerAdapter {
    public static final String ADAPTER_ID = "kisde-carpet-1.12.2";
    public static final String ADAPTER_VERSION = "1.0.0";

    private final Kisde1122Fingerprint fingerprint = new Kisde1122Fingerprint();

    @Override public String id() { return ADAPTER_ID; }
    @Override public String version() { return ADAPTER_VERSION; }
    @Override public String supportedApiVersionRange() { return "^1.0.0"; }

    @Override
    public Set<String> supportedCapabilities(AdapterConfig config) {
        Set<String> caps = new LinkedHashSet<>();
        caps.add("carpet.rules");
        caps.add("commands");
        caps.add("events.chat");
        caps.add("events.player");
        caps.add("events.broadcast");
        caps.add("events.tick");
        caps.add("scheduler");
        caps.add("world.save");
        caps.add("chunks.pregen");
        caps.add("chunks.telemetry");
        if (config != null && "delegated".equalsIgnoreCase(config.featureFlag("builtIn.rng", "enabled"))) {
            caps.add("rng.manipulation");
        }
        return Collections.unmodifiableSet(caps);
    }

    @Override
    public MatchResult inspectJar(Path serverJar) {
        return fingerprint.inspect(serverJar, ADAPTER_ID, ADAPTER_VERSION);
    }

    @Override
    public List<ClassPatch> createPatches(AdapterConfig config) {
        Path jar = config.serverJar();
        return Arrays.<ClassPatch>asList(
                new CarpetServerPatch(jar),
                new CarpetSettingsPatch(jar),
                new CarpetCommandsPatch(jar),
                new LoggerRegistryPatch(jar),
                new CommandCarpetPatch(jar),
                new CarpetClientMessageHandlerPatch(jar),
                new MinecraftServerPatch(jar),
                new DedicatedServerPatch(jar),
                new NetHandlerPlayServerPatch(jar),
                new PlayerListPatch(jar)
        );
    }

    @Override
    public ServerBridge createRuntimeBridge(Object serverInstance, AdapterConfig config) {
        return new KisdeServerBridge(serverInstance, config, supportedCapabilities(config));
    }
}
