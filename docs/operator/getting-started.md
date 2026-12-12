# Getting Started

## Requirements

- **Java 8 (OpenJDK 8 / Temurin 8)** for the default managed JVM (e.g., `/usr/lib/jvm/java-8-openjdk/bin/java`).
- An executable server JAR with a compatible adapter. See [Carpet 1.12.2 setup](../architecture/carpet-1.12.2-adapter.md) for gnembon’s carpetmod112 v22_03_22 and adapter selection.

## Default Directory Layout

```text
my-mc-server/
├── mccextensions/
│   ├── mccextensions.jar               # Standalone launcher & CLI
│   ├── config.yml                      # Operator configuration
│   ├── extensions/                     # Installed extension JARs (Java 8)
│   ├── config/                         # Per-extension YAML config files
│   ├── adapters/                       # Operator-installed adapters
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
2. Place your JAR at `server/server.jar` or set `server.directory` and `server.jar` to match your installation. Put the matching adapter JAR in `mccextensions/adapters/` and optionally set `adapter.id` to its provider ID. See the [adapter guide](../architecture/writing-a-new-adapter.md) for launch and Java version requirements.
3. Verify your Java 8 path and server JAR compatibility before launching:
   ```bash
   java -jar mccextensions/mccextensions.jar doctor --home mccextensions
   ```
4. Launch the server via MCCExtensions:
   ```bash
   java -jar mccextensions/mccextensions.jar run --home mccextensions
   ```

## Starting Without MCCExtensions (Direct Launch)

MCCExtensions **never modifies** your server JAR on disk. To start the exact same server directly without MCCExtensions or any extensions:

```bash
cd server
/usr/lib/jvm/java-8-openjdk/bin/java -Xms2G -Xmx4G -jar server.jar nogui
```

### Restores across filesystems

When the launcher rollback directory and the world are on different filesystems, the launcher keeps the previous world in `.mccextensions-rollback/` beside the world directory. The launcher logs this location before the swap.
