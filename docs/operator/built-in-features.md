# Optional Built-In Features (`/rng`)

Kisde-Carpet includes specialized technical features such as `/rng` (`CommandRNG`), linked rules (`commandRNG`, `netherRNG`, `endRNG`), internal state (`CarpetSettings.setSeed`, `CarpetSettings.endChunkSeed`), and `/log rng` (`LoggerRegistry.__rng`).

MCCExtensions lets operators control built-in `/rng` during managed launches via `config.yml`:

```yaml
features:
  builtIn:
    rng: "enabled"   # "enabled" | "disabled" | "delegated"
```

## Modes

| Mode | Built-in `/rng`, `commandRNG`, `netherRNG`, `endRNG`, `/log rng` | `RngManipulationCapability` for extensions |
|---|---|---|
| `enabled` *(default)* | Active (identical to stock Kisde-Carpet) | Not exposed (built-in owns RNG) |
| `disabled` | Hidden from `/carpet`, commands, and `/log`; world/generator RNG flags forced off; saved `carpet.conf` lines preserved | Disabled |
| `delegated` | Built-in command/rules/logger suppressed cleanly | Exposed to extensions declaring `"rng.manipulation"` (such as `MCCExtensions-RNG`) |

## Direct Server Launch

Because Kisde-Carpet's JAR on disk is **never modified**, launching the exact same server JAR directly (`java -jar Kisde-Carpet-1.12.2.jar nogui`) always runs stock Kisde-Carpet with built-in `/rng` enabled as usual.
