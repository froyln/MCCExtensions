# Architecture Overview

## Process Topology

```text
Operator / systemd / MCDReforged
        |  stdin / SIGINT / SIGTERM         ^ raw stdout/stderr + exit code
        v                                   |
MCCExtensions Launcher JVM (mccextensions.jar, Java 8)
  - config.yml, Java runtime check, read-only server JAR preflight and adapter selection
  - ControlSocketServer (127.0.0.1 ephemeral port + random auth token)
  - Spawns child JVM with CWD = serverDir and -javaagent:mccextensions-agent.jar=<bootstrap>
        |  spawn + stdin + control          ^ stdout/stderr + exit code
        v                                   |
Child Server JVM (Java 8 by default, -jar <server.jar>)
  [1] mccextensions-agent  (Premain, relocated ASM, TransformAudit, ParentLivenessWatchdog)
  [2] Selected server adapter (build-specific patches and ServerBridge)
  [3] mccextensions-runtime (DAG resolver, ExtensionClassLoader, RegistrationTransaction,
                             ExtensionRuleRegistry, LosslessCarpetConfStore)
  [4] Unmodified server JAR (transformed in memory only)
```

## Classloader Boundaries

- **AppClassLoader**: Server classes, `mccextensions-agent`, `mccextensions-api`, `mccextensions-runtime`, and the selected adapter.
- **Per-Extension `ExtensionClassLoader`**:
  - Parent-first: JDK, SLF4J/Log4j, Gson, `dev.mccextensions.api.*`.
  - Blocked: `dev.mccextensions.{runtime,agent,adapter}.*`, `mccextensions.shaded.*`, `carpet.*`, `net.minecraft.*`, Notch root classes.
  - Child-first: extension's own classes and shaded private dependencies.
