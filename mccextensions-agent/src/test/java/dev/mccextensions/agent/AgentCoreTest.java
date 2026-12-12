package dev.mccextensions.agent;

import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class AgentCoreTest {
    private ClassPatch fixture(String target, boolean required) {
        return new ClassPatch() {
            @Override public String targetInternalName() { return target; }
            @Override public boolean required() { return required; }
            @Override public List<String> expectedHookIds() { return Collections.singletonList("prepare"); }
            @Override public byte[] transform(byte[] orig, ClassLoader loader, PatchContext ctx) {
                if (orig[0] == 1) ctx.recordHookHit("prepare");
                return orig;
            }
        };
    }

    @Test
    public void auditRejectsMissingAdapterStartupPatch() {
        TransformAudit audit = new TransformAudit();
        ClassPatch patch = new ClassPatch() {
            @Override public String targetInternalName() { return "fixture/Startup"; }
            @Override public boolean required() { return true; }
            @Override public boolean requiredAtStartup() { return true; }
            @Override public List<String> expectedHookIds() { return Collections.emptyList(); }
            @Override public byte[] transform(byte[] orig, ClassLoader loader, PatchContext ctx) { return orig; }
        };
        audit.registerPatch(patch);
        try {
            audit.assertAllRequiredApplied(true);
            fail("Expected the missing startup patch to fail the audit");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("fixture/Startup"));
        }
        audit.recordTransformed("fixture/Startup", Collections.emptySet());
        audit.assertAllRequiredApplied(true);
    }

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
        audit.recordTransformed("carpet/CarpetSettings", Collections.emptySet());
        try {
            audit.assertPatchComplete(patch, Collections.emptySet(), true);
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

    @Test
    public void hookHitsNeverLeakAcrossClassesOrInvocations() throws Exception {
        TransformAudit audit = new TransformAudit();
        ClassPatch first = fixture("A", false);
        ClassPatch second = fixture("B", false);
        AdapterClassFileTransformer transformer = new AdapterClassFileTransformer(
                java.util.Arrays.asList(first, second), audit, true, false);
        assertNotNull(transformer.transform(null, "A", null, null, new byte[]{1}));
        assertNull(transformer.transform(null, "B", null, null, new byte[]{0}));
        assertNull(transformer.transform(null, "A", null, null, new byte[]{0}));
    }

    @Test
    public void duplicateTargetsCannotHideRequiredPatches() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new AdapterClassFileTransformer(
                java.util.Arrays.asList(fixture("A", true), fixture("A", false)), new TransformAudit(), true, false));
    }
}
