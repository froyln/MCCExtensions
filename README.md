<div align="center">

# MCCExtensions

**Standalone Java 8 launcher, in-memory adapter, and extension ecosystem for Kisde-Carpet 1.12.2 Minecraft servers.**

[![Java 8](https://img.shields.io/badge/Java-8-orange)](https://adoptium.net/)
[![Minecraft 1.12.2](https://img.shields.io/badge/Minecraft-1.12.2-brightgreen)](https://www.minecraft.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

</div>

---

## What is it?

MCCExtensions launches an unmodified Kisde-Carpet 1.12.2 server JAR as a managed child JVM with an in-memory Java agent and server adapter. Operators can install independently published Java 8 extensions that add real `/carpet` rules, commands, events, and server tools—without modifying or rebuilding the server JAR on disk.

## Documentation

**For complete setup, configuration, extension development, MCDReforged coexistence, and architecture documentation:**
**[MCCExtensions Documentation](docs/README.md)**

## Features

- **Unmodified Server JAR**: Applies all hooks in memory via `-javaagent` before target classes load; your Kisde-Carpet JAR stays bit-for-bit identical and directly runnable.
- **Real `/carpet` Rules**: Extensions register rules before `world/carpet.conf` loads, with typed validation, defaults, options, presets, tab completion, CarpetClient sync, and lossless persistence across extension removal and reinstall.
- **Isolated Extension Runtime**: SemVer & capability checks, DAG dependency resolution, per-extension classloaders, and transactional rollback on partial initialization failure.
- **Optional Built-In Features**: Toggle or delegate Kisde-Carpet built-ins such as `/rng` during managed launches while leaving direct launches untouched.
- **MCDReforged Coexistence**: Transparent console passthrough (`--managed-by-external`), exit-code propagation, and parent-liveness watchdog preventing orphaned server JVMs.
- **Extension Catalogue & CLI**: Search, verify compatibility, install, update, remove, and roll back extensions with SHA-256 verification.

## Requirements

- **Java 8** (OpenJDK 8 / Temurin 8)
- An unmodified **Kisde-Carpet 1.12.2** server JAR

## Installation

1. Download `mccextensions.jar` from [Releases](https://github.com/froyln/MCCExtensions/releases) into a new `mccextensions/` folder alongside your `server/` folder.
2. Initialize the default layout and `config.yml`:
   ```bash
   java -jar mccextensions/mccextensions.jar init --home mccextensions
   ```
3. Verify your Java 8 runtime and server JAR compatibility:
   ```bash
   java -jar mccextensions/mccextensions.jar doctor --home mccextensions
   ```

## Configuration

Edit `mccextensions/config.yml` (see [Configuration Reference](docs/operator/configuration.md) for all options):

```yaml
schemaVersion: 1
server:
  directory: "../server"
  jar: "Kisde-Carpet-1.12.2.jar"
  args: ["nogui"]
jvm:
  javaExecutable: "auto"
  minMemory: "2G"
  maxMemory: "4G"
```

## Usage

1. Start your managed server:
   ```bash
   java -jar mccextensions/mccextensions.jar run --home mccextensions
   ```
2. Install extensions from the catalogue:
   ```bash
   java -jar mccextensions/mccextensions.jar install chatbridge backups
   ```
3. Or launch Kisde-Carpet directly without MCCExtensions at any time:
   ```bash
   cd server && java -Xms2G -Xmx4G -jar Kisde-Carpet-1.12.2.jar nogui
   ```

## Ecosystem

- **Developer Starter Template**: [`MCCExtensions-Template`](https://github.com/froyln/MCCExtensions-Template)
- **Extension Catalogue**: [`MCCExtensions-Catalogue`](https://github.com/froyln/MCCExtensions-Catalogue)
- **First-Party Extensions**: [`MCCExtensions-ChatBridge`](https://github.com/froyln/MCCExtensions-ChatBridge), [`MCCExtensions-Backups`](https://github.com/froyln/MCCExtensions-Backups), [`MCCExtensions-RNG`](https://github.com/froyln/MCCExtensions-RNG)

## Building from Source

Requires Java 8 (configured via Gradle toolchain):

```bash
./gradlew check :mccextensions-launcher:shadowJar
```

The standalone launcher JAR is generated at `mccextensions-launcher/build/libs/mccextensions.jar`.

## License

[MIT License](LICENSE)
