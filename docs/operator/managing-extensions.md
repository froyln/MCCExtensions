# Managing Extensions

## Installing Extensions

1. Download or build the extension's Java 8 `.jar` file.
2. Optionally validate its manifest and Java 8 bytecode compatibility before placing it on the server:
   ```bash
   java -jar mccextensions.jar verify-jar path/to/extension.jar
   ```
3. Copy the `.jar` into `mccextensions/extensions/` (or the path configured under `extensions.directory` in `config.yml`).
4. List discovered extensions:
   ```bash
   java -jar mccextensions.jar list --home mccextensions
   ```
5. Restart the server for new or updated extensions to load.

## Updating Extensions

Stop the server, replace the old `.jar` in `mccextensions/extensions/` with the new release `.jar`, and start the server again. Extension configs in `mccextensions/config/` and Carpet rule defaults in `world/carpet.conf` are preserved across updates.

## Removing & Reinstalling Extensions (Lossless `carpet.conf`)

When you remove an extension (delete its JAR from `mccextensions/extensions/`) and restart:

- All Carpet rules and commands registered by that extension disappear cleanly from `/carpet`, tab completion, `/help`, and CarpetClient sync.
- Its saved lines in `world/carpet.conf` are **preserved losslessly** on disk—even if you run `/carpet setDefault` or `/carpet removeDefault` on other rules while the extension is absent.
- When you place the extension JAR back in `mccextensions/extensions/` and restart, its saved `carpet.conf` settings are automatically restored before worlds load.

## Failure Policies (`extensions.failurePolicy`)

- **`fail-fast` (default)**: If any extension throws during `onInitialize`, all of its partial rules, commands, listeners, and tasks are rolled back and the server exits with code `4` before touching `world/`.
- **`isolate-optional`**: The failing extension is rolled back and unloaded, any extensions depending on it are skipped, and the remaining healthy extensions continue booting.
