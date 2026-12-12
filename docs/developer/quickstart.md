# Extension Developer Quickstart

## 1. Create Your Repository from `MCCExtensions-Template`

Click **Use this template** on [`froyln/MCCExtensions-Template`](https://github.com/froyln/MCCExtensions-Template) (or clone it directly):

```bash
git clone https://github.com/froyln/MCCExtensions-Template.git my-carpet-extension
cd my-carpet-extension
```

## 2. Configure `gradle.properties`

```properties
extensionId=my_extension
extensionName=MyExtension
extensionVersion=1.0.0
mccextensionsApiVersion=1.0.0
```

## 3. Implement `Extension`

```java
package com.example.myextension;

import dev.mccextensions.api.*;
import dev.mccextensions.api.command.*;
import dev.mccextensions.api.rule.*;

public final class MyExtension implements Extension {
    private RuleHandle<Boolean> enabled;

    @Override
    public void onInitialize(ExtensionContext ctx) {
        enabled = ctx.rules().register(
                RuleDefinition.bool("myFeatureEnabled", false)
                        .desc("Enables my custom feature")
                        .categories(RuleCategoryTag.FEATURE)
                        .tags("myextension")
                        .build()
        );

        ctx.commands().register(
                CommandSpec.builder("mycmd")
                        .usage("/mycmd [status]")
                        .permissionRule("myFeatureEnabled")
                        .completer(c -> CommandCompletions.matchingPrefix(
                                c.args().length == 0 ? "" : c.args()[0], "status"))
                        .executor(c -> c.sender().sendMessage("myFeatureEnabled=" + enabled.get()))
                        .build()
        );
    }

    @Override
    public void onRulesApplied(RuleSnapshot snapshot) {
        // Saved values from world/carpet.conf are now applied!
    }
}
```

## 4. Test Offline (No Minecraft JAR Needed)

```bash
./gradlew test verifyExtensionJar
```

`mccextensions-testkit` (`MockServerHarness`) tests rules, validators, `carpet.conf` persistence, commands, tab completion, and rollback in under a second.

## 5. Run Live Against Carpet 1.12.2

Copy your adapter JAR to `.dev-server/mccextensions/adapters/`. The first launch creates `.dev-server/server/eula.txt` with `eula=false` and stops. Review the [Minecraft EULA](https://aka.ms/MinecraftEULA). If you agree, set `eula=true` there and rerun the command.

```bash
./gradlew runDevServer \
  -PmccextensionsLauncherJar=/path/to/mccextensions.jar \
  -PmccextensionsServerJar=/path/to/server.jar
```

Add `-Pdebug=true` to attach a remote JDWP debugger on port `5005`.
