# Lifecycle, Rollback, and Events

## Exact Server Lifecycle Order

1. **Agent `premain`**: registers `ClassFileTransformer` before `MinecraftServer` loads.
2. **`CarpetServer.init`**: adapter creates `ServerBridge`.
3. **`CarpetServer.onServerLoaded` (pre-config)**:
   - `TransformAudit` verifies mandatory bytecode hooks.
   - Extensions are discovered, validated, dependency-sorted (DAG), and `onInitialize(ExtensionContext)` runs transactionally.
4. **`CarpetSettings.applySettingsFromConf`**: persisted `world/carpet.conf` values apply to both built-in and extension rules.
5. **`onRulesApplied(RuleSnapshot)`**: extensions inspect final startup rule values.
6. **`onServerLoaded(ServerContext)`**: server config/loggers ready.
7. **`onWorldsLoaded(WorldContext)`**: dimensions loaded (`CarpetServer.onLoadAllWorlds`).
8. **Runtime tick loop**: `TickEvent`, `PlayerChatEvent`, `PlayerJoinEvent`, `PlayerLeaveEvent`, `ServerBroadcastEvent`, `WorldSaveEvent`.
9. **`onShutdown(ShutdownContext)`**: invoked **once** in reverse dependency order before worlds flush and close.

## Transactional Rollback on Init Failure

Every registration made through `ExtensionContext` during `onInitialize` (rules, commands, event subscriptions, scheduled tasks) is recorded in a `RegistrationTransaction`. If `onInitialize` throws, all registrations from that extension are rolled back in LIFO order and its `ExtensionClassLoader` is closed.

## Events

| Event | Trigger | Thread |
|---|---|---|
| `PlayerChatEvent` | Non-command player chat message | Server thread |
| `PlayerJoinEvent` | Player finishes login (`CarpetServer.playerConnected`) | Server thread |
| `PlayerLeaveEvent` | Player disconnects (`CarpetServer.playerDisconnected`) | Server thread |
| `ServerBroadcastEvent` | Server chat/system broadcast (`PlayerList.sendMessage`) with `originTag` loop guard | Server thread |
| `TickEvent` | `Phase.START` and `Phase.END` of `CarpetServer.tick` | Server thread |
| `WorldSaveEvent` | `CarpetServer.onWorldsSaved` | Server thread |
| `ServerLifecycleEvent` | `SERVER_LOADED`, `WORLDS_LOADED`, `SHUTTING_DOWN` | Server thread |
