package dev.mccextensions.adapter.kisde1122.bridge;

import dev.mccextensions.runtime.RuntimeBridge;

import java.lang.reflect.Method;
import java.util.Map;

public final class KisdeCarpetConfHelper {
    private static volatile Method hasRuleMethod;

    private KisdeCarpetConfHelper() {}

    public static Map<String, String> readConf(boolean[] lockedOut) {
        return RuntimeBridge.readConfLossless(lockedOut, KisdeCarpetConfHelper::invokeCarpetHasRule);
    }

    private static boolean invokeCarpetHasRule(String name) {
        try {
            Method m = hasRuleMethod;
            if (m == null) {
                Class<?> cs = Class.forName("carpet.CarpetSettings");
                m = cs.getMethod("hasRule", String.class);
                hasRuleMethod = m;
            }
            return Boolean.TRUE.equals(m.invoke(null, name));
        } catch (Throwable t) {
            return false;
        }
    }
}
