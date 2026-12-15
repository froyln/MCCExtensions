# BetterPerformance

BetterPerformance reduces temporary allocations on Carpet 1.12.2 builds whose adapter exposes `server.optimizationControls` while retaining the server's existing gameplay rules. It requires Java 8 and the matching MCCExtensions launcher. The gnembon adapter does not expose this capability.

## Install or upgrade

1. Build both JARs from the repository root with `./gradlew :mccextensions-launcher:shadowJar :BetterPerformance:jar`.
2. Stop the server. Remove the previous `performance-1.0.0.jar` from `mccextensions/extensions/` if installed.
3. Use `mccextensions-launcher/build/libs/mccextensions.jar` as the [launcher](../docs/operator/getting-started.md). Install the matching Kisde adapter in `mccextensions/adapters/` to provide `server.optimizationControls`.
4. Copy `BetterPerformance/build/libs/BetterPerformance-1.0.0.jar` into `mccextensions/extensions/`. Start the server and look for `BetterPerformance enabled allocation optimizations`.

Remove BetterPerformance and restart to disable it. No server JAR or world configuration edits are required.

When upgrading from BetterPerformance 1.0.0, replace the launcher even if the extension JAR has the same name. Update the adapter as well.

## Commands

Use the server console or an account with operator level 2 or higher. Run `/BetterPerformance` to see the master switch and configured groups. Tab completion lists the options. The lowercase command also works.

```text
/BetterPerformance enable false
/BetterPerformance LightOptimization false
/BetterPerformance enable true
```

This pauses every optimization, deselects lighting, then resumes with lighting off. The command stays available while paused. Use `/BetterPerformance all false` to clear every selection or `/BetterPerformance all true` to select every group. Neither changes the master switch. All settings reset to enabled on restart.

Use `/BetterPerformance <option> true` or `/BetterPerformance <option> false` for each group.

| Option | Affected code |
| --- | --- |
| `LightOptimization` | World and chunk lighting loops |
| `HopperOptimization` | Empty and full inventory checks |
| `RedstoneOptimization` | Neighbor power checks, dust, torches, diodes, buttons and levers |
| `PistonOptimization` | Piston base direction loops |
| `MobSpawningOptimization` | Creature type iteration |
| `EquipmentOptimization` | Entity equipment and tracking loops |
| `CollisionOptimization` | Full block collision checks |
| `PaletteOptimization` | Initial capacity of newly created chunk palettes |
| `FluidOptimization` | Flowing and stationary liquid loops |
| `BlockOptimization` | Fire, sponge, frosted ice and concrete powder loops |
| `PathfindingOptimization` | Swimming pathfinding |
| `WorldGenerationOptimization` | Glowstone generation |

Disabling a group bypasses its optimized paths on subsequent calls. Existing palettes retain their capacity. These controls leave the underlying game mechanics enabled.

## What changes

| Workload | Allocation reduction |
| --- | --- |
| Lighting, chunk checks, redstone dust, torches, pistons and fire | Reuse private direction arrays in read-only loops. |
| Repeaters, comparators, buttons and levers | Reuse direction arrays for support checks and neighbor updates. |
| Water, lava, sponges, frosted ice and concrete powder | Reuse direction arrays during neighboring block checks. |
| Swimming pathfinding, shulkers and Nether glowstone generation | Reuse direction arrays without changing traversal order or random calls. |
| Entity movement | Test full cubes against the query bounds before constructing a translated collision box. Partial blocks and custom query box types keep their original checks. |
| Chunk section palettes | Reserve two extra entries in the initial hash map capacity to avoid rebuilding the table just before the palette grows. This uses slightly more memory for sparsely filled hash palettes. |
| Mob spawning | Reuse the list of creature types in its original order. |
| Living entities | Reuse equipment slot arrays for ticking, saving, equipment checks and initial equipment updates to tracking players. |
| Hoppers | Scan fixed inventory slots by index for empty and full checks, keeping the original item tests and early returns. |

The adapter patches classes in memory. Each enum cache fills on first use after activation. If an expected patch count differs on another build, the adapter skips that class and logs a warning.

## Vanilla behavior

BetterPerformance leaves chunk loads, neighbor updates, lighting propagation, piston movement, transfer cooldowns, spawn attempts and random calls in place. It never writes Carpet rules. Existing non-vanilla settings remain active. For vanilla behavior, check that `redstoneDustAlgorithm` is `vanilla` and that `newLight`, `optimizedTileEntities`, `optimizedTileEntityRemoval` and `optimizedDespawnRange` are all `false`.

Run `./gradlew :integration-tests:test --tests '*betterPerformance*'` to check those defaults on a fresh test world, transfer an item from the last hopper slot, and power dust beside an unloaded chunk. The test requires the neighboring chunk to load and its piston to extend.

Allocation savings depend on workload and JVM optimizations. Compare tick times and garbage collection under the same load before and after installation.

## Verification

Run `./gradlew test` with the reference server JAR available. The adapter tests compare collision results at exact and near-touching boundaries and check identity lookups through promotion for every 5–8-bit hash palette. They also verify all transformed classes with ASM.

The collision and palette work draws on [Lithium’s optimization categories](https://github.com/CaffeineMC/lithium/wiki/Configuration-File/8aa578362757acb68e3ad8662889b8bab47a5b28). BetterPerformance uses Minecraft 1.12.2’s own intersection and palette methods and requires no additional mod.
