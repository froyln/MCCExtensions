# Testing & Debugging Extensions

## 1. Fast Offline Unit Tests (`mccextensions-testkit`)

`MockServerHarness` simulates Carpet rule registration, `carpet.conf` persistence/removal/reinstall, commands, permissions, tab completion, events, and `RegistrationTransaction` rollback with zero Minecraft JAR dependency:

```java
MockServerHarness harness = new MockServerHarness(tmp.newFolder().toPath());
harness.putSavedCarpetConf("myRule", "true");
harness.loadExtension(new MyExtension(), meta);
assertEquals("true", harness.getRule("myRule"));
```

The harness checks the API range and adapter requirements. The default adapter is `mock` version 1.0.0. Use `harness.setServerIdentity("Carpet", "example", "2.0.0")` to test a specific adapter.

Fire a `TickEvent` with phase `START` for each simulated tick. Repeating tasks run before event listeners and stop on cancellation or extension unload.

Use `harness.advanceTimeMillis(5000)` to advance delayed tasks by five seconds without sleeping. The clock is independent of ticks. Immediate tasks run inline.

## 2. Static JAR Verification (`verifyExtensionJar`)

```bash
./gradlew verifyExtensionJar
```

Verifies:
- `mccextension.json` exists and passes schema + SemVer validation
- The entrypoint must load as a public concrete Extension with a public no-argument constructor. Verification fails if a superclass or interface is unavailable, even for declared dependencies.
- Every class except the root module-info.class descriptor targets Java 8 bytecode (major version `<= 52`)
- Zero forbidden packages (`net.minecraft.*`, `carpet.*`, `dev.mccextensions.*`) are bundled
- Emits `<artifact>.jar.sha256`

## 3. Live Dev Server & Remote JDWP Debugging

Copy your adapter JAR to `.dev-server/mccextensions/adapters/`. The first launch creates `.dev-server/server/eula.txt` with `eula=false` and stops. Review the [Minecraft EULA](https://aka.ms/MinecraftEULA). If you agree, set `eula=true` there and rerun the command.

```bash
./gradlew runDevServer \
  -PmccextensionsLauncherJar=/path/to/mccextensions.jar \
  -PmccextensionsServerJar=/path/to/server.jar \
  -Pdebug=true
```

Runs a disposable `.dev-server/` with `verifyBytecode: true`, `failurePolicy: fail-fast`, and JDWP listening on port `5005`.

Place the matching adapter’s `-all.jar` in `.dev-server/mccextensions/adapters/` before running the task. Generated configurations use automatic adapter selection. Edit the dev home’s config.yml to pin an adapter. The task preserves custom configurations, including ones from older plugin versions. While a custom file exists, it overrides generated server and debug settings. Move it aside to resume generation.

The plugin tracks installed extension JARs by filename and SHA-256. It preserves modified older versions. Move those out of the extensions directory before starting another version of the same extension.
