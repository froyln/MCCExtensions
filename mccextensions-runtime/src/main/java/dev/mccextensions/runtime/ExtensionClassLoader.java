package dev.mccextensions.runtime;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Isolated per-extension ClassLoader:
 * - Parent-first for JDK, logging, Gson, and mccextensions-api
 * - Blocked from runtime/agent/adapter internals (and server internals unless explicitly permitted)
 * - Dependency export delegation for declared extension dependencies
 * - Child-first for extension classes and its shaded private dependencies
 */
public final class ExtensionClassLoader extends URLClassLoader {
    private static final List<String> PARENT_FIRST_PREFIXES = Arrays.asList(
            "java.", "javax.", "sun.", "jdk.", "org.slf4j.", "org.apache.logging.log4j.",
            "dev.mccextensions.api.", "com.google.gson."
    );

    private static final List<String> BLOCKED_INTERNAL_PREFIXES = Arrays.asList(
            "dev.mccextensions.runtime.",
            "dev.mccextensions.agent.",
            "dev.mccextensions.adapter.",
            "mccextensions.shaded."
    );

    private final String extensionId;
    private final boolean allowUnsafeServerInternals;
    private final List<Map.Entry<String, ExtensionClassLoader>> dependencyExportLoaders;

    public ExtensionClassLoader(String extensionId, URL jarUrl, ClassLoader parent,
                                boolean allowUnsafeServerInternals,
                                Map<String, ExtensionClassLoader> dependencyExportLoaders) {
        this(extensionId, jarUrl, parent, dependencyExportLoaders == null
                ? Collections.emptyList() : new ArrayList<>(dependencyExportLoaders.entrySet()),
                allowUnsafeServerInternals);
    }

    ExtensionClassLoader(String extensionId, URL jarUrl, ClassLoader parent,
                         List<Map.Entry<String, ExtensionClassLoader>> exports,
                         boolean allowUnsafeServerInternals) {
        super(new URL[]{jarUrl}, parent);
        this.extensionId = extensionId;
        this.allowUnsafeServerInternals = allowUnsafeServerInternals;
        this.dependencyExportLoaders = new ArrayList<>(exports);
        this.dependencyExportLoaders.sort((a, b) -> Integer.compare(b.getKey().length(), a.getKey().length()));
    }

    public String extensionId() {
        return extensionId;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                if (resolve) resolveClass(loaded);
                return loaded;
            }

            for (String blocked : BLOCKED_INTERNAL_PREFIXES) {
                if (name.startsWith(blocked)) {
                    throw new ClassNotFoundException("Extension '" + extensionId
                            + "' is not allowed to access MCCExtensions internal class: " + name);
                }
            }

            if (!allowUnsafeServerInternals && isServerInternalClass(name)) {
                throw new ClassNotFoundException("Extension '" + extensionId
                        + "' cannot access internal server class '" + name
                        + "' without unsafe.server-internals capability");
            }

            for (String parentPrefix : PARENT_FIRST_PREFIXES) {
                if (name.startsWith(parentPrefix)) {
                    return super.loadClass(name, resolve);
                }
            }

            // Child-first for extension's own classes and shaded libraries
            try {
                Class<?> c = findClass(name);
                if (resolve) resolveClass(c);
                return c;
            } catch (ClassNotFoundException ignored) {
                // Check exported packages of dependencies
                for (Map.Entry<String, ExtensionClassLoader> entry : dependencyExportLoaders) {
                    if (name.startsWith(entry.getKey())) {
                        try {
                            return entry.getValue().loadClass(name, resolve);
                        } catch (ClassNotFoundException missing) {
                            // A broader export may still provide this class.
                        }
                    }
                }
                return super.loadClass(name, resolve);
            }
        }
    }

    private static boolean isServerInternalClass(String name) {
        if (name.startsWith("carpet.") || name.startsWith("net.minecraft.")) {
            return true;
        }
        // Root-package Notch-obfuscated classes have no package dot
        return !name.contains(".");
    }
}
