# Commands & Permissions

Register commands inside `onInitialize(ExtensionContext)` via `ctx.commands().register(CommandSpec)`:

```java
ctx.commands().register(
    CommandSpec.builder("mycmd")
        .aliases("mc")
        .usage("/mycmd <status|reload>")
        .requiredOpLevel(2)
        .permissionRule("commandMyCmd")
        .completer(ctx -> {
            if (ctx.args().length <= 1) {
                String last = ctx.args().length == 0 ? "" : ctx.args()[0];
                return CommandCompletions.matchingPrefix(last, "status", "reload");
            }
            return Collections.emptyList();
        })
        .executor(ctx -> {
            ctx.sender().sendMessage(
                TextBuilder.create()
                    .append("[MyExt] ", TextComponent.Color.AQUA)
                    .append("Status OK", TextComponent.Color.GREEN)
                    .build()
            );
        })
        .build()
);
```

## Permission Rules

Setting `.permissionRule("commandMyCmd")` evaluates Kisde-Carpet's permission syntax:
- `"true"` or `"0"`: allowed for all players and console.
- `"false"`: disabled for everyone.
- `"ops"`: requires OP level `2` (`sender.hasPermission(2, name)`).
- `"1"`..`"4"`: requires the corresponding OP level.

Commands registered via `CommandRegistry` become real Minecraft 1.12.2 `CommandBase` instances and are unregistered automatically if `onInitialize` fails and rolls back.
