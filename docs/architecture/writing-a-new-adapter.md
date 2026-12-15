# Writing a New Server Adapter

MCCExtensions launches a server through the adapter selected for its executable JAR. The [external providers](carpet-1.12.2-adapter.md) cover selected Carpet 1.12.2 builds. Other forks can ship their own adapter without changing the launcher.

## Package the provider

- Compile to Java 8 bytecode. Use `mccextensions-api` as a compile-only dependency and also use `mccextensions-runtime` as compile-only if you call its hooks. Build against the MCCExtensions version you intend to support because those runtime hooks sit outside the public extension API.
- Bundle dependencies needed by the provider as a single adapter JAR. Relocate private libraries such as ASM to avoid clashes with the server and agent. The launcher loads the provider to inspect the JAR before the child JVM exists, so provider construction and inspection must work with only the launcher API and the adapter's packaged dependencies. Defer runtime and server class access to child-side code.
- Register the public, no-argument provider class in `META-INF/services/dev.mccextensions.api.adapter.ServerAdapter`.

## Implement the adapter

1. Implement `ServerAdapter` with a unique `id()`, a version, and the API range you support. The launcher selects by ID and build inspection. The agent instantiates the selected provider class by name and checks its ID before creating patches. Verify the advertised API range against the runtime versions you support. Return only capability IDs that the adapter actually implements for the given configuration. Extension discovery uses the adapter ID, version, and capabilities to check extension metadata.
2. Implement `inspectJar(Path)` using build fingerprints or structural checks against the server JAR on disk. Return `INCOMPATIBLE` with diagnostics for unsupported builds. Inspect bytes without loading or modifying server classes.
3. Supply in-memory `ClassPatch` implementations through `createPatches(AdapterConfig)` when the server needs injected hooks. For each patch, specify the JVM internal class name, whether the patch is required, and the expected hook IDs. Call `PatchContext.recordHookHit` when each injection matches. Set `requiredAtStartup()` for required patches that must have run by extension initialization. Leave later-loading patches at the default. Avoid loading server classes from a transformer, including while resolving stack frames.
4. Implement `createRuntimeBridge` for the live server instance. Wire `ServerBridge` to the server's executor, messaging, world saves, lifecycle and shutdown, contexts, command registration and rollback, online player lookup, and supported capabilities. For Carpet rule support, also connect native rule lookup, configuration persistence, and optional client sync. The stock lossless persistence helpers expect the Carpet configuration format and a path supplied by the bridge.

## Wire lifecycle callbacks

The agent installs the runtime and transformer before the child JAR's main class loads. The adapter is responsible for calling `dev.mccextensions.runtime.RuntimeBridge` at the appropriate points in its server's startup and lifecycle. The current initialization methods have Carpet-oriented names and can be called by any adapter:

- `onCarpetInit(server)` optionally creates the runtime bridge early. `onBeforeApplyCarpetConf(server)` creates it if needed, runs the startup audit, and initializes extensions once. Call the latter after required startup patches have run, before loading persisted extension rules.
- `onAfterApplyCarpetConf()` delivers the applied rule snapshot to extensions. For servers without a Carpet rules file, use these callbacks around the equivalent startup phase.
- Call `onServerLoaded()` when the server is ready for extension callbacks. Forward world, tick, player, chat, broadcast, and shutdown hooks as applicable to the supported services and capabilities.

## Install and verify

Place the adapter JAR in `mccextensions/adapters/` with a distinct filename. Set `server.jar` and `server.args` in `config.yml`. Set `adapter.id` to your provider's ID for explicit selection, or leave it at `auto` to select the first compatible provider in filename order. Run `doctor` to verify inspection, then `run` to exercise the child JVM, hooks, capabilities, and clean shutdown. The launcher starts an executable JAR with `java -javaagent:… -jar …`. Adapters must support that launch shape. For servers requiring another Java version, configure `jvm.javaExecutable` and pass `--allow-unsupported-java` to `doctor` and `run`. Verify the combination against the actual server build.

## Runtime optimization controls

Adapters advertising `server.optimizationControls` must register `OptimizationControls` in the capability registry. Start with all groups off. Snapshot the supplied groups on each call and bypass disabled optimizations even when their caches are warm. Existing allocations can retain their capacity. Keep the older `server.allocationOptimizations` service available for extensions that only enable all groups.
