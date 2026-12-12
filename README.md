<div align="center">

# MCCExtensions

**Standalone Java launcher, in-memory agent, and extension ecosystem for Minecraft servers.**

[![Java 8](https://img.shields.io/badge/Java-8-orange)](https://adoptium.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

</div>

---

## What is it?

MCCExtensions launches an unmodified server JAR in a managed JVM with an in-memory Java agent. A server adapter connects independently published Java 8 extensions to the server features it supports.

Install a server adapter separately. The [Carpet 1.12.2 adapters](docs/architecture/carpet-1.12.2-adapter.md) support gnembon’s carpetmod112 v22_03_22 and compatible fork builds. Other Carpet builds can supply their own adapter. See [Writing a New Server Adapter](docs/architecture/writing-a-new-adapter.md).

## Documentation

**For complete setup, configuration, extension development, MCDReforged coexistence, and architecture documentation:**
**[MCCExtensions Documentation](docs/README.md)**

## Features

- **Unmodified Server JAR**: Applies all hooks in memory via `-javaagent` before target classes load; your server JAR stays bit-for-bit identical and directly runnable.
- **`/carpet` Rules**: Extensions register rules before `world/carpet.conf` loads, with typed validation, defaults, options, presets, tab completion, CarpetClient sync, and lossless persistence across extension removal and reinstall.
- **Isolated Extension Runtime**: SemVer & capability checks, DAG dependency resolution, per-extension classloaders, and transactional rollback on partial initialization failure.
- **Optional Built-In Features**: On supported forks, toggle or delegate built-ins such as `/rng` during managed launches while leaving direct launches untouched.
- **MCDReforged Coexistence**: Transparent console passthrough (`--managed-by-external`), exit-code propagation, and parent-liveness watchdog preventing orphaned server JVMs.
- **Verified Extension JARs**: Drop Java 8 extension JARs into `mccextensions/extensions/` and validate bytecode compatibility and manifests with `verify-jar` and `list`.

## Requirements

- **Java 8** (OpenJDK 8 / Temurin 8)
- An executable server JAR and a compatible MCCExtensions adapter

## Installation

1. Download `mccextensions.jar` from [Releases](https://github.com/froyln/MCCExtensions/releases) into a new `mccextensions/` folder alongside your `server/` folder.
2. Initialize the default layout and `config.yml`:
   ```bash
   java -jar mccextensions/mccextensions.jar init --home mccextensions
   ```
3. Set `server.jar` to your server JAR in `mccextensions/config.yml`. Place the matching adapter’s `-all.jar` in `mccextensions/adapters/`.
4. Verify your runtime and server JAR compatibility:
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
3. Or launch the server directly without MCCExtensions at any time:
   ```bash
   cd server && java -Xms2G -Xmx4G -jar server.jar nogui
   ```

## Ecosystem

- **Developer Starter Template**: [`MCCExtensions-Template`](https://github.com/froyln/MCCExtensions-Template)
- **First-Party Extensions**: [`MCCExtensions-ChatBridge`](https://github.com/froyln/MCCExtensions-ChatBridge), [`MCCExtensions-Backups`](https://github.com/froyln/MCCExtensions-Backups), [`MCCExtensions-RNG`](https://github.com/froyln/MCCExtensions-RNG)

## Building from Source

Gradle uses a Java 8 toolchain for project bytecode. The live Carpet tests run when the server fixture is available.

```bash
./gradlew check :mccextensions-launcher:shadowJar
```

The standalone launcher JAR is generated at `mccextensions-launcher/build/libs/mccextensions.jar`.

## License

[MIT License](LICENSE)
