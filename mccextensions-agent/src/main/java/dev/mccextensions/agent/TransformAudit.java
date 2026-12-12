package dev.mccextensions.agent;

import dev.mccextensions.api.adapter.ClassPatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class TransformAudit {
    private final Map<String, ClassPatch> requiredPatches = new LinkedHashMap<>();
    private final Set<String> transformedClasses = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private final Set<String> hitHooks = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private final List<String> failures = Collections.synchronizedList(new ArrayList<String>());

    public void registerPatch(ClassPatch patch) {
        if (patch.required()) {
            requiredPatches.put(patch.targetInternalName(), patch);
        }
    }

    public void recordTransformed(String internalClassName) {
        transformedClasses.add(internalClassName);
    }

    public void recordHookHit(String hookId) {
        hitHooks.add(hookId);
    }

    public void recordFailure(String hookId, String message) {
        failures.add("[" + hookId + "] " + message);
    }

    public void assertAllRequiredApplied(boolean strict) {
        List<String> problems = new ArrayList<>(failures);
        for (ClassPatch patch : requiredPatches.values()) {
            if (!transformedClasses.contains(patch.targetInternalName())) {
                // Some classes (like CommandCarpet or NetHandlerPlayServer) load lazily on demand;
                // only verify expected hooks for classes that HAVE already been loaded at startup,
                // while checking immediate failure list for any already-loaded class.
                continue;
            }
            for (String hookId : patch.expectedHookIds()) {
                if (!hitHooks.contains(hookId)) {
                    problems.add("Required hook '" + hookId + "' did not match in class " + patch.targetInternalName());
                }
            }
        }
        // Always ensure CarpetServer and CarpetSettings were transformed before applySettingsFromConf
        for (String mustLoadEarly : new String[]{"carpet/CarpetServer", "carpet/CarpetSettings"}) {
            ClassPatch p = requiredPatches.get(mustLoadEarly);
            if (p != null && !transformedClasses.contains(mustLoadEarly)) {
                problems.add("Expected early class " + mustLoadEarly + " was not transformed before onServerLoaded");
            }
        }
        if (!problems.isEmpty() && strict) {
            StringBuilder sb = new StringBuilder("Bytecode transform verification failed:\n");
            for (String pr : problems) {
                sb.append("  - ").append(pr).append('\n');
            }
            throw new IllegalStateException(sb.toString());
        }
    }

    public void assertPatchComplete(ClassPatch patch, boolean strict) {
        List<String> missing = new ArrayList<>();
        for (String hookId : patch.expectedHookIds()) {
            if (!hitHooks.contains(hookId)) {
                missing.add(hookId);
            }
        }
        if (!missing.isEmpty()) {
            String msg = "Missing hooks in " + patch.targetInternalName() + ": " + missing;
            if (!patch.required()) throw new IllegalStateException(msg);
            recordFailure(patch.targetInternalName(), msg);
            if (strict) {
                throw new IllegalStateException(msg);
            }
        }
    }
}
