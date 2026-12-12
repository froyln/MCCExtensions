package dev.mccextensions.agent;

import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class AgentCoreTest {
    @Test
    public void auditDetectsMissingHook() {
        TransformAudit audit = new TransformAudit();
        ClassPatch patch = new ClassPatch() {
            @Override public String targetInternalName() { return "carpet/CarpetSettings"; }
            @Override public boolean required() { return true; }
            @Override public List<String> expectedHookIds() { return Collections.singletonList("CarpetSettings.set"); }
            @Override public byte[] transform(byte[] orig, ClassLoader loader, PatchContext ctx) { return orig; }
        };
        audit.registerPatch(patch);
        audit.recordTransformed("carpet/CarpetSettings");
        try {
            audit.assertPatchComplete(patch, true);
            fail("Expected IllegalStateException when hook was not hit");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("CarpetSettings.set"));
        }
    }

    @Test
    public void attemptedRequiredPatchCannotPassAsLazy() {
        TransformAudit audit = new TransformAudit();
        ClassPatch patch = new ClassPatch() {
            @Override public String targetInternalName() { return "fixture/Lazy"; }
            @Override public boolean required() { return true; }
            @Override public List<String> expectedHookIds() { return Collections.singletonList("lazy"); }
            @Override public byte[] transform(byte[] orig, ClassLoader loader, PatchContext ctx) { return null; }
        };
        AdapterClassFileTransformer transformer = new AdapterClassFileTransformer(
                Collections.singletonList(patch), audit, false, false);
        audit.assertAllRequiredApplied(true);
        transformer.transform(null, patch.targetInternalName(), null, null, new byte[0]);
        assertThrows(IllegalStateException.class, () -> audit.assertAllRequiredApplied(true));
    }
}
