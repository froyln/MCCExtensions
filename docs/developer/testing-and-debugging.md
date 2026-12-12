# Testing & Debugging Extensions

## 1. Fast Offline Unit Tests (`mccextensions-testkit`)

`MockServerHarness` simulates Carpet rule registration, `carpet.conf` persistence/removal/reinstall, commands, permissions, tab completion, events, and `RegistrationTransaction` rollback with zero Minecraft JAR dependency:

```java
MockServerHarness harness = new MockServerHarness(tmp.newFolder().toPath());
harness.putSavedCarpetConf("myRule", "true");
harness.loadExtension(new MyExtension(), meta);
assertEquals("true", harness.getRule("myRule"));
```

## 2. Static JAR Verification (`verifyExtensionJar`)

```bash
./gradlew verifyExtensionJar
```

Verifies:
- `mccextension.json` exists and passes schema + SemVer validation
- Declared `entrypoint` class exists in the JAR
- Every `.class` file targets Java 8 bytecode (major version `<= 52`)
- Zero forbidden packages (`net.minecraft.*`, `carpet.*`, `dev.mccextensions.*`) are bundled
- Emits `<artifact>.jar.sha256`

## 3. Live Dev Server & Remote JDWP Debugging

Set the server path in `build.gradle`:

```groovy
mccextensions {
    serverJar.set(file('/path/to/server.jar'))
}
```

```bash
./gradlew runDevServer -PmccextensionsLauncherJar=/path/to/mccextensions.jar -Pdebug=true
```

Runs a disposable `.dev-server/` with `verifyBytecode: true`, `failurePolicy: fail-fast`, and JDWP listening on port `5005`.
