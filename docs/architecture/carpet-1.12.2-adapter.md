# Carpet 1.12.2 adapters

## Install a provider

The launcher contains no server adapters. Choose the [adapter repository](https://github.com/froyln?tab=repositories&q=MCCExtensions-Adapter-) for your build. Follow its build instructions and copy its `-all.jar` to `mccextensions/adapters/`. Keep only one version of each provider. If you upgraded from a bundled release, move the old extracted adapter outside this folder first.

## Run gnembon’s carpetmod112

1. Install the [gnembon adapter](https://github.com/froyln/MCCExtensions-Adapter-Gnembon-Carpet). Use [Carpet v22_03_22](https://github.com/gnembon/carpetmod112/releases/tag/v22_03_22). Install its ZIP contents over a copy of the vanilla Minecraft 1.12.2 server JAR following the upstream instructions. Keep the original server intact. The ZIP alone cannot launch a server.
2. Place the resulting executable JAR at `server/server.jar` in the [default layout](../operator/getting-started.md). Leave `adapter.id` set to `auto` or select `gnembon-carpet-1.12.2` explicitly.
3. Run `java -jar mccextensions/mccextensions.jar doctor --home mccextensions`. Confirm the adapter ID and release before starting the server.

The gnembon adapter checks a SHA-256 digest of the uncompressed target classes in a fixed order. Compression and ZIP timestamps can differ between installations. The separate fork provider recognizes compatible fork builds through its known JAR hashes and structural bytecode checks. Each provider ships in its own JAR.

For a different build, install a [compatible provider](writing-a-new-adapter.md) under `mccextensions/adapters/`. A matching Minecraft version alone does not guarantee compatibility.

## Features

Both providers support extension rules, commands, player, chat, broadcast and tick events, scheduling, world saves, chunk pregeneration and telemetry. On gnembon’s build, fork-only rule categories appear under `FEATURE`. RNG delegation and allocation optimizations require a provider that implements them.

To test automatic and explicit selection, commands, rule persistence across restarts and server JAR integrity, run:

```sh
./gradlew :integration-tests:test --tests '*EndToEndAcceptanceIT.gnembon*' -PgnembonJar=/path/to/server.jar -PgnembonAdapterJar=/path/to/adapter-all.jar
```

## Transformed classes

The two RNG suppression patches apply only to builds with that built-in feature.


| Target Class | Hooks Applied |
|---|---|
| `carpet/CarpetServer` | `init`, pre-/post-`applySettingsFromConf`, `onServerLoaded`, `onLoadAllWorlds`, `onWorldsSaved`, `tick` start/end, `playerConnected`, `playerDisconnected` |
| `carpet/CarpetSettings` | Extension rule lookup/get/set/options/categories/presets, built-in rule suppression, and `LosslessCarpetConfStore` (`readConf`, `addOrSetPermarule`, `removePermarule`, `findStartupOverrides`) |
| `carpet/commands/CarpetCommands` | Conditional suppression of `CommandRNG` when `features.builtIn.rng != enabled` |
| `carpet/logging/LoggerRegistry` | Conditional suppression of `"rng"` logger when `features.builtIn.rng != enabled` |
| `carpet/commands/CommandCarpet` | Appends extension custom tags to `/carpet list <tag>` tab completion |
| `carpet/carpetclient/CarpetClientMessageHandler` | Filters `GUI_ALL_DATA` rule sync via `syncExtensionRulesToClient` / per-rule `syncToCarpetClient` |
| `net/minecraft/server/MinecraftServer` | Idempotent `stopServer()` (`u()V`) + `onServerStopping()`, crash exit code capture |
| `nz` (`DedicatedServer`) | `systemExitNow()` (`B()V`) returns resolved exit code; failed `init()` (`j()Z`) records exit code `1` |
| `pa` (`NetHandlerPlayServer`) | `processChatMessage` (`a(Lla;)V`) fires `PlayerChatEvent` |
| `pl` (`PlayerList`) | `sendMessage` (`a(Lhh;Z)V`) fires `ServerBroadcastEvent` with echo-loop origin tag |
