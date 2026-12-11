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
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_COMMANDS;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.COMMAND_HANDLER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.COMMAND_RNG;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

public final class CarpetCommandsPatch implements ClassPatch {
    private final Path serverJar;

    public CarpetCommandsPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return CARPET_COMMANDS; }
    @Override public boolean required() { return true; }
    @Override public List<String> expectedHookIds() { return Collections.singletonList("CarpetCommands.rngGuard"); }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if ("register".equals(mn.name) && ("(L" + COMMAND_HANDLER + ";)V").equals(mn.desc)) {
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn.getOpcode() == Opcodes.NEW && COMMAND_RNG.equals(((TypeInsnNode) insn).desc)) {
                        AbstractInsnNode start = insn.getPrevious(); // aload_0
                        AbstractInsnNode end = insn;
                        while (end != null && end.getOpcode() != Opcodes.POP) {
                            end = end.getNext();
                        }
                        if (start != null && start.getOpcode() == Opcodes.ALOAD && end != null) {
                            LabelNode skip = new LabelNode();
                            InsnList guard = new InsnList();
                            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isBuiltInRngEnabled", "()Z", false));
                            guard.add(new JumpInsnNode(Opcodes.IFEQ, skip));
                            mn.instructions.insertBefore(start, guard);
                            mn.instructions.insert(end, skip);
                            ctx.recordHookHit("CarpetCommands.rngGuard");
                            break;
                        }
                    }
                }
            }
        }

        ClassWriter cw = new JarInspectingClassWriter(cr, ClassWriter.COMPUTE_FRAMES, serverJar, loader);
        cn.accept(cw);
        return cw.toByteArray();
    }
}
