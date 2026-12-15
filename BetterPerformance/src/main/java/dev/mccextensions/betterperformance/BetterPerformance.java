package dev.mccextensions.betterperformance;

import dev.mccextensions.api.Extension;
import dev.mccextensions.api.ExtensionContext;
import dev.mccextensions.api.ServerContext;
import dev.mccextensions.api.ShutdownContext;
import dev.mccextensions.api.capability.OptimizationControls;
import dev.mccextensions.api.capability.OptimizationControls.Group;
import dev.mccextensions.api.command.CommandContext;
import dev.mccextensions.api.command.CommandSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class BetterPerformance implements Extension {
    private static final String USAGE = "/BetterPerformance <enable|all|optimization> <true|false>";
    private final Map<String, Group> options = new LinkedHashMap<>();
    private final EnumSet<Group> selected = EnumSet.allOf(Group.class);
    private boolean enabled = true;
    private ExtensionContext context;
    private OptimizationControls controls;

    @Override
    public void onInitialize(ExtensionContext context) {
        controls = context.capabilities().get(OptimizationControls.class)
                .orElseThrow(() -> new IllegalStateException("Missing server.optimizationControls"));
        this.context = context;
        for (Group group : Group.values()) {
            StringBuilder name = new StringBuilder();
            for (String word : group.name().split("_")) {
                name.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
            }
            options.put(name + "Optimization", group);
        }
        context.commands().register(CommandSpec.builder("BetterPerformance").aliases("betterperformance")
                .requiredOpLevel(2).usage(USAGE).executor(this::execute)
                .completer(cmd -> complete(cmd.args())).build());
    }

    @Override
    public void onServerLoaded(ServerContext server) {
        apply();
        context.logger().info("BetterPerformance enabled allocation optimizations");
    }

    @Override
    public void onShutdown(ShutdownContext shutdown) {
        controls.setEnabled(Collections.emptySet());
    }

    private void apply() {
        controls.setEnabled(enabled ? selected.clone() : Collections.emptySet());
    }

    private void execute(CommandContext cmd) {
        String[] args = cmd.args();
        if (args.length == 0) {
            cmd.sender().sendMessage("BetterPerformance enable=" + enabled);
            options.forEach((name, group) -> cmd.sender().sendMessage(name + "=" + selected.contains(group)));
            return;
        }
        if (args.length != 2 || !("true".equalsIgnoreCase(args[1]) || "false".equalsIgnoreCase(args[1]))) {
            cmd.sender().sendMessage(USAGE);
            return;
        }
        boolean value = Boolean.parseBoolean(args[1]);
        if ("enable".equalsIgnoreCase(args[0])) {
            enabled = value;
        } else if ("all".equalsIgnoreCase(args[0])) {
            if (value) selected.addAll(EnumSet.allOf(Group.class));
            else selected.clear();
        } else {
            Group group = options.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(args[0]))
                    .map(Map.Entry::getValue).findFirst().orElse(null);
            if (group == null) {
                cmd.sender().sendMessage(USAGE);
                return;
            }
            if (value) selected.add(group);
            else selected.remove(group);
        }
        apply();
        cmd.sender().sendMessage("BetterPerformance " + args[0] + "=" + value
                + (enabled ? "" : " (master disabled)"));
    }

    private List<String> complete(String[] args) {
        List<String> choices = new ArrayList<>();
        if (args.length <= 1) {
            choices.add("enable");
            choices.add("all");
            choices.addAll(options.keySet());
        } else if (args.length == 2) {
            choices.addAll(Arrays.asList("true", "false"));
        }
        if (args.length > 0) {
            String prefix = args[args.length - 1];
            choices.removeIf(name -> !name.regionMatches(true, 0, prefix, 0, prefix.length()));
        }
        return choices;
    }
}
