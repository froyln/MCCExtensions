package dev.mccextensions.agent;

import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertNull;

public class OptionalPatchTest {
    @Test
    public void optionalFailuresKeepOriginalBytesAndPassStrictStartupAudit() {
        TransformAudit audit = new TransformAudit();
        ClassPatch patch = new ClassPatch() {
            @Override public String targetInternalName() { return "fixture/Optional"; }
            @Override public boolean required() { return false; }
            @Override public List<String> expectedHookIds() { return Collections.singletonList("optional"); }
            @Override public byte[] transform(byte[] orig, ClassLoader loader, PatchContext ctx) {
                if (orig[0] == 0) throw new IllegalStateException("unsupported class");
                if (orig[0] == 1) {
                    ctx.recordHookHit("optional");
                    ctx.fail("optional", "unsupported method");
                }
                return orig;
            }
        };
        AdapterClassFileTransformer transformer = new AdapterClassFileTransformer(
                Collections.singletonList(patch), audit, true, false);
        for (byte mode : new byte[]{2, 0, 1}) {
            assertNull(transformer.transform(null, patch.targetInternalName(), null, null, new byte[]{mode}));
            audit.assertAllRequiredApplied(true);
        }
    }
}
