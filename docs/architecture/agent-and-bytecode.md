# Java Agent & Bytecode Pipeline

## Bootstrap Order (`Premain`)

1. Launcher writes a temporary bootstrap `.properties` file in `mccextensions/cache/` and passes its canonical path via `-javaagent:<agent>=<bootstrap>` (avoiding commas/spaces/escaping bugs in JVM option strings).
2. `Premain.premain` parses `BootstrapConfig` using only JDK classes, then appends `mccextensions-api.jar`, `mccextensions-runtime.jar`, and the selected adapter JAR to the Application ClassLoader via `Instrumentation.appendToSystemClassLoaderSearch`.
3. `Premain` loads the selected `ServerAdapter`, installs `MCCExtensionsRuntime`, registers `AdapterClassFileTransformer`, and starts `ParentLivenessWatchdog` before the server JAR main class loads.

## Frame-Safe Transformation & Auditing

- ASM is shaded and relocated under `mccextensions.shaded.org.objectweb.asm`.
- The external Carpet adapters’ `JarInspectingClassWriter` computes stack frames by reading class headers directly from the server JAR and resource streams instead of `Class.forName`.
- When `adapter.verifyBytecode: true`, transformed bytes pass ASM's `CheckClassAdapter` structural visitor and `BasicVerifier` dataflow pass without loading sibling server classes.
- `TransformAudit` checks expected hook IDs as patches run. At extension initialization it verifies that required patches marked `requiredAtStartup()` have already run. Strict verification exits with code `3` on a required transform or startup audit failure.
