package dev.mccextensions.adapter.kisde1122.patches;

import dev.mccextensions.adapter.kisde1122.JarInspectingClassWriter;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.ITEXT_COMPONENT;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.PLAYER_LIST;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

public final class PlayerListPatch implements ClassPatch {
    private final Path serverJar;

    public PlayerListPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return PLAYER_LIST; }
    @Override public boolean required() { return false; }
    @Override public List<String> expectedHookIds() { return Collections.singletonList("PlayerList.sendMessage"); }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if ("a".equals(mn.name) && ("(L" + ITEXT_COMPONENT + ";Z)V").equals(mn.desc)) {
                InsnList il = new InsnList();
                il.add(new VarInsnNode(Opcodes.ALOAD, 1));
                il.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, ITEXT_COMPONENT, "c", "()Ljava/lang/String;", true));
                il.add(new VarInsnNode(Opcodes.ILOAD, 2));
                il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onServerBroadcast", "(Ljava/lang/String;Z)V", false));
                mn.instructions.insert(il);
                ctx.recordHookHit("PlayerList.sendMessage");
            }
        }

        ClassWriter cw = new JarInspectingClassWriter(cr, ClassWriter.COMPUTE_FRAMES, serverJar, loader);
        cn.accept(cw);
        return cw.toByteArray();
    }
}
