# Threading & Technical Parity (1.12.2 / Threadstone)

## Server-Thread Invariant

Minecraft 1.12.2's world, chunk map, entity lists, tile ticks, block events, command handler, and Carpet rule fields are **single-threaded** on `"Server thread"`.

1. Never mutate world state, chunk providers, or command senders from `ctx.scheduler().runAsync(...)` or custom network threads.
2. Marshal inbound work (HTTP/Discord/WebSocket messages, backup completion callbacks, cluster math results) back via `ctx.server().runOnMainThread(...)`.
3. Adapter capability methods enforce `assertMainThread(...)` and fail fast with `IllegalStateException` if called off-thread.

## 1.12.2 Technical & Threadstone Parity Rules

Technical 1.12.2 servers rely on deterministic mechanics including:
- Exact tick-phase ordering (`PACKETS` -> `TILE_TICK` -> `RANDOM_TICK` -> `CHUNK_MAP` -> `VILLAGE` -> `PORTALS` -> `LIGHTING` -> `BLOCK_EVENT` -> `ENTITIES`).
- `ChunkProviderServer.loadedChunks` (`Long2ObjectOpenHashMap`) bucket layout and unload hash order.
- Global temporary flags (`BlockFalling.fallInstantly`, `World.scheduledUpdatesAreImmediate`) and packed `BlockStateContainer` palettes.

Therefore:
- Diagnostic extensions (e.g. using `ChunkMapTelemetryCapability`) **must** remain strictly read-only and never alter map load factors or iteration order.
- High-level chunk pregeneration (`ChunkPregenCapability`) must run within a bounded per-tick MSPT budget and never spawn unsynchronized background writes into `ChunkProviderServer`.
- Any engine algorithm replacement (`AlgorithmProvider`) must declare an exclusive slot in `mccextension.json` (`exclusiveSlots`), document every deviation from vanilla/Threadstone parity, and provide reproducible `/tick warp` MSPT/GC/parity benchmarks against baseline Kisde-Carpet.
