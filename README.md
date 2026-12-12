<div align="center">

# MCCExtensions

**Standalone Java 8 launcher, in-memory adapter, and extension ecosystem for Carpet 1.12.2 Minecraft servers.**

[![Java 8](https://img.shields.io/badge/Java-8-orange)](https://adoptium.net/)
[![Minecraft 1.12.2](https://img.shields.io/badge/Minecraft-1.12.2-brightgreen)](https://www.minecraft.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

</div>

---

## What is it?

The bundled adapter supports selected Carpet 1.12.2 builds. Run `doctor` to check your JAR. Other forks need a [compatible adapter](docs/architecture/writing-a-new-adapter.md).

MCCExtensions launches an unmodified Carpet 1.12.2 server JAR as a managed child JVM with an in-memory Java agent and server adapter. Operators can install independently published Java 8 extensions that add real `/carpet` rules, commands, events, and server tools—without modifying or rebuilding the server JAR on disk.

## Documentation

**For complete setup, configuration, extension development, MCDReforged coexistence, and architecture documentation:**
**[MCCExtensions Documentation](docs/README.md)**

## Features

- **Unmodified Server JAR**: Applies all hooks in memory via `-javaagent` before target classes load; your Carpet JAR stays bit-for-bit identical and directly runnable.
- **Real `/carpet` Rules**: Extensions register rules before `world/carpet.conf` loads, with typed validation, defaults, options, presets, tab completion, CarpetClient sync, and lossless persistence across extension removal and reinstall.
- **Isolated Extension Runtime**: SemVer & capability checks, DAG dependency resolution, per-extension classloaders, and transactional rollback on partial initialization failure.
- **Optional Built-In Features**: On supported builds, toggle or delegate built-ins such as `/rng` during managed launches while leaving direct launches untouched.
- **MCDReforged Coexistence**: Transparent console passthrough (`--managed-by-external`), exit-code propagation, and parent-liveness watchdog preventing orphaned server JVMs.
- **Verified Extension JARs**: Drop Java 8 extension JARs into `mccextensions/extensions/` and validate bytecode compatibility and manifests with `verify-jar` and `list`.

## Requirements

- **Java 8** (OpenJDK 8 / Temurin 8)
- An executable **Carpet 1.12.2** server JAR recognized by the installed adapter

## Installation

1. Download `mccextensions.jar` from [Releases](https://github.com/froyln/MCCExtensions/releases) into a new `mccextensions/` folder alongside your `server/` folder.
2. Initialize the default layout and `config.yml`:
   ```bash
   java -jar mccextensions/mccextensions.jar init --home mccextensions
   ```
3. Set `server.jar` in `mccextensions/config.yml` to the actual filename under `server/`. The examples use `server.jar`.
4. Verify your Java 8 runtime and server JAR compatibility:
   ```bash
   java -jar mccextensions/mccextensions.jar doctor --home mccextensions
   ```

## Configuration

Edit `mccextensions/config.yml` (see [Configuration Reference](docs/operator/configuration.md) for all options):

```yaml
schemaVersion: 1
server:
  directory: "../server"
  jar: "server.jar"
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
2. Add extension JARs to `mccextensions/extensions/` and inspect them:
   ```bash
   java -jar mccextensions/mccextensions.jar list --home mccextensions
   ```
3. Or launch Carpet directly without MCCExtensions at any time:
   ```bash
   cd server && java -Xms2G -Xmx4G -jar server.jar nogui
   ```

## Ecosystem

- **Developer Starter Template**: [`MCCExtensions-Template`](https://github.com/froyln/MCCExtensions-Template)
- **First-Party Extensions**: [`MCCExtensions-ChatBridge`](https://github.com/froyln/MCCExtensions-ChatBridge), [`MCCExtensions-Backups`](https://github.com/froyln/MCCExtensions-Backups), [`MCCExtensions-RNG`](https://github.com/froyln/MCCExtensions-RNG)

## Building from Source

Requires Java 8 (configured via Gradle toolchain):

```bash
./gradlew check :mccextensions-launcher:shadowJar
```

The standalone launcher JAR is generated at `mccextensions-launcher/build/libs/mccextensions.jar`.

## License

[MIT License](LICENSE)
