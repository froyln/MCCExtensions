# Getting Started

## Requirements

- **Java 8 (OpenJDK 8 / Temurin 8)** for running Carpet 1.12.2 (e.g., `/usr/lib/jvm/java-8-openjdk/bin/java`).
- An executable **Carpet 1.12.2** server JAR recognized by the installed adapter.

## Default Directory Layout

```text
my-mc-server/
├── mccextensions/
│   ├── mccextensions.jar               # Standalone launcher & CLI
│   ├── config.yml                      # Operator configuration
│   ├── extensions/                     # Installed extension JARs (Java 8)
│   ├── config/                         # Per-extension YAML config files
│   ├── adapters/                       # Bundled server adapters (auto-extracted)
│   ├── runtime/                        # Bundled agent, API, and runtime (auto-extracted)
│   ├── rollback/                       # Pre-restore world backups from staged restores
│   ├── cache/                          # Runtime lockfile and temporary bootstrap files
│   └── logs/                           # Launcher diagnostic logs
└── server/
    ├── server.jar         # UNMODIFIED on disk
    ├── eula.txt
    ├── server.properties
    └── world/
```

## Quick Setup

1. Create the layout and place `mccextensions.jar` inside `mccextensions/`:
   ```bash
   mkdir -p mccextensions server
   java -jar mccextensions/mccextensions.jar init --home mccextensions
   ```
2. Place your executable Carpet JAR at `server/server.jar`. Set `server.jar` in `mccextensions/config.yml` to `server.jar`, or use your actual filename. Adjust `server.directory` for an existing installation.
3. Verify your Java 8 path and server JAR compatibility before launching:
   ```bash
   java -jar mccextensions/mccextensions.jar doctor --home mccextensions
   ```
4. Launch the server via MCCExtensions:
   ```bash
   java -jar mccextensions/mccextensions.jar run --home mccextensions
   ```

## Starting Without MCCExtensions (Direct Launch)

MCCExtensions **never modifies** your Carpet JAR on disk. To start the exact same server directly without MCCExtensions or any extensions:

```bash
cd server
/usr/lib/jvm/java-8-openjdk/bin/java -Xms2G -Xmx4G -jar server.jar nogui
```
