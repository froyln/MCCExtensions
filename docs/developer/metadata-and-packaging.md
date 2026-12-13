# Metadata & Java 8 Packaging

## `mccextension.json` Reference

Every extension JAR must include `mccextension.json` at the JAR root:

```json
{
  "schemaVersion": 1,
  "id": "chatbridge",
  "name": "ChatBridge",
  "version": "1.0.0",
  "description": "Bi-directional server chat relay",
  "authors": ["YourName"],
  "license": "MIT",
  "javaVersion": 8,
  "entrypoint": "com.example.chatbridge.ChatBridgeExtension",
  "apiVersion": "^1.0.0",
  "capabilities": {
    "required": ["carpet.rules", "commands", "events.chat", "events.player", "scheduler"],
    "optional": ["events.broadcast"]
  },
  "adapters": {},
  "dependencies": {
    "required": {},
    "optional": {}
  },
  "conflicts": [],
  "exclusiveSlots": [],
  "exports": []
}
```

### Validation Rules

- `id`: lowercase `[a-z][a-z0-9_-]{1,47}`, unique across loaded extensions.
- `version`: strict SemVer (`MAJOR.MINOR.PATCH`).
- Omitted schemaVersion and javaVersion default to 1 and 8 respectively. Explicit values must match those defaults. Except for the root module-info.class descriptor ignored by Java 8, all class entries in the JAR must have classfile major version `<= 52`.
- Leave `adapters` empty for portable extensions. List provider IDs and version ranges only when a specific adapter is required.
- `apiVersion` & `adapters`: SemVer range expressions (`^`, `~`, `>=`, `<=`, `>`, `<`, `=`, `||`, space-separated AND).
- `exclusiveSlots`: claims exclusive ownership of an engine hook slot (e.g. `["lighting-engine"]`). Two extensions claiming the same slot fail resolution cleanly.

## Classloader Isolation & Shading

Each extension runs in its own `ExtensionClassLoader`:
- **Parent-first**: `java.*`, `javax.*`, `org.slf4j.*`, `org.apache.logging.log4j.*`, `dev.mccextensions.api.*`, `com.google.gson.*`.
- **Blocked**: `dev.mccextensions.runtime.*`, `dev.mccextensions.agent.*`, `dev.mccextensions.adapter.*`, `mccextensions.shaded.*`, and server internals (`carpet.*`, `net.minecraft.*`, Notch root classes).
- **Child-first**: your extension's own classes and any shaded private libraries.

Always depend on `mccextensions-api` as `compileOnly`, shade & relocate private third-party dependencies under your own package, and run `./gradlew verifyExtensionJar` before publishing.
