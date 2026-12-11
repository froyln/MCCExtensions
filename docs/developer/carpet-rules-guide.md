# Real `/carpet` Rules Guide

MCCExtensions integrates extension rules directly into Kisde-Carpet's `CarpetSettings`, `/carpet`, tab completion, `world/carpet.conf`, and `CarpetClient` sync.

## Registration Timing

Extension `onInitialize(ExtensionContext)` runs **before** `CarpetSettings.applySettingsFromConf(server)` inside `CarpetServer.onServerLoaded`. Register all rules in `onInitialize`, and read persisted values in `onRulesApplied(RuleSnapshot)` or later.

## Supported Rule Types

- `RuleDefinition.bool(name, defaultValue)`
- `RuleDefinition.integer(name, defaultValue)`
- `RuleDefinition.decimal(name, defaultValue)`
- `RuleDefinition.string(name, defaultValue)`
- `RuleDefinition.enumeration(name, EnumClass.class, defaultValue)`
- `RuleDefinition.commandPermission(name, defaultLevel)` — standard Kisde-Carpet permission rule (`"true"`, `"false"`, `"ops"`, `"0"`..`"4"`).

## Options, Validators, Presets, and Categories

```java
RuleHandle<Integer> maxSlots = ctx.rules().register(
    RuleDefinition.integer("backupMaxSlots", 5)
        .desc("Maximum number of backup slots retained")
        .extra("Oldest slots are pruned automatically after a successful backup")
        .categories(RuleCategoryTag.FEATURE)
        .tags("backups")
        .options(3, 5, 10, 20)                // Default MUST be in options (CarpetClient requirement)
        .creativeDefault("10")                // Optional preset override for /carpet use creative
        .validator((changeCtx, value) -> value >= 1 && value <= 100
                ? ValidationResult.accept()
                : ValidationResult.reject("Must be between 1 and 100"))
        .build()
);

maxSlots.onChange((changeCtx, oldVal, newVal) -> {
    // Runs on Server thread after validation succeeds
});
```

## Persistence & Extension Removal/Reinstall

- `/carpet setDefault <rule> <value>` validates the value first, applies it, and writes `world/carpet.conf` atomically via `LosslessCarpetConfStore`.
- When your extension JAR is removed and the server restarts, its rules disappear from `/carpet` and client sync, **but their lines in `world/carpet.conf` remain untouched** even when operators modify other rules.
- When your extension is reinstalled, saved settings are restored automatically on startup.
