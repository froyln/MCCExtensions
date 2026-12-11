# Architecture Overview

## Process Topology

```text
Operator / systemd / MCDReforged
        |  stdin / SIGINT / SIGTERM         ^ raw stdout/stderr + exit code
        v                                   |
MCCExtensions Launcher JVM (mccextensions.jar, Java 8)
  - config.yml, Java 8 check, RO server JAR pre-flight
  - ControlSocketServer (127.0.0.1 ephemeral port + random auth token)
  - Spawns child JVM with CWD = serverDir and -javaagent:mccextensions-agent.jar=<bootstrap>
        |  spawn + stdin + control          ^ stdout/stderr + exit code
        v                                   |
Child Server JVM (Java 8, -jar Kisde-Carpet-1.12.2.jar)
  [1] mccextensions-agent  (Premain, relocated ASM, TransformAudit, ParentLivenessWatchdog)
  [2] adapter-kisde-1.12.2 (Notch mappings, 10 ASM patches, KisdeServerBridge)
  [3] mccextensions-runtime (DAG resolver, ExtensionClassLoader, RegistrationTransaction,
                             ExtensionRuleRegistry, LosslessCarpetConfStore)
  [4] Unmodified Kisde-Carpet 1.12.2 server JAR (transformed in memory only)
```

## Classloader Boundaries

- **AppClassLoader**: `MinecraftServer`, `carpet.*`, `mccextensions-agent`, `mccextensions-api`, `mccextensions-runtime`, `adapter-kisde-carpet-1.12.2`.
- **Per-Extension `ExtensionClassLoader`**:
  - Parent-first: JDK, SLF4J/Log4j, Gson, `dev.mccextensions.api.*`.
  - Blocked: `dev.mccextensions.{runtime,agent,adapter}.*`, `mccextensions.shaded.*`, `carpet.*`, `net.minecraft.*`, Notch root classes.
  - Child-first: extension's own classes and shaded private dependencies.
