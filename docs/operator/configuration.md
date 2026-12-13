# Configuration Reference (`config.yml`)

Default path: `mccextensions/config.yml` (override with `--config <path>`).

The launcher rejects unknown configuration keys. Adapter-specific options belong under `features.builtIn`.

## Full Example

```yaml
schemaVersion: 1

server:
  directory: "../server"              # Relative to mccextensions/ or absolute path
  jar: "server.jar"                   # Relative to server.directory or absolute path
  args: ["nogui"]                     # Passed verbatim after -jar <jar>

jvm:
  javaExecutable: "auto"              # Auto-detects Java 8, or set e.g. /usr/lib/jvm/java-8-openjdk/bin/java
  minMemory: "2G"                     # -Xms value
  maxMemory: "4G"                     # -Xmx value
  extraArgs: []                       # Additional JVM options (GC flags, encoding, JDWP)

adapter:
  id: "auto"                          # "auto" or an installed adapter ID
  strictVerification: true            # Abort (exit 3) if any mandatory transform anchor fails
  verifyBytecode: false               # Run ASM structural + BasicVerifier check on transformed classes
  syncExtensionRulesToClient: true    # Sync extension rules when supported by the adapter

extensions:
  directory: "extensions"             # Relative to mccextensions/ or absolute
  configDirectory: "config"           # Per-extension config root
  failurePolicy: "fail-fast"          # "fail-fast" (exit 4) | "isolate-optional" (rollback & continue)
  allowUnsafeServerInternals: false   # Must stay false unless explicitly opting into unsafe extensions

features:
  builtIn: {}                       # Options depend on the active adapter

lifecycle:
  managedMode: "auto"                 # "auto" | "standalone" | "external-supervisor"
  gracefulShutdownTimeoutSeconds: 30  # Wait time after sending stop\n before SIGTERM
  forceKillGraceSeconds: 10           # Wait time after SIGTERM before SIGKILL
  stdinEofStopsServer: true           # Close of parent stdin triggers graceful server stop
  passthroughLogs: true               # Forward child stdout and stderr. Set false to discard both.
  stagedRestoreEnabled: true          # Apply pending backup restore on exit code 75 (standalone only)
```

## Pointing at an Existing Server

You do not need to move an existing server into `server/`. Set absolute paths in `config.yml`:

```yaml
server:
  directory: "/srv/minecraft/tech-smp"
  jar: "server.jar"
```

Or pass one-off CLI overrides:

```bash
java -jar mccextensions.jar run --server-dir /srv/minecraft/tech-smp --server-jar server.jar
```
