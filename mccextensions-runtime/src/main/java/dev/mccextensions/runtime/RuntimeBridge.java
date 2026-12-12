package dev.mccextensions.runtime;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Static bytecode trampoline invoked by ASM-patched server classes.
 * Intentionally uses only JDK types in method signatures so linking this class never triggers
 * premature loading of MinecraftServer, CarpetSettings, or Notch-obfuscated classes.
 */
public final class RuntimeBridge {
    private static final ThreadLocal<String> ACTIVE_BROADCAST_ORIGIN = new ThreadLocal<>();

    private static final ThreadLocal<Boolean> APPLYING_CONFIG = new ThreadLocal<>();

    private RuntimeBridge() {}

    public static void setActiveBroadcastOrigin(String origin) {
        if (origin == null) ACTIVE_BROADCAST_ORIGIN.remove();
        else ACTIVE_BROADCAST_ORIGIN.set(origin);
    }

    public static void onCarpetInit(Object minecraftServer) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onCarpetInit(minecraftServer);
    }

    public static void onBeforeApplyCarpetConf(Object minecraftServer) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onBeforeApplyCarpetConf(minecraftServer);
        APPLYING_CONFIG.set(true);
    }

    public static void onAfterApplyCarpetConf() {
        APPLYING_CONFIG.remove();
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onAfterApplyCarpetConf();
    }

    public static void onServerLoaded() {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onServerLoaded();
    }

    public static void onWorldsLoaded() {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onWorldsLoaded();
    }

    public static void onWorldsSaved() {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onWorldsSaved();
    }

    public static void onTickStart(int tickCounter) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onTickStart(tickCounter);
    }

    public static void onTickEnd(int tickCounter) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onTickEnd(tickCounter);
    }

    public static void onPlayerConnected(String name, UUID uuid) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onPlayerConnected(name, uuid);
    }

    public static void onPlayerDisconnected(String name, UUID uuid) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onPlayerDisconnected(name, uuid);
    }

    public static void onPlayerChat(String name, UUID uuid, String message) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onPlayerChat(name, uuid, message);
    }

    public static void onServerBroadcast(String plainText, boolean isSystem) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onServerBroadcast(plainText, isSystem, ACTIVE_BROADCAST_ORIGIN.get());
    }

    public static void onServerStopping() {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.onServerStopping("stopServer");
    }

    public static void recordFailureExitCode(int code) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.recordExitCode(code);
    }

    public static int resolveExitCode() {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? 0 : rt.recordedExitCode();
    }

    // ===== CarpetSettings Delegation Hooks =====

    public static boolean isRuleSuppressed(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt != null && rt.rules().isBuiltInSuppressed(ruleName) && !rt.rules().hasExtensionRule(ruleName);
    }

    public static boolean hasExtensionRule(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt != null && rt.rules().hasExtensionRule(ruleName);
    }

    public static String getExtensionRule(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? null : rt.rules().get(ruleName);
    }

    public static String getExtensionDefault(String ruleName, boolean locked) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? null : rt.rules().getDefault(ruleName, locked);
    }

    public static String getExtensionDescription(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? null : rt.rules().getDescription(ruleName);
    }

    public static String[] getExtensionExtraInfo(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? null : rt.rules().getExtraInfo(ruleName);
    }

    public static String[] getExtensionOptions(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? null : rt.rules().getOptions(ruleName);
    }

    public static String getExtensionActualName(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? null : rt.rules().getActualName(ruleName);
    }

    public static boolean isExtensionDouble(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null) return false;
        Boolean b = rt.rules().isDouble(ruleName);
        return b != null && b;
    }

    public static String[] getExtensionCategoryNames(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt == null ? null : rt.rules().getCategoryNames(ruleName);
    }

    public static boolean setExtensionRule(String ruleName, String value) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt != null && rt.rules().set(ruleName, value, Boolean.TRUE.equals(APPLYING_CONFIG.get()));
    }

    public static String[] mergeFindAll(String[] builtInResult, String filter) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null) return builtInResult;
        Set<String> merged = new LinkedHashSet<>();
        if (builtInResult != null) {
            for (String r : builtInResult) {
                if (!rt.rules().isBuiltInSuppressed(r)) {
                    merged.add(r);
                }
            }
        }
        merged.addAll(rt.rules().findAll(filter));
        List<String> sorted = new ArrayList<>(merged);
        Collections.sort(sorted);
        return sorted.toArray(new String[0]);
    }

    public static String[] filterClientSyncRules(String[] allRules) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null || allRules == null) return allRules;
        List<String> out = new ArrayList<>(allRules.length);
        for (String r : allRules) {
            if (rt.rules().hasExtensionRule(r)) {
                if (rt.rules().shouldSyncToClient(r)) {
                    out.add(r);
                }
            } else if (!rt.rules().isBuiltInSuppressed(r)) {
                out.add(r);
            }
        }
        return out.toArray(new String[0]);
    }

    public static String[] mergeFindNonDefault(String[] builtInResult, boolean locked) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null) return builtInResult;
        Set<String> merged = new LinkedHashSet<>();
        if (builtInResult != null) {
            for (String r : builtInResult) {
                if (!rt.rules().isBuiltInSuppressed(r)) {
                    merged.add(r);
                }
            }
        }
        merged.addAll(rt.rules().findNonDefault(locked));
        List<String> sorted = new ArrayList<>(merged);
        Collections.sort(sorted);
        return sorted.toArray(new String[0]);
    }

    public static void resetExtensionsToVanilla(boolean locked) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.rules().resetToVanilla(locked);
    }

    public static void resetExtensionsToBugFixes(boolean locked) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.rules().resetToBugFixes(locked);
    }

    public static void resetExtensionsToCreative(boolean locked) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.rules().resetToCreative(locked);
    }

    public static void resetExtensionsToSurvival(boolean locked) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt != null) rt.rules().resetToSurvival(locked);
    }

    public static String[] appendExtensionCategoryTags(String[] baseCategories) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null) return baseCategories;
        Set<String> all = new LinkedHashSet<>();
        if (baseCategories != null) {
            all.addAll(Arrays.asList(baseCategories));
        }
        all.addAll(rt.rules().allCustomTags());
        return all.toArray(new String[0]);
    }

    // ===== Lossless carpet.conf Hooks =====

    public static Map<String, String> readConfLossless(boolean[] lockedOut, java.util.function.Predicate<String> hasRule) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null || rt.bridge() == null) return new LinkedHashMap<>();
        Path confPath = rt.bridge().carpetConfPath();
        try {
            LosslessCarpetConfStore.ParsedConf parsed = rt.confStore().read(confPath);
            if (lockedOut != null && lockedOut.length > 0 && parsed.isLocked()) {
                lockedOut[0] = true;
            }
            Map<String, String> all = parsed.allEntries();
            Map<String, String> active = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : all.entrySet()) {
                if (hasRule.test(e.getKey())) {
                    active.put(e.getKey(), e.getValue());
                } else {
                    System.out.println("[MCCExtensions] Preserving inactive rule '" + e.getKey() + "' in carpet.conf");
                }
            }
            return active;
        } catch (IOException e) {
            System.err.println("[MCCExtensions] Failed reading carpet.conf: " + e);
            return new LinkedHashMap<>();
        }
    }

    public static boolean setExtensionDefault(String name, String value) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        return rt != null && rt.rules().set(name, value, false, RuntimeBridge::writeConfPermarule);
    }

    public static boolean writeConfPermarule(String actualRuleName, String value) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null || rt.bridge() == null) return false;
        try {
            return rt.confStore().setEntry(rt.bridge().carpetConfPath(), actualRuleName, value);
        } catch (IOException e) {
            System.err.println("[MCCExtensions] Failed updating carpet.conf: " + e);
        }
        return false;
    }

    public static boolean removeExtensionDefault(String name) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null) return false;
        ExtensionRuleRegistry rules = rt.rules();
        return rules.set(name, rules.getDefault(name, false), false, (key, value) -> removeConfPermarule(key));
    }

    public static boolean removeConfPermarule(String ruleName) {
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null || rt.bridge() == null) return false;
        try {
            return rt.confStore().removeEntry(rt.bridge().carpetConfPath(), ruleName);
        } catch (IOException e) {
            System.err.println("[MCCExtensions] Failed removing entry from carpet.conf: " + e);
        }
        return false;
    }

    public static String[] findActiveStartupOverrides(boolean locked, String[] allActiveRuleNames) {
        if (locked) return new String[0];
        MCCExtensionsRuntime rt = MCCExtensionsRuntime.get();
        if (rt == null || rt.bridge() == null) return new String[0];
        try {
            LosslessCarpetConfStore.ParsedConf parsed = rt.confStore().read(rt.bridge().carpetConfPath());
            Set<String> confLowerKeys = new LinkedHashSet<>();
            for (String k : parsed.allEntries().keySet()) {
                confLowerKeys.add(k.toLowerCase(Locale.ENGLISH));
            }
            List<String> out = new ArrayList<>();
            if (allActiveRuleNames != null) {
                for (String rule : allActiveRuleNames) {
                    if (confLowerKeys.contains(rule.toLowerCase(Locale.ENGLISH))) {
                        out.add(rule);
                    }
                }
            }
            Collections.sort(out);
            return out.toArray(new String[0]);
        } catch (IOException e) {
            return new String[0];
        }
    }
}
