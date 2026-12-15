package dev.mccextensions.runtime;

import dev.mccextensions.api.RuleSnapshot;
import dev.mccextensions.api.event.Subscription;
import dev.mccextensions.api.rule.RuleCategoryTag;
import dev.mccextensions.api.rule.RuleChangeContext;
import dev.mccextensions.api.rule.RuleChangeListener;
import dev.mccextensions.api.rule.RuleDefinition;
import dev.mccextensions.api.rule.RuleHandle;
import dev.mccextensions.api.rule.ValidationResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

public final class ExtensionRuleRegistry {
    private final Map<String, RegisteredRule<?>> rules = new ConcurrentHashMap<>();
    private final Set<String> suppressedBuiltInRules = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private volatile Predicate<String> builtInRuleChecker = name -> false;
    private volatile BiConsumer<String, String> clientNotifier = (name, val) -> {};
    private volatile boolean globalClientSync = true;

    public void setBuiltInRuleChecker(Predicate<String> checker) {
        this.builtInRuleChecker = checker == null ? (n -> false) : checker;
    }

    public void setClientNotifier(BiConsumer<String, String> notifier) {
        this.clientNotifier = notifier == null ? ((n, v) -> {}) : notifier;
    }

    public void setGlobalClientSync(boolean enabled) {
        this.globalClientSync = enabled;
    }

    public void suppressBuiltIn(String... ruleNames) {
        if (ruleNames == null) return;
        for (String name : ruleNames) {
            if (name != null) {
                suppressedBuiltInRules.add(name.toLowerCase(Locale.ENGLISH));
            }
        }
    }

    public boolean isBuiltInSuppressed(String ruleName) {
        return ruleName != null && suppressedBuiltInRules.contains(ruleName.toLowerCase(Locale.ENGLISH));
    }

    public <T> RuleHandle<T> register(String ownerExtensionId, RuleDefinition<T> definition) {
        String key = definition.name().toLowerCase(Locale.ENGLISH);
        if (builtInRuleChecker.test(key) && !isBuiltInSuppressed(key)) {
            throw new IllegalStateException("Extension rule '" + definition.name() + "' collides with built-in Carpet rule");
        }
        RegisteredRule<T> entry = new RegisteredRule<>(ownerExtensionId, definition);
        if (rules.putIfAbsent(key, entry) != null) {
            throw new IllegalStateException("Duplicate extension rule '" + definition.name() + "'");
        }
        return entry;
    }

    public void unregister(String ruleName) {
        if (ruleName != null) {
            rules.remove(ruleName.toLowerCase(Locale.ENGLISH));
        }
    }

    public boolean hasExtensionRule(String ruleName) {
        return ruleName != null && rules.containsKey(ruleName.toLowerCase(Locale.ENGLISH));
    }

    public String get(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        return r == null ? null : r.getAsString();
    }

    private static boolean isLockedCommand(RuleDefinition<?> definition, boolean locked) {
        return locked && (definition.isCommandPermission()
                || (definition.type() == Boolean.class && definition.name().regionMatches(true, 0, "command", 0, 7)));
    }

    public String getDefault(String ruleName, boolean carpetLocked) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        if (r == null) return null;
        if (isLockedCommand(r.def, carpetLocked)) {
            return "false";
        }
        return r.getDefaultAsString();
    }

    public String getDescription(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        return r == null ? null : r.def.description();
    }

    public String[] getExtraInfo(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        return r == null ? null : r.def.extraInfo().toArray(new String[0]);
    }

    public String[] getOptions(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        return r == null ? null : r.def.options().toArray(new String[0]);
    }

    public String getActualName(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        return r == null ? null : r.def.name();
    }

    public Boolean isDouble(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        return r == null ? null : (r.def.type() == Double.class);
    }

    public String[] getCategoryNames(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        if (r == null) return null;
        List<RuleCategoryTag> cats = r.def.categories();
        String[] out = new String[cats.size()];
        for (int i = 0; i < cats.size(); i++) {
            out[i] = cats.get(i).name();
        }
        return out;
    }

    public Set<String> allCustomTags() {
        Set<String> tags = new LinkedHashSet<>();
        if (!rules.isEmpty()) {
            tags.add("extensions");
        }
        for (RegisteredRule<?> r : rules.values()) {
            tags.addAll(r.def.customTags());
        }
        return tags;
    }

    public boolean shouldSyncToClient(String ruleName) {
        RegisteredRule<?> r = rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        return r != null && globalClientSync && r.def.syncToCarpetClient();
    }

    public boolean set(String ruleName, String rawValue, boolean fromConfig) {
        return set(ruleName, rawValue, fromConfig, null);
    }

    boolean set(String ruleName, String rawValue, boolean fromConfig,
                java.util.function.BiPredicate<String, String> persist) {
        return set(ruleName, rawValue, fromConfig, persist, false);
    }

    @SuppressWarnings("unchecked")
    private boolean set(String ruleName, String rawValue, boolean fromConfig,
                        java.util.function.BiPredicate<String, String> persist, boolean restoreDefault) {
        RegisteredRule<Object> r = (RegisteredRule<Object>) rules.get(ruleName.toLowerCase(Locale.ENGLISH));
        if (r == null) return false;
        Object parsed = RuleDefinition.parseValue(r.def.type(), rawValue);
        if (parsed == null) return false;

        RuleChangeContext ctx = new RuleChangeContext() {
            @Override public String ruleName() { return r.def.name(); }
            @Override public String rawValue() { return rawValue; }
            @Override public boolean fromConfig() { return fromConfig; }
        };

        if (!restoreDefault && r.def.validator() != null) {
            try {
                ValidationResult res = r.def.validator().validate(ctx, parsed);
                if (res == null || !res.isValid()) {
                    return false;
                }
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] Validator threw for rule '" + r.def.name() + "': " + t);
                return false;
            }
        }

        if (persist != null && !persist.test(r.def.name(), RuleDefinition.formatValue(parsed))) return false;
        Object old = r.value;
        r.value = parsed;
        for (RuleChangeListener<Object> l : r.listeners) {
            try {
                l.onChanged(ctx, old, parsed);
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] Change listener threw for rule '" + r.def.name() + "': " + t);
            }
        }
        if (!fromConfig && globalClientSync && r.def.syncToCarpetClient()) {
            try {
                clientNotifier.accept(r.def.name(), r.getAsString());
            } catch (RuntimeException failure) {
                System.err.println("[MCCExtensions] Client sync failed for rule '" + r.def.name() + "': " + failure);
            }
        }
        return true;
    }

    public List<String> findNonDefault(boolean carpetLocked) {
        List<String> out = new ArrayList<>();
        for (RegisteredRule<?> r : rules.values()) {
            if (!r.getAsString().equals(getDefault(r.def.name(), carpetLocked))) {
                out.add(r.def.name());
            }
        }
        Collections.sort(out);
        return out;
    }

    public List<String> findAll(String filter) {
        String f = filter == null ? null : filter.toLowerCase(Locale.ENGLISH);
        List<String> out = new ArrayList<>();
        for (RegisteredRule<?> r : rules.values()) {
            if (matchesFilter(r, f)) {
                out.add(r.def.name());
            }
        }
        Collections.sort(out);
        return out;
    }

    private static boolean matchesFilter(RegisteredRule<?> r, String filter) {
        if (filter == null) return true;
        if ("extensions".equals(filter)) return true;
        if (r.def.name().toLowerCase(Locale.ENGLISH).contains(filter)) return true;
        for (RuleCategoryTag c : r.def.categories()) {
            if (c.name().equalsIgnoreCase(filter)) return true;
        }
        for (String t : r.def.customTags()) {
            if (t.equalsIgnoreCase(filter)) return true;
        }
        return false;
    }

    void applySavedRules(LosslessCarpetConfStore.ParsedConf conf) {
        if (conf.isLocked()) {
            for (RegisteredRule<?> rule : rules.values()) {
                if (isLockedCommand(rule.def, true)) set(rule.def.name(), "false", true, null, true);
            }
        }
        conf.activeEntries(name -> {
            RegisteredRule<?> rule = rules.get(name.toLowerCase(Locale.ENGLISH));
            return rule != null && !isLockedCommand(rule.def, conf.isLocked());
        }).forEach((name, value) -> set(name, value, true));
    }

    public void resetToVanilla(boolean carpetLocked) {
        for (RegisteredRule<?> r : rules.values()) {
            if (isLockedCommand(r.def, carpetLocked)) {
                set(r.def.name(), "false", false, null, true);
            } else {
                set(r.def.name(), r.getDefaultAsString(), false, null, true);
            }
        }
    }

    private void applyPreset(String name, String value) {
        if (!set(name, value, false)) {
            System.err.println("[MCCExtensions] Rule rejected preset for " + name);
        }
    }

    public void resetToBugFixes(boolean carpetLocked) {
        resetToVanilla(carpetLocked);
        for (RegisteredRule<?> r : rules.values()) {
            if (r.def.bugFixDefault() != null && !(isLockedCommand(r.def, carpetLocked))) {
                applyPreset(r.def.name(), r.def.bugFixDefault());
            }
        }
    }

    public void resetToCreative(boolean carpetLocked) {
        resetToBugFixes(carpetLocked);
        for (RegisteredRule<?> r : rules.values()) {
            if (r.def.creativeDefault() != null && !(isLockedCommand(r.def, carpetLocked))) {
                applyPreset(r.def.name(), r.def.creativeDefault());
            }
        }
    }

    public void resetToSurvival(boolean carpetLocked) {
        resetToBugFixes(carpetLocked);
        for (RegisteredRule<?> r : rules.values()) {
            if (r.def.survivalDefault() != null && !(isLockedCommand(r.def, carpetLocked))) {
                applyPreset(r.def.name(), r.def.survivalDefault());
            }
        }
    }

    public RuleSnapshot snapshot() {
        Map<String, String> snap = new java.util.TreeMap<>(java.util.Comparator.comparing(key -> key.toLowerCase(Locale.ENGLISH)));
        for (RegisteredRule<?> r : rules.values()) {
            snap.put(r.def.name(), r.getAsString());
        }
        return new RuleSnapshot() {
            @Override public String get(String ruleName) {
                String v = snap.get(ruleName);
                return v == null ? "false" : v;
            }
            @Override public Map<String, String> allValues() {
                return Collections.unmodifiableMap(snap);
            }
        };
    }

    private static final class RegisteredRule<T> implements RuleHandle<T> {
        final String ownerId;
        final RuleDefinition<T> def;
        volatile T value;
        final List<RuleChangeListener<T>> listeners = new CopyOnWriteArrayList<>();

        RegisteredRule(String ownerId, RuleDefinition<T> def) {
            this.ownerId = ownerId;
            this.def = def;
            this.value = def.defaultValue();
        }

        @Override public String name() { return def.name(); }
        @Override public Class<T> type() { return def.type(); }
        @Override public T get() { return value; }
        @Override public String getAsString() { return RuleDefinition.formatValue(value); }
        @Override public T getDefault() { return def.defaultValue(); }
        @Override public String getDefaultAsString() { return RuleDefinition.formatValue(def.defaultValue()); }
        @Override public boolean isDefault() { return get().equals(getDefault()); }
        @Override public Subscription onChange(RuleChangeListener<T> listener) {
            RuleChangeListener<T> registration = listener::onChanged;
            listeners.add(registration);
            return () -> listeners.remove(registration);
        }
    }
}
