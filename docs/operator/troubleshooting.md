# Troubleshooting

## Exit Code Quick Reference

- **Exit `1`**: Check `server/logs/latest.log` and `server/crash-reports/`. Common causes: `eula.txt` not set to `eula=true`, or `server-port` already bound.
- **Exit `2`**: Check `mccextensions/logs/launcher.log`. Common causes: invalid `config.yml`, missing `server.jar`, or Java 8 not found (`jvm.javaExecutable`).
- **Exit `3`**: Server JAR failed pre-flight fingerprinting or bytecode transformation verification. Run `java -jar mccextensions.jar doctor` for exact missing class/method diagnostics.
- **Exit `4`**: An extension threw during initialization under `failurePolicy: fail-fast`. Inspect the stack trace in `stderr` / `server/logs/latest.log`.

## Enabling Bytecode Verification Diagnostics

Set `adapter.verifyBytecode: true` in `config.yml` to run ASM structural and `BasicVerifier` checks on every transformed class before the JVM defines it.

## Verifying the Server JAR Was Not Modified

```bash
sha256sum server/Kisde-Carpet-1.12.2.jar
```

The checksum before and after any MCCExtensions run is always identical.
