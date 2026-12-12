package dev.mccextensions.api.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class CommandSpec {
    @FunctionalInterface
    public interface Executor {
        void execute(CommandContext context) throws Exception;
    }

    @FunctionalInterface
    public interface Completer {
        List<String> complete(CommandContext context);
    }

    private final String name;
    private final List<String> aliases;
    private final String usage;
    private final int requiredOpLevel;
    private final String permissionRule;
    private final Executor executor;
    private final Completer completer;

    private CommandSpec(Builder b) {
        this.name = b.name;
        this.aliases = Collections.unmodifiableList(new ArrayList<>(b.aliases));
        this.usage = b.usage;
        this.requiredOpLevel = b.requiredOpLevel;
        this.permissionRule = b.permissionRule;
        this.executor = b.executor;
        this.completer = b.completer;
    }

    public static Builder builder(String name) {
        return new Builder(name);
    }

    public String name() { return name; }
    public List<String> aliases() { return aliases; }
    public String usage() { return usage; }
    public int requiredOpLevel() { return requiredOpLevel; }
    public String permissionRule() { return permissionRule; }
    public Executor executor() { return executor; }
    public Completer completer() { return completer; }

    public static final class Builder {
        private final String name;
        private final List<String> aliases = new ArrayList<>();
        private String usage;
        private int requiredOpLevel = 0;
        private String permissionRule;
        private Executor executor;
        private Completer completer = ctx -> Collections.emptyList();

        private static void validateToken(String name) {
            if (name == null || name.trim().isEmpty() || name.chars().anyMatch(Character::isWhitespace)) {
                throw new IllegalArgumentException("Invalid command name: '" + name + "'");
            }
        }

        private Builder(String name) {
            validateToken(name);
            this.name = name;
            this.usage = "/" + this.name;
        }

        public Builder aliases(String... aliases) {
            if (aliases != null) {
                for (String alias : aliases) validateToken(alias);
                this.aliases.addAll(Arrays.asList(aliases));
            }
            return this;
        }

        public Builder usage(String usage) {
            this.usage = Objects.requireNonNull(usage, "usage");
            return this;
        }

        public Builder requiredOpLevel(int level) {
            if (level < 0 || level > 4) {
                throw new IllegalArgumentException("OP level must be 0..4");
            }
            this.requiredOpLevel = level;
            return this;
        }

        public Builder permissionRule(String ruleName) {
            this.permissionRule = ruleName;
            return this;
        }

        public Builder executor(Executor executor) {
            this.executor = Objects.requireNonNull(executor, "executor");
            return this;
        }

        public Builder completer(Completer completer) {
            this.completer = Objects.requireNonNull(completer, "completer");
            return this;
        }

        public CommandSpec build() {
            if (executor == null) {
                throw new IllegalArgumentException("Command '" + name + "' requires an executor");
            }
            return new CommandSpec(this);
        }
    }
}
