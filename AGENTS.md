# MCCExtensions

Standalone Java 8 launcher, in-memory Java agent, Kisde-Carpet 1.12.2 adapter, and extension ecosystem for Minecraft servers.

## Commands

- Workflow check: `python3 scripts/check-agent-setup.py`
- Fast check (compile + unit tests): `./gradlew test`
- Build runnable distribution: `./gradlew :mccextensions-launcher:shadowJar :mccextensions-agent:shadowJar`
- Full verification (including live Kisde-Carpet integration tests): `./gradlew check :integration-tests:test`
- Publish local Maven artifacts for multi-repo extension builds: `./gradlew publishToMavenLocal`

Integration tests read a copy of `/home/froyln/Dev/Kisde-carpet/build/distributions/Kisde-Carpet-1.12.2-end-portal-fix.jar` without ever modifying it on disk, and execute the child server JVM using `/usr/lib/jvm/java-8-openjdk/bin/java`.

## Where to work

- `mccextensions-api/` — public Java 8 extension API and `ServerAdapter` SPI (zero Minecraft/Carpet imports)
- `mccextensions-testkit/` — offline unit-test harness (`MockServerHarness`) for extension authors
- `mccextensions-gradle-plugin/` — Gradle plugin providing `verifyExtensionJar` and `runDevServer`
- `mccextensions-runtime/` — extension discovery, dependency DAG, isolated `ExtensionClassLoader`, transactional registration, `ExtensionRuleRegistry`, and `LosslessCarpetConfStore`
- `mccextensions-agent/` — `-javaagent` entry point (`Premain`), relocated ASM transform pipeline, `JarInspectingClassWriter`, `TransformAudit`, `ParentLivenessWatchdog`
- `mccextensions-adapter-kisde-1.12.2/` — Kisde-Carpet 1.12.2 build fingerprinting, Notch mappings, in-memory bytecode patches, and API bridge implementations
- `mccextensions-launcher/` — standalone CLI + child JVM supervisor, `config.yml`, console passthrough, MCDR coexistence, staged backup restore, and catalogue package manager
- `integration-tests/` — end-to-end headless server, rollback, MCDR, and checksum verification tests
- `docs/` — durable operator, developer, and architecture documentation ([docs/README.md](docs/README.md))

## Project constraints

- All shipped JARs (API, testkit, runtime, agent, adapter, launcher, extensions) must compile to Java 8 bytecode (classfile major version `<= 52`).
- Never modify `/home/froyln/Dev/Kisde-carpet` source, build, or server JAR on disk; all server patches are applied in memory via `-javaagent` before target classes load.
- Keep all Notch-obfuscated and Kisde-Carpet-specific symbols isolated inside `mccextensions-adapter-kisde-1.12.2/`.
- Always shade and relocate ASM inside `mccextensions-agent` (`mccextensions.shaded.org.objectweb.asm`) and never trigger premature classloading from inside `ClassFileTransformer`.
- Preserve unknown/inactive rule lines in `carpet.conf` losslessly so removed extensions restore their saved settings on reinstall.

## Working agreement

- Inspect the relevant code and any existing changes before editing. Keep changes within the request.
- Before adding a code comment, ask whether it is necessary. If not, omit it. Keep necessary comments short and direct; explain only non-obvious constraints, never narrate edits, removed code, or what the code already says.
- Keep searches and command output scoped to the question. Summarize large findings and preserve the failure details needed to debug.
- Use the smallest useful check while iterating. Before finishing, run the relevant verification from above and report the exact command and result; explain any check that could not run.
- Update this file when a change makes one of its facts or commands false.
- Use `docs/local/PLAN.md` for work that needs a handoff across sessions or has multiple dependent steps. Keep its active task and acceptance criteria current when using it.
- When planning, write a complete, ordered task-by-task plan that an AI with limited project knowledge can execute without guessing. For each task, name the relevant files, dependencies, concrete actions, expected result, and verification. State constraints and unresolved decisions explicitly; update the plan as facts change.
- After a context reset or handoff, retain the task goal, files changed, decisions made, and checks still needed.
- Do not read or disclose secrets. Ask before destructive actions or external publication unless the user already authorized them.

## Documentation and local working files

- Write the project README using its supplied layout: centered introduction, relevant badges/demo, and practical user sections. Use `docs/local/AI_WORKFLOW.md` → Project README style for authoring guidance.
- Keep project documentation and durable context in `docs/`. Document important architecture, constraints, and decisions there even when summarized in this file; link to the relevant document.
- `docs/local/` contains local AI workflow and task notes. Read `docs/local/AI_WORKFLOW.md` when needed. Never stage, commit, force-add, or publish these files.
- Plans are local AI working material too. Keep every execution plan in `docs/local/`; never upload it to GitHub, include it in commits, or copy it into the README or public documentation.
- Keep AI workflow and operating instructions out of the project README and public documentation. Before committing, check staged paths for local working files.
