package dev.mccextensions.api.adapter;

import java.util.List;

public interface ClassPatch {
    /**
     * JVM internal class name, e.g. "carpet/CarpetSettings" or "nz".
     */
    String targetInternalName();

    boolean required();

    List<String> expectedHookIds();

    /**
     * Transforms class bytes in memory and returns modified bytes.
     * Implementations must use PatchContext to record every expected hook hit.
     */
    byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext context);
}
