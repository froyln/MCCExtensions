# Threading, Capabilities, and Engine Hooks

## Thread-Safety Contract

All Minecraft 1.12.2 world, chunk, entity, player, command, and rule mutations **must execute on `"Server thread"`**. Adapter capability wrappers enforce main-thread assertions (`assertMainThread`).

- Run network I/O, HTTP webhooks, ZIP compression, and heavy search math on `ctx.scheduler().runAsync(...)`.
- Marshal results back to Minecraft via `ctx.server().runOnMainThread(...)` or `ctx.server().callOnMainThread(...)`.

## Capabilities

Declare required or optional capabilities in `mccextension.json` and access them via `ctx.capabilities().get(...)`:

- **`world.save` (`WorldSaveService`)**: flushes player data, chunks, and region I/O (`ThreadedFileIOBase`) on `"Server thread"` with `disableLevelSaving = true`, executes your off-thread snapshot callback, and restores prior saving flags back on `"Server thread"`.
- **`chunks.pregen` (`ChunkPregenCapability`)**: tick-budgeted high-level chunk pregeneration (`isChunkGenerated`, `generateAndPopulateChunk`, `queueUnload`, `getLoadedChunkCount`, `getRecentMspt`). Always budget work per tick (e.g. pause when MSPT exceeds threshold or players join).
- **`chunks.telemetry` (`ChunkMapTelemetryCapability`)**: read-only inspection of `ChunkProviderServer.loadedChunks` size, `droppedChunks` queue size, and hash table capacity without altering `Long2ObjectOpenHashMap` bucket ordering or load factor (preserving 1.12.2 Threadstone mechanics).
- **`rng.manipulation` (`RngManipulationCapability`)**: available when `features.builtIn.rng: "delegated"`; exposes world RNG seed override, dimension LCG, End chunk generator seed, and Nether/End structure RNG toggles.

## Backup processing

Call `ctx.worldSave().withConsistentSnapshotAsync(action)` from the server thread for compression or uploads. Saving pauses for the flush and file copy. The callback runs on a worker after saving resumes. The temporary directory needs space for one uncompressed world and excludes `session.lock`. Symbolic links cause capture to fail. Write archives outside the copy.

Use the returned future to report completion or failure. Never wait for it on the server thread. The original `withConsistentSnapshot` waits for its callback so existing callers can rely on the copy being complete. Keep that callback limited to capture.

## Chunk Pregeneration vs. Engine Algorithm Replacement

- **Chunk pregeneration** orchestrates vanilla `ChunkProviderServer` APIs from `TickEvent` with a per-tick time budget. It does not change vanilla mechanics.
- **Engine algorithm replacement** (lighting, chunk I/O serialization, redstone dust) touches hot-path vanilla internals. Extensions **must not** inject raw ASM; instead, algorithm replacements must implement an adapter-owned `AlgorithmProvider` SPI, declare an exclusive slot in `exclusiveSlots`, document any vanilla/Threadstone parity deviations, and pass headless `/tick warp` MSPT/GC/parity benchmarks against baseline Kisde-Carpet.
