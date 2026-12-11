# Writing a New Server Adapter

MCCExtensions isolates every server- and version-specific symbol behind the `ServerAdapter` SPI in `mccextensions-api`:

1. Create a Java 8 Gradle module depending on `mccextensions-api` (and `mccextensions-runtime` for `RuntimeBridge`), shading and relocating ASM under `mccextensions.shaded.org.objectweb.asm`.
2. Implement `dev.mccextensions.api.adapter.ServerAdapter`:
   - `id()`, `version()`, `supportedApiVersionRange()`
   - `inspectJar(Path serverJar)` returning `MatchResult` (hash + structural bytecode checks)
   - `createPatches(AdapterConfig)` returning `List<ClassPatch>`
   - `createRuntimeBridge(Object serverInstance, AdapterConfig)` returning `ServerBridge`
   - `supportedCapabilities(AdapterConfig)`
3. Register your implementation in `META-INF/services/dev.mccextensions.api.adapter.ServerAdapter`.
4. Place the shaded adapter JAR in `mccextensions/adapters/` and test with `java -jar mccextensions.jar doctor`.
