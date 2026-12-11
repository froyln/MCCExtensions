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
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.LOGGER_REGISTRY;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.MINECRAFT_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

public final class LoggerRegistryPatch implements ClassPatch {
    private final Path serverJar;

    public LoggerRegistryPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return LOGGER_REGISTRY; }
    @Override public boolean required() { return true; }
    @Override public List<String> expectedHookIds() { return Collections.singletonList("LoggerRegistry.rngGuard"); }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if ("initLoggers".equals(mn.name) && ("(L" + MINECRAFT_SERVER + ";)V").equals(mn.desc)) {
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof LdcInsnNode && "rng".equals(((LdcInsnNode) insn).cst)) {
                        AbstractInsnNode end = insn.getNext();
                        while (end != null) {
                            if (end instanceof MethodInsnNode
                                    && LOGGER_REGISTRY.equals(((MethodInsnNode) end).owner)
                                    && "registerLogger".equals(((MethodInsnNode) end).name)) {
                                break;
                            }
                            end = end.getNext();
                        }
                        if (end != null) {
                            LabelNode skip = new LabelNode();
                            InsnList guard = new InsnList();
                            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isBuiltInRngEnabled", "()Z", false));
                            guard.add(new JumpInsnNode(Opcodes.IFEQ, skip));
                            mn.instructions.insertBefore(insn, guard);
                            mn.instructions.insert(end, skip);
                            ctx.recordHookHit("LoggerRegistry.rngGuard");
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
