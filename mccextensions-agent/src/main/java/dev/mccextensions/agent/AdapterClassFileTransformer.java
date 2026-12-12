package dev.mccextensions.agent;

import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class AdapterClassFileTransformer implements ClassFileTransformer {
    private final Map<String, ClassPatch> patchesByInternalName = new HashMap<>();
    private final TransformAudit audit;
    private final boolean strict;
    private final boolean verifyBytecode;

    public AdapterClassFileTransformer(List<ClassPatch> patches, TransformAudit audit,
                                       boolean strict, boolean verifyBytecode) {
        this.audit = audit;
        this.strict = strict;
        this.verifyBytecode = verifyBytecode;
        for (ClassPatch patch : patches) {
            if (patchesByInternalName.putIfAbsent(patch.targetInternalName(), patch) != null) {
                throw new IllegalArgumentException("Duplicate patch target: " + patch.targetInternalName());
            }
            audit.registerPatch(patch);
        }
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (className == null) {
            return null;
        }
        ClassPatch patch = patchesByInternalName.get(className);
        if (patch == null) {
            return null;
        }

        java.util.Set<String> hits = new java.util.HashSet<>();
        PatchContext ctx = new PatchContext() {
            @Override
            public void recordHookHit(String hookId) {
                hits.add(hookId);
            }

            @Override
            public void fail(String hookId, String message) {
                if (strict || !patch.required()) {
                    throw new IllegalStateException("Patch failure [" + hookId + "]: " + message);
                }
                audit.recordFailure(hookId, message);
            }

            @Override
            public boolean verifyBytecode() {
                return verifyBytecode;
            }
        };

        try {
            byte[] transformed = patch.transform(classfileBuffer, loader, ctx);
            if (transformed == null) {
                if (patch.required()) ctx.fail(className, "Required patch returned no class bytes");
                return null;
            }
            audit.assertPatchComplete(patch, hits, strict);
            if (verifyBytecode) {
                verifyClassBytes(className, transformed, loader);
            }
            audit.recordTransformed(className, hits);
            return transformed;
        } catch (Throwable t) {
            if (!patch.required()) {
                System.err.println("[MCCExtensions] Skipping optional patch for " + className + ": " + t);
                return null;
            }
            audit.recordFailure(className, "Transform threw: " + t.getMessage());
            System.err.println("[MCCExtensions] FATAL: Failed transforming " + className + ": " + t.getMessage());
            t.printStackTrace(System.err);
            if (strict) {
                System.exit(3);
            }
            return null;
        }
    }

    private static void verifyClassBytes(String className, byte[] bytes, ClassLoader loader) {
        ClassReader cr = new ClassReader(bytes);
        // 1. Structural CheckClassAdapter pass (validates opcodes, descriptors, frames, labels without Class.forName)
        cr.accept(new CheckClassAdapter(null, true), 0);
        // 2. BasicVerifier dataflow pass (validates stack/local types without loading sibling server classes)
        org.objectweb.asm.tree.ClassNode cn = new org.objectweb.asm.tree.ClassNode();
        cr.accept(cn, 0);
        org.objectweb.asm.tree.analysis.Analyzer<org.objectweb.asm.tree.analysis.BasicValue> analyzer =
                new org.objectweb.asm.tree.analysis.Analyzer<>(new org.objectweb.asm.tree.analysis.BasicVerifier());
        for (org.objectweb.asm.tree.MethodNode mn : cn.methods) {
            try {
                analyzer.analyze(cn.name, mn);
            } catch (org.objectweb.asm.tree.analysis.AnalyzerException e) {
                throw new IllegalStateException("ASM BasicVerifier error in " + className + "." + mn.name + mn.desc + ": " + e.getMessage(), e);
            }
        }
    }
}
