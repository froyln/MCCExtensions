# MCDReforged Integration

MCCExtensions is designed to run cleanly as MCDReforged's `start_command` without breaking MCDR console parsing or leaving orphaned Java processes behind.

## MCDR `config.yml`

```yaml
working_directory: server
start_command: java -jar ../mccextensions/mccextensions.jar run --home ../mccextensions --managed-by-external
handler: vanilla_handler
```

## Process Ownership & Console Passthrough

- **MCDReforged** owns start/stop policy, restarts, MCDR plugins, and console command dispatch.
- **MCCExtensions Launcher** (`--managed-by-external`) acts as a transparent single-run wrapper:
  - Streams child `stdout`/`stderr` byte-for-byte unmodified so MCDR's `vanilla_handler` parses startup (`Done (...)!`), chat, joins, leaves, and `Saved the game` identically to a direct launch.
  - Routes launcher diagnostics to `mccextensions/logs/launcher.log` instead of polluting `stdout`.
  - Flushes every line written to `stdin` (`stop`, `save-all`, `tellraw`, `/carpet`) directly to the child JVM.
  - Propagates the child server's exact exit code back to MCDR.
  - Disables launcher-driven auto-restarts on staged backup restores (live `/backup restore` refuses in-place overwrite and instructs operators to stop via MCDR and run `backup-apply`).

## Orphan-Free Shutdown Guarantees

1. **Normal MCDR `stop`**: MCDR sends `stop\n` -> Launcher forwards to child -> child flushes worlds and exits `0` -> Launcher exits `0`.
2. **`SIGTERM` / `SIGINT` to Launcher**: Launcher shutdown hook sends `stop\n` + loopback control-socket `SHUTDOWN`, waits `gracefulShutdownTimeoutSeconds`, then escalates to `SIGTERM` -> `SIGKILL`.
3. **Hard `SIGKILL` to Launcher (e.g., MCDR kill or crash)**: Both the child's stdin pipe and the loopback `ControlSocketServer` close immediately. The child agent's `ParentLivenessWatchdog` detects EOF and invokes `MinecraftServer.initiateShutdown()` (with a 15-second hard-halt fallback), ensuring zero orphaned Kisde-Carpet processes remain.

## Verification Checklist

After stopping or killing MCDR:

```bash
pgrep -af Kisde-Carpet   # Must return nothing
ss -tlnp | grep 25565    # Port must be unbound
```
