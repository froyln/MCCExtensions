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
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CPACKET_CHAT_MESSAGE;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.ENTITY;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.ENTITY_PLAYER_MP;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.NET_HANDLER_PLAY_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

public final class NetHandlerPlayServerPatch implements ClassPatch {
    private final Path serverJar;

    public NetHandlerPlayServerPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return NET_HANDLER_PLAY_SERVER; }
    @Override public boolean required() { return false; }
    @Override public List<String> expectedHookIds() { return Collections.singletonList("NetHandlerPlayServer.processChatMessage"); }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if ("a".equals(mn.name) && ("(L" + CPACKET_CHAT_MESSAGE + ";)V").equals(mn.desc)) {
                // Anchor on LDC "chat.type.text", then advance to ASTORE_3 (after TextComponentTranslation constructed)
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof LdcInsnNode && "chat.type.text".equals(((LdcInsnNode) insn).cst)) {
                        AbstractInsnNode cursor = insn.getNext();
                        while (cursor != null && cursor.getOpcode() != Opcodes.ASTORE) {
                            cursor = cursor.getNext();
                        }
                        if (cursor != null) {
                            InsnList il = new InsnList();
                            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                            il.add(new FieldInsnNode(Opcodes.GETFIELD, NET_HANDLER_PLAY_SERVER, "b", "L" + ENTITY_PLAYER_MP + ";"));
                            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, ENTITY, "h_", "()Ljava/lang/String;", false));
                            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                            il.add(new FieldInsnNode(Opcodes.GETFIELD, NET_HANDLER_PLAY_SERVER, "b", "L" + ENTITY_PLAYER_MP + ";"));
                            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, ENTITY, "bm", "()Ljava/util/UUID;", false));
                            il.add(new VarInsnNode(Opcodes.ALOAD, 2)); // local var 2 = normalized chat string s
                            il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onPlayerChat",
                                    "(Ljava/lang/String;Ljava/util/UUID;Ljava/lang/String;)V", false));
                            mn.instructions.insert(cursor, il);
                            ctx.recordHookHit("NetHandlerPlayServer.processChatMessage");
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
