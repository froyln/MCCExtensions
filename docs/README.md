# MCCExtensions Documentation

**MCCExtensions** is a standalone launcher and in-memory Java agent for extending Minecraft servers through compatible adapters. Install a [Carpet adapter](architecture/carpet-1.12.2-adapter.md) separately.

## Reading Routes

### Server Operators
1. [Getting Started](operator/getting-started.md) — requirements, default install layout, first managed run, and direct-launch comparison
2. [Configuration Reference](operator/configuration.md) — every `config.yml` option, external server paths, JVM flags, and lifecycle settings
3. [CLI Reference](operator/cli-reference.md) — all `mccextensions.jar` commands, flags, and exit codes (`0`, `1`, `2`, `3`, `4`, `75`)
4. [Managing Extensions](operator/managing-extensions.md) — installing, verifying, listing, removing, and lossless `carpet.conf` preservation
5. [Optional Built-In Features (`/rng`)](operator/built-in-features.md) — disabling or delegating built-in Carpet features during managed launches
6. [MCDReforged Integration](operator/mcdreforged-integration.md) — running MCCExtensions under MCDR (`vanilla_handler`, console passthrough, orphan-free shutdown)
7. [Troubleshooting](operator/troubleshooting.md) — diagnosing exit codes, incompatible server JARs, Java versions, and bytecode verification

### Extension Developers
1. [Developer Quickstart](developer/quickstart.md) — build, unit-test, and run your first Carpet extension from `MCCExtensions-Template`
2. [Metadata & Java 8 Packaging](developer/metadata-and-packaging.md) — `mccextension.json` schema, shading private libraries, and classloader isolation
3. [Real `/carpet` Rules Guide](developer/carpet-rules-guide.md) — types, defaults, options, categories/tags, presets, validators, `carpet.conf`, and client sync
4. [Commands & Permissions](developer/commands-and-permissions.md) — `CommandSpec`, rule-gated permissions (`true|false|ops|0..4`), tab completion, and `TextBuilder`
5. [Lifecycle & Events](developer/lifecycle-and-events.md) — exact startup/shutdown order, transactional rollback, and event reference
6. [Threading & Technical Parity](developer/threading-and-parity.md) — main-thread guarantees, async workers, and 1.12.2 Threadstone parity rules
7. [Capabilities & Engine Hooks](developer/capabilities-and-engine-hooks.md) — `WorldSaveService`, `ChunkPregenCapability`, `ChunkMapTelemetryCapability`, `RngManipulationCapability`, and `AlgorithmProvider` SPI
8. [Testing & Debugging](developer/testing-and-debugging.md) — offline unit tests with `mccextensions-testkit`, `./gradlew runDevServer`, and JDWP debugging

### Core Contributors & Adapter Authors
1. [Architecture Overview](architecture/overview.md) — process diagram, directory layout, responsibility map, and classloader boundaries
2. [Java Agent & Bytecode Pipeline](architecture/agent-and-bytecode.md) — `Premain`, relocated ASM, `JarInspectingClassWriter`, `TransformAudit`, and `ParentLivenessWatchdog`
3. [Carpet 1.12.2 Adapters](architecture/carpet-1.12.2-adapter.md) — supported builds, fingerprinting, Notch mappings, patches, and lossless `carpet.conf`
4. [Writing a New Server Adapter](architecture/writing-a-new-adapter.md) — implementing `ServerAdapter` SPI for future Carpet revisions or other servers
5. [Architecture Decisions (ADRs)](architecture/architecture-decisions.md) — verified repository evidence, blockers, and resolved tradeoffs

## Ecosystem Repositories

- Core launcher, agent, API, testkit, and Gradle plugin: `https://github.com/froyln/MCCExtensions`
- Extension developer starter template: `https://github.com/froyln/MCCExtensions-Template`
- First-party extensions: `MCCExtensions-ChatBridge`, `MCCExtensions-Backups`, `MCCExtensions-RNG`
