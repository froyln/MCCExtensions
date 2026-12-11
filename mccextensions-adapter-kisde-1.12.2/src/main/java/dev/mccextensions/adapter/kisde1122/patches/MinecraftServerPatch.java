package dev.mccextensions.adapter.kisde1122.patches;

import dev.mccextensions.adapter.kisde1122.JarInspectingClassWriter;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.MINECRAFT_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

/**
 * Patches net/minecraft/server/MinecraftServer:
 *  1. Guards stopServer() (u()V) idempotently so vanilla's double stopServer() invocation only shuts down once
 *     and fires RuntimeBridge.onServerStopping() before worlds close.
 *  2. Records non-zero exit code on unhandled crash in run().
 */
public final class MinecraftServerPatch implements ClassPatch {
    private final Path serverJar;

    public MinecraftServerPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return MINECRAFT_SERVER; }
    @Override public boolean required() { return true; }

    @Override
    public List<String> expectedHookIds() {
        return Arrays.asList("MinecraftServer.stopServer", "MinecraftServer.runCrashExit");
    }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        cn.fields.add(new FieldNode(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_VOLATILE,
                "mccextensions$stopped", "Z", null, null));

        for (MethodNode mn : cn.methods) {
            if ("u".equals(mn.name) && "()V".equals(mn.desc)) {
                InsnList guard = new InsnList();
                LabelNode proceed = new LabelNode();
                guard.add(new FieldInsnNode(Opcodes.GETSTATIC, MINECRAFT_SERVER, "mccextensions$stopped", "Z"));
                guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
                guard.add(new InsnNode(Opcodes.RETURN));
                guard.add(proceed);
                guard.add(new InsnNode(Opcodes.ICONST_1));
                guard.add(new FieldInsnNode(Opcodes.PUTSTATIC, MINECRAFT_SERVER, "mccextensions$stopped", "Z"));
                guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onServerStopping", "()V", false));
                mn.instructions.insert(guard);
                ctx.recordHookHit("MinecraftServer.stopServer");
            } else if ("run".equals(mn.name) && "()V".equals(mn.desc)) {
                // Record exit code 1 whenever run() enters the catch (Throwable) crash handler
                for (TryCatchBlockNode tcb : mn.tryCatchBlocks) {
                    if ("java/lang/Throwable".equals(tcb.type)) {
                        InsnList record = new InsnList();
                        record.add(new InsnNode(Opcodes.ICONST_1));
                        record.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "recordFailureExitCode", "(I)V", false));
                        // Skip FrameNode / LineNumberNode / LabelNode between handler label and ASTORE
                        AbstractInsnNode target = tcb.handler.getNext();
                        while (target != null && target.getOpcode() < 0) {
                            target = target.getNext();
                        }
                        if (target != null && target.getOpcode() == Opcodes.ASTORE) {
                            mn.instructions.insert(target, record);
                            ctx.recordHookHit("MinecraftServer.runCrashExit");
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
