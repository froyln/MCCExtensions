package dev.mccextensions.adapter.kisde1122.patches;

import dev.mccextensions.adapter.kisde1122.JarInspectingClassWriter;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_CLIENT_MSG_HANDLER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_SETTINGS;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.ENTITY_PLAYER_MP;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

public final class CarpetClientMessageHandlerPatch implements ClassPatch {
    private final Path serverJar;

    public CarpetClientMessageHandlerPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return CARPET_CLIENT_MSG_HANDLER; }
    @Override public boolean required() { return false; }
    @Override public List<String> expectedHookIds() { return Collections.singletonList("CarpetClientMessageHandler.sendAllGUIOptions"); }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if ("sendAllGUIOptions".equals(mn.name) && ("(L" + ENTITY_PLAYER_MP + ";)V").equals(mn.desc)) {
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof MethodInsnNode) {
                        MethodInsnNode mi = (MethodInsnNode) insn;
                        if (CARPET_SETTINGS.equals(mi.owner) && "findAll".equals(mi.name)) {
                            mn.instructions.insert(mi, new MethodInsnNode(
                                    Opcodes.INVOKESTATIC, RUNTIME_BRIDGE,
                                    "filterClientSyncRules", "([Ljava/lang/String;)[Ljava/lang/String;", false));
                            ctx.recordHookHit("CarpetClientMessageHandler.sendAllGUIOptions");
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
