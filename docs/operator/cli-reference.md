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
| `--allow-unsupported-java` | Permit the configured Java version for `doctor` and `run`. Java 8 remains the default. |
| `--version` / `-v` | Print launcher and API versions. |
| `--help` / `-h` | Print CLI help. |

## Commands

| Command | Purpose |
|---|---|
| `init` | Create `extensions/`, `config/`, `logs/`, `cache/`, `rollback/`, create `adapters/`, extract runtime JARs, and write default `config.yml`. |
| `run` | Pre-flight validate server JAR, launch the child JVM with `-javaagent`, pump I/O, supervise shutdown. |
| `doctor` / `check` | Check the Java executable and adapter match without launching the server. Java agent paths cannot contain an equals sign, so choose a home path without one. |
| `list` | List all extension JARs. Returns exit code 1 if any fail verification and 2 for an invalid extensions directory. |
| `backup-apply` | Apply a pending staged backup restore while the server is stopped. Relative archive paths resolve from the server directory. |
| `verify-jar <jar>` | Validate an extension JAR (Java 8 bytecode `<= 52`, `mccextension.json` schema). |

## Exit Codes

| Code | Meaning |
|---|---|
| `0` | Clean server shutdown or CLI success. |
| `1` | Server runtime crash, failed `DedicatedServer.init()` (e.g. EULA unaccepted or port already in use), or general CLI error. |
| `2` | Invalid configuration, missing server directory/JAR, missing compatible Java executable, or bad CLI arguments. |
| `3` | Incompatible server JAR or failed bytecode transformation audit (`TransformAudit`). |
| `4` | Fatal extension load, dependency, or `onInitialize` failure under `failurePolicy: fail-fast`. |
| `75` | Internal child exit code requesting a launcher-executed staged backup restore (handled automatically in standalone mode). |

## Interrupted restores

The launcher records an attempt ID in the pending manifest and places a matching receipt inside the staged world. The filesystem must support atomic replacement of the manifest. If cleanup stops after the world moves into place, leave both files intact and rerun the restore. The launcher recognizes the receipt and clears the request without replacing the world again. Check launcher output for any retained cleanup paths.

## Server administration

Use the console or an account with operator level 4. The lowercase alias `/mccextensions` also works.

- `/MCCExtensions reload` rescans the extensions directory, checks dependencies and reloads all extensions without disconnecting players. Replace JARs by moving new files into place. Wait for backup jobs to finish first. Reload resets in-memory extension state and reapplies saved extension rules from carpet.conf. It does not reload the launcher or adapter.
- `/MCCExtensions reboot` saves and stops the server. The standalone launcher starts a new server JVM after the old one exits with code 76. Players must reconnect. Under MCDR, use the external supervisor to restart.

Discovery errors leave the current extensions running. If initialization fails after unload under fail-fast policy, fix the reported problem and run reload again. The management command remains available.
