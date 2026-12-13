package dev.mccextensions.api.rule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class RuleDefinition<T> {
    public static final List<String> COMMAND_PERMISSION_OPTIONS = Collections.unmodifiableList(
            Arrays.asList("true", "false", "ops", "0", "1", "2", "3", "4")
    );

    private final String name;
    private final Class<T> type;
    private final T defaultValue;
    private final String description;
    private final boolean commandPermission;
    private final List<String> extraInfo;
    private final List<RuleCategoryTag> categories;
    private final List<String> customTags;
    private final List<String> options;
    private final RuleValidator<T> validator;
    private final String bugFixDefault;
    private final String creativeDefault;
    private final String survivalDefault;
    private final boolean syncToCarpetClient;

    private RuleDefinition(Builder<T> b) {
        this.name = b.name;
        this.type = b.type;
        this.defaultValue = b.defaultValue;
        this.description = b.description;
        this.commandPermission = b.commandPermission;
        this.extraInfo = Collections.unmodifiableList(new ArrayList<>(b.extraInfo));
        this.categories = Collections.unmodifiableList(new ArrayList<>(b.categories));
        this.customTags = Collections.unmodifiableList(new ArrayList<>(b.customTags));
        this.options = Collections.unmodifiableList(new ArrayList<>(b.options));
        RuleValidator<T> custom = b.validator;
        this.validator = commandPermission ? (ctx, value) -> {
            if (!COMMAND_PERMISSION_OPTIONS.contains(value)) {
                return ValidationResult.reject("Expected one of: " + COMMAND_PERMISSION_OPTIONS);
            }
            return custom == null ? ValidationResult.accept() : custom.validate(ctx, value);
        } : custom;
        this.bugFixDefault = b.bugFixDefault;
        this.creativeDefault = b.creativeDefault;
        this.survivalDefault = b.survivalDefault;
        this.syncToCarpetClient = b.syncToCarpetClient;
    }

    public static <T> Builder<T> builder(String name, Class<T> type, T defaultValue) {
        return new Builder<>(name, type, defaultValue);
    }

    public static Builder<Boolean> bool(String name, boolean defaultValue) {
        return new Builder<>(name, Boolean.class, defaultValue);
    }

    public static Builder<Integer> integer(String name, int defaultValue) {
        return new Builder<>(name, Integer.class, defaultValue);
    }

    public static Builder<Double> decimal(String name, double defaultValue) {
        return new Builder<>(name, Double.class, defaultValue);
    }

    public static Builder<String> string(String name, String defaultValue) {
        return new Builder<>(name, String.class, defaultValue);
    }

    public static <E extends Enum<E>> Builder<E> enumeration(String name, Class<E> enumType, E defaultValue) {
        return new Builder<>(name, enumType, defaultValue);
    }

    public static Builder<String> commandPermission(String name, String defaultLevel) {
        if (!COMMAND_PERMISSION_OPTIONS.contains(defaultLevel)) {
            throw new IllegalArgumentException("Invalid command permission default: " + defaultLevel);
        }
        Builder<String> builder = string(name, defaultLevel);
        builder.commandPermission = true;
        return builder
                .categories(RuleCategoryTag.COMMANDS)
                .options(COMMAND_PERMISSION_OPTIONS.toArray(new String[0]));
    }

    @SuppressWarnings("unchecked")
    public static Object parseValue(Class<?> type, String raw) {
        if (raw == null) return null;
        if (type == Boolean.class) {
            if ("true".equalsIgnoreCase(raw)) return Boolean.TRUE;
            if ("false".equalsIgnoreCase(raw)) return Boolean.FALSE;
            return null;
        }
        if (type == Integer.class) {
            try { return Integer.valueOf(raw); } catch (NumberFormatException e) { return null; }
        }
        if (type == Double.class) {
            try { return Double.valueOf(raw); } catch (NumberFormatException e) { return null; }
        }
        if (type == String.class) return raw;
        if (type.isEnum()) {
            Enum<?> fallback = null;
            for (Enum<?> e : ((Class<? extends Enum<?>>) type).getEnumConstants()) {
                if (e.name().equals(raw)) return e;
                if (fallback == null && e.name().equalsIgnoreCase(raw)) fallback = e;
            }
            return fallback;
        }
        return null;
    }

    public static boolean canPersistName(String name) {
        return canPersistValue(name) && !name.startsWith("#") && !name.startsWith("\uFEFF")
                && name.chars().noneMatch(Character::isWhitespace);
    }

    public static boolean canPersistValue(String value) {
        return value != null && !value.isEmpty() && value.equals(value.trim())
                && value.indexOf('\n') < 0 && value.indexOf('\r') < 0
                && java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(value);
    }

    public static String formatValue(Object value) {
        return value instanceof Enum<?> ? ((Enum<?>) value).name() : String.valueOf(value);
    }

    public String name() { return name; }
    public Class<T> type() { return type; }
    public T defaultValue() { return defaultValue; }
    public boolean isCommandPermission() { return commandPermission; }
    public String description() { return description; }
    public List<String> extraInfo() { return extraInfo; }
    public List<RuleCategoryTag> categories() { return categories; }
    public List<String> customTags() { return customTags; }
    public List<String> options() { return options; }
    public RuleValidator<T> validator() { return validator; }
    public String bugFixDefault() { return bugFixDefault; }
    public String creativeDefault() { return creativeDefault; }
    public String survivalDefault() { return survivalDefault; }
    public boolean syncToCarpetClient() { return syncToCarpetClient; }

    public static final class Builder<T> {
        private final String name;
        private final Class<T> type;
        private final T defaultValue;
        private String description = "";
        private final List<String> extraInfo = new ArrayList<>();
        private final Set<RuleCategoryTag> categories = new LinkedHashSet<>();
        private final Set<String> customTags = new LinkedHashSet<>();
        private final List<String> options = new ArrayList<>();
        private RuleValidator<T> validator;
        private boolean commandPermission;
        private String bugFixDefault;
        private String creativeDefault;
        private String survivalDefault;
        private boolean syncToCarpetClient = true;

        private Builder(String name, Class<T> type, T defaultValue) {
            if (!canPersistName(name)) {
                throw new IllegalArgumentException("Invalid rule name: '" + name + "'");
            }
            if (type == null || defaultValue == null) {
                throw new IllegalArgumentException("Rule '" + name + "' type and defaultValue cannot be null");
            }
            if (type != Boolean.class && type != Integer.class && type != Double.class
                    && type != String.class && !type.isEnum()) {
                throw new IllegalArgumentException("Unsupported Carpet rule type: " + type.getName());
            }
            this.name = name;
            this.type = type;
            this.defaultValue = defaultValue;
        }

        public Builder<T> desc(String description) {
            this.description = Objects.requireNonNull(description, "description");
            return this;
        }

        public Builder<T> extra(String... lines) {
            if (lines != null) {
                this.extraInfo.addAll(Arrays.asList(lines));
            }
            return this;
        }

        public Builder<T> categories(RuleCategoryTag... tags) {
            if (tags != null) {
                for (RuleCategoryTag tag : tags) {
                    if (tag == null) throw new IllegalArgumentException("Null category for rule " + name);
                }
                this.categories.addAll(Arrays.asList(tags));
            }
            return this;
        }

        public Builder<T> tags(String... tags) {
            if (tags != null) {
                for (String t : tags) {
                    if (t != null && !t.trim().isEmpty()) {
                        this.customTags.add(t.trim().toLowerCase(java.util.Locale.ENGLISH));
                    }
                }
            }
            return this;
        }

        public Builder<T> options(String... opts) {
            this.options.clear();
            if (opts != null) {
                if (Arrays.asList(opts).contains(null)) {
                    throw new IllegalArgumentException("Null option for rule " + name);
                }
                this.options.addAll(Arrays.asList(opts));
            }
            return this;
        }

        public Builder<T> options(int... opts) {
            this.options.clear();
            if (opts != null) {
                for (int o : opts) {
                    this.options.add(Integer.toString(o));
                }
            }
            return this;
        }

        public Builder<T> options(double... opts) {
            this.options.clear();
            if (opts != null) {
                for (double o : opts) {
                    this.options.add(Double.toString(o));
                }
            }
            return this;
        }

        public Builder<T> validator(RuleValidator<T> validator) {
            this.validator = validator;
            return this;
        }

        public Builder<T> bugFixDefault(String val) {
            this.bugFixDefault = val;
            return this;
        }

        public Builder<T> creativeDefault(String val) {
            this.creativeDefault = val;
            return this;
        }

        public Builder<T> survivalDefault(String val) {
            this.survivalDefault = val;
            return this;
        }

        public Builder<T> syncToCarpetClient(boolean sync) {
            this.syncToCarpetClient = sync;
            return this;
        }

        @SuppressWarnings("unchecked")
        public RuleDefinition<T> build() {
            if (description == null || description.trim().isEmpty()) {
                throw new IllegalArgumentException("Rule '" + name + "' requires a non-empty description");
            }
            if (categories.isEmpty()) {
                categories.add(RuleCategoryTag.FEATURE);
            }
            if (type == Boolean.class) {
                options.clear();
                options.add("false");
                options.add("true");
            } else if (type.isEnum()) {
                options.clear();
                for (Enum<?> e : ((Class<? extends Enum<?>>) type).getEnumConstants()) {
                    options.add(e.name());
                }
            } else {
                if (options.isEmpty()) {
                    options.add(String.valueOf(defaultValue));
                }
                boolean containsDefault = false;
                for (String opt : options) {
                    if (commandPermission && !COMMAND_PERMISSION_OPTIONS.contains(opt)) {
                        throw new IllegalArgumentException("Invalid permission option for rule " + name + ": " + opt);
                    }
                    Object parsed;
                    if (type == Integer.class) {
                        parsed = Integer.valueOf(opt);
                    } else if (type == Double.class) {
                        parsed = Double.valueOf(opt);
                    } else {
                        parsed = opt;
                    }
                    if (parsed.equals(defaultValue)) {
                        containsDefault = true;
                    }
                }
                if (!containsDefault) {
                    throw new IllegalArgumentException(
                            "Default value '" + defaultValue + "' for rule '" + name + "' must be included in options (required by Carpet Client)");
                }
            }
            for (String preset : new String[]{bugFixDefault, creativeDefault, survivalDefault}) {
                if (preset != null && (parseValue(type, preset) == null
                        || (commandPermission && !COMMAND_PERMISSION_OPTIONS.contains(preset)))) {
                    throw new IllegalArgumentException("Invalid preset '" + preset + "' for rule " + name);
                }
            }
            return new RuleDefinition<>(this);
        }
    }
}
