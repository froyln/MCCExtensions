# CLI Reference

```bash
java -jar mccextensions.jar [global options] <command> [command args]
```

## Global Options

| Flag | Description |
|---|---|
| `--home <dir>` | Path to `mccextensions/` home directory (defaults to the directory containing `mccextensions.jar`). |
| `--config <file>` | Explicit path to `config.yml`. |
| `--server-dir <dir>` | Override `server.directory`. |
| `--server-jar <jar>` | Override `server.jar`. |
| `--managed-by-external` / `--passthrough` | External supervisor mode (MCDReforged): transparent stdout, no auto-restart on staged restore. |
| `--allow-unsupported-java` | Bypass Java 8 version check (diagnostics only). |
| `--version` / `-v` | Print launcher and API versions. |
| `--help` / `-h` | Print CLI help. |

## Commands

| Command | Purpose |
|---|---|
| `init` | Create `extensions/`, `config/`, `logs/`, `cache/`, `rollback/`, extract bundled runtime/adapter JARs, and write default `config.yml`. |
| `run` | Pre-flight validate server JAR, launch child Java 8 JVM with `-javaagent`, pump I/O, supervise shutdown. |
| `doctor` / `check` | Verify Java 8 binary, server JAR SHA-256 & structural adapter match without launching the server. |
| `list` | List extension JARs currently present in `extensions/`. |
| `backup-apply` | Apply a pending staged backup restore while the server is stopped. |
| `verify-jar <jar>` | Validate an extension JAR (Java 8 bytecode `<= 52`, `mccextension.json` schema). |

## Exit Codes

| Code | Meaning |
|---|---|
| `0` | Clean server shutdown or CLI success. |
| `1` | Server runtime crash, failed `DedicatedServer.init()` (e.g. EULA unaccepted or port already in use), or general CLI error. |
| `2` | Invalid configuration, missing server directory/JAR, missing Java 8, or bad CLI arguments. |
| `3` | Incompatible server JAR or failed bytecode transformation audit (`TransformAudit`). |
| `4` | Fatal extension load, dependency, or `onInitialize` failure under `failurePolicy: fail-fast`. |
| `75` | Internal child exit code requesting a launcher-executed staged backup restore (handled automatically in standalone mode). |
