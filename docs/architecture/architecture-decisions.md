# Architecture & Decisions

## Component Responsibility Map

| Component | Responsibility |
|---|---|
| **Launcher** (`mccextensions-launcher`) | CLI, `config.yml`, Java 8 check, RO server JAR pre-flight, child JVM spawn, transparent I/O passthrough, signal/EOF shutdown, staged backup restores, catalogue package manager. |
| **Agent** (`mccextensions-agent`) | `-javaagent` `Premain`, relocated ASM (`mccextensions.shaded.org.objectweb.asm`), `TransformAudit`, `BasicVerifier` bytecode checks, `ParentLivenessWatchdog`. |
| **Runtime** (`mccextensions-runtime`) | Extension discovery, SemVer & capability checks, DAG dependency sort, isolated `ExtensionClassLoader`, `RegistrationTransaction` rollback, `ExtensionRuleRegistry`, `LosslessCarpetConfStore`, `RuntimeBridge`. |
| **Adapter** (`mccextensions-adapter-kisde-1.12.2`) | 2-tier SHA-256 + structural bytecode fingerprinting, 1.12.2 Notch mappings, `JarInspectingClassWriter`, 10 ASM patches, generated `CommandBase` proxy, `KisdeServerBridge`. |
| **Server** (Kisde-Carpet 1.12.2 JAR) | Unmodified on disk; directly runnable without MCCExtensions. |

## Key Architecture Decisions (ADRs)

1. **ADR-001 — 2-Tier Build Fingerprinting**: Kisde-Carpet's `MANIFEST.MF` has no version metadata and `CarpetSettings.carpetVersion` is hardcoded `"v22_03_22"` across builds. The adapter therefore verifies both a known SHA-256 registry (`known-builds.json`) and structural bytecode contracts across `MinecraftServer`, `CarpetServer`, `CarpetSettings`, `RuleCategory.KISDE`, and 1.12.2 Notch methods.
2. **ADR-002 — Parallel `ExtensionRuleRegistry` + `LosslessCarpetConfStore`**: `CarpetSettings.rules` is `Map<String, Field>` tied to `private @Rule`, and stock `readConf`/`writeConf` drops unknown keys on `/carpet setDefault`. Transforming `CarpetSettings` accessors and config I/O preserves removed extensions' settings losslessly across restarts.
3. **ADR-003 — `JarInspectingClassWriter` + `BasicVerifier`**: Inside `ClassFileTransformer`, ASM's default `ClassWriter.getCommonSuperClass` and `CheckClassAdapter.verify(cr, false, pw)` invoke `Class.forName` on sibling Minecraft classes, causing re-entrant classloading. MCCExtensions resolves superclasses directly from JAR resource streams and validates transformed bytecode with `CheckClassAdapter` visitor + `BasicVerifier`.
4. **ADR-004 — Loopback Control Socket `ParentLivenessWatchdog`**: Java 8 lacks `Process.pid()` and native `PR_SET_PDEATHSIG`. A dedicated authenticated `127.0.0.1` loopback socket + stdin EOF ensures that even `kill -9` on the launcher or MCDReforged causes the child server to shut down cleanly with zero orphan processes.
5. **ADR-005 — Launcher-Coordinated Staged Restore**: Live world restore cannot overwrite open `RegionFileCache` handles in a running 1.12.2 JVM. `/backup restore` writes a manifest and exits with code `75`; the launcher atomically swaps the world directory while stopped (standalone mode) or refuses live overwrite under MCDReforged (`backup-apply`).
6. **ADR-006 — Idempotent `stopServer()` & Exit Code Propagation**: Stock `DedicatedServer.systemExitNow()` exits `0` even on crashes or failed `init()`, and `"Server Shutdown Thread"` invokes `stopServer()` a second time. The adapter guards `stopServer()` idempotently and propagates non-zero exit codes on crash/init failure.
