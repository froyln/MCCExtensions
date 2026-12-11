# Testing, Debugging, and Publishing to the Catalogue

## Offline Unit Testing (`mccextensions-testkit`)

Add `testImplementation 'com.github.froyln.MCCExtensions:mccextensions-testkit:1.0.0'` (via JitPack or `mavenLocal()`):

```java
MockServerHarness harness = new MockServerHarness(tmp.newFolder().toPath());
harness.putSavedCarpetConf("myFeatureEnabled", "true");
harness.loadExtension(new MyExtension(), meta);

assertEquals("true", harness.getRule("myFeatureEnabled"));
TestCommandSender op = TestCommandSender.player("Steve", 2);
harness.executeCommand(op, "/mycmd status");
```

## Live Dev Server & JDWP Debugging

```bash
./gradlew runDevServer \
  -PmccextensionsLauncherJar=/path/to/mccextensions.jar \
  -PkisdeJar=/path/to/Kisde-Carpet-1.12.2.jar \
  -Pdebug=true
```

Attach your IDE debugger to `localhost:5005`.

## Publishing to `MCCExtensions-Catalogue`

1. Tag a SemVer release in your extension repository (`git tag v1.0.0 && git push --tags`).
2. Your repo's `release.yml` workflow builds on JDK 8, runs `verifyExtensionJar`, uploads `<id>-<version>.jar` + `.sha256`, and generates the `meta.json` release snippet.
3. Open a PR adding or updating `extensions/<id>/meta.json` in `froyln/MCCExtensions-Catalogue`.
4. Catalogue CI downloads the release JAR, verifies SHA-256, Java 8 bytecode (`<= 52`), `mccextension.json` consistency, forbidden packages, and rebuilds `catalogue.json`.
