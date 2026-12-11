# Managing Extensions

## Installing from the Catalogue

1. Refresh the catalogue index:
   ```bash
   java -jar mccextensions.jar catalogue refresh
   ```
2. Search or inspect an extension:
   ```bash
   java -jar mccextensions.jar search chat
   java -jar mccextensions.jar info chatbridge
   ```
3. Install (with automatic SHA-256 verification and compatibility checks across launcher, adapter, server build, and API version):
   ```bash
   java -jar mccextensions.jar install chatbridge backups
   ```
4. Restart the server for new extensions to load.

## Updating and Rolling Back

```bash
java -jar mccextensions.jar update --all
# If an update causes trouble, roll back atomically:
java -jar mccextensions.jar rollback chatbridge 1.0.0
```

Previous JARs are archived in `mccextensions/rollback/<id>/` and tracked in `mccextensions/extensions-lock.json`.

## Removing & Reinstalling Extensions (Lossless `carpet.conf`)

When you remove an extension (`java -jar mccextensions.jar remove chatbridge` or delete its JAR from `extensions/`) and restart:

- All Carpet rules and commands registered by that extension disappear cleanly from `/carpet`, tab completion, `/help`, and CarpetClient sync.
- Its saved lines in `world/carpet.conf` are **preserved losslessly** on disk—even if you run `/carpet setDefault` or `/carpet removeDefault` on other rules while the extension is absent.
- When you reinstall the extension and restart, its saved `carpet.conf` settings are automatically restored before worlds load.

## Failure Policies (`extensions.failurePolicy`)

- **`fail-fast` (default)**: If any extension throws during `onInitialize`, all of its partial rules, commands, listeners, and tasks are rolled back and the server exits with code `4` before touching `world/`.
- **`isolate-optional`**: The failing extension is rolled back and unloaded, any extensions depending on it are skipped, and the remaining healthy extensions continue booting.
