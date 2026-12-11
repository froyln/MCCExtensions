package dev.mccextensions.adapter.kisde1122.patches;

import dev.mccextensions.adapter.kisde1122.JarInspectingClassWriter;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.DEDICATED_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

/**
 * Patches DedicatedServer (nz):
 *  - systemExitNow() (B()V): exits with RuntimeBridge.resolveExitCode() instead of hardcoded 0.
 *  - init() (j()Z): records exit code 1 if init() returns false (e.g. unaccepted EULA or port bind failure).
 */
public final class DedicatedServerPatch implements ClassPatch {
    private final Path serverJar;

    public DedicatedServerPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return DEDICATED_SERVER; }
    @Override public boolean required() { return true; }

    @Override
    public List<String> expectedHookIds() {
        return Arrays.asList("DedicatedServer.systemExitNow", "DedicatedServer.initFailureExit");
    }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if ("B".equals(mn.name) && "()V".equals(mn.desc)) {
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof MethodInsnNode
                            && "java/lang/System".equals(((MethodInsnNode) insn).owner)
                            && "exit".equals(((MethodInsnNode) insn).name)) {
                        AbstractInsnNode prev = insn.getPrevious();
                        if (prev != null && prev.getOpcode() == Opcodes.ICONST_0) {
                            mn.instructions.set(prev, new MethodInsnNode(
                                    Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "resolveExitCode", "()I", false));
                            ctx.recordHookHit("DedicatedServer.systemExitNow");
                            break;
                        }
                    }
                }
            } else if ("j".equals(mn.name) && "()Z".equals(mn.desc)) {
                boolean patchedFalseReturn = false;
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn.getOpcode() == Opcodes.IRETURN) {
                        AbstractInsnNode prev = insn.getPrevious();
                        while (prev != null && prev.getOpcode() < 0) {
                            prev = prev.getPrevious();
                        }
                        if (prev != null && prev.getOpcode() == Opcodes.ICONST_0) {
                            InsnList il = new InsnList();
                            il.add(new InsnNode(Opcodes.ICONST_1));
                            il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "recordFailureExitCode", "(I)V", false));
                            mn.instructions.insertBefore(prev, il);
                            patchedFalseReturn = true;
                        }
                    }
                }
                if (patchedFalseReturn) {
                    ctx.recordHookHit("DedicatedServer.initFailureExit");
                }
            }
        }

        ClassWriter cw = new JarInspectingClassWriter(cr, ClassWriter.COMPUTE_FRAMES, serverJar, loader);
        cn.accept(cw);
        return cw.toByteArray();
    }
}
