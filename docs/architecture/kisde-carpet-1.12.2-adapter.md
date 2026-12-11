# Kisde-Carpet 1.12.2 Adapter (`kisde-carpet-1.12.2`)

## 2-Tier Build Fingerprinting (`Kisde1122Fingerprint`)

1. **Tier 1 (Known SHA-256 Registry)**: `known-builds.json` maps verified Kisde-Carpet 1.12.2 JAR SHA-256 hashes to exact build labels.
2. **Tier 2 (Structural Bytecode Contract)**: Inspects `net/minecraft/server/MinecraftServer` (`getServerModName() == "Kisde-Carpet"`, `u/x/C`), `carpet/CarpetServer`, `carpet/CarpetSettings`, `RuleCategory.KISDE`, `CarpetCommands`, `LoggerRegistry`, and 1.12.2 Notch targets (`nz`, `bj`, `pa`, `pl`).

## Transformed Classes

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
