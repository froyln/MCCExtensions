package dev.mccextensions.adapter.kisde1122.patches;

import dev.mccextensions.adapter.kisde1122.JarInspectingClassWriter;
import dev.mccextensions.adapter.kisde1122.NotchMappings1122;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.PatchContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_SETTINGS;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.MINECRAFT_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

public final class CarpetServerPatch implements ClassPatch {
    private final Path serverJar;

    public CarpetServerPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return CARPET_SERVER; }
    @Override public boolean required() { return true; }

    @Override
    public List<String> expectedHookIds() {
        return Arrays.asList(
                "CarpetServer.init",
                "CarpetServer.onBeforeApplyCarpetConf",
                "CarpetServer.onAfterApplyCarpetConf",
                "CarpetServer.onServerLoaded",
                "CarpetServer.onLoadAllWorlds",
                "CarpetServer.onWorldsSaved",
                "CarpetServer.tick",
                "CarpetServer.playerConnected",
                "CarpetServer.playerDisconnected"
        );
    }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if ("init".equals(mn.name) && ("(L" + MINECRAFT_SERVER + ";)V").equals(mn.desc)) {
                insertBeforeReturns(mn, () -> {
                    InsnList il = new InsnList();
                    il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onCarpetInit", "(Ljava/lang/Object;)V", false));
                    return il;
                });
                ctx.recordHookHit("CarpetServer.init");
            } else if ("onServerLoaded".equals(mn.name) && ("(L" + MINECRAFT_SERVER + ";)V").equals(mn.desc)) {
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof MethodInsnNode) {
                        MethodInsnNode mi = (MethodInsnNode) insn;
                        if (CARPET_SETTINGS.equals(mi.owner) && "applySettingsFromConf".equals(mi.name)) {
                            InsnList before = new InsnList();
                            before.add(new VarInsnNode(Opcodes.ALOAD, 0));
                            before.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onBeforeApplyCarpetConf", "(Ljava/lang/Object;)V", false));
                            mn.instructions.insertBefore(mi, before);
                            ctx.recordHookHit("CarpetServer.onBeforeApplyCarpetConf");

                            InsnList after = new InsnList();
                            after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onAfterApplyCarpetConf", "()V", false));
                            mn.instructions.insert(mi, after);
                            ctx.recordHookHit("CarpetServer.onAfterApplyCarpetConf");
                            break;
                        }
                    }
                }
                insertBeforeReturns(mn, () -> {
                    InsnList il = new InsnList();
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onServerLoaded", "()V", false));
                    return il;
                });
                ctx.recordHookHit("CarpetServer.onServerLoaded");
            } else if ("onLoadAllWorlds".equals(mn.name) && ("(L" + MINECRAFT_SERVER + ";)V").equals(mn.desc)) {
                insertBeforeReturns(mn, () -> {
                    InsnList il = new InsnList();
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onWorldsLoaded", "()V", false));
                    return il;
                });
                ctx.recordHookHit("CarpetServer.onLoadAllWorlds");
            } else if ("onWorldsSaved".equals(mn.name) && ("(L" + MINECRAFT_SERVER + ";)V").equals(mn.desc)) {
                insertBeforeReturns(mn, () -> {
                    InsnList il = new InsnList();
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onWorldsSaved", "()V", false));
                    return il;
                });
                ctx.recordHookHit("CarpetServer.onWorldsSaved");
            } else if ("tick".equals(mn.name) && ("(L" + MINECRAFT_SERVER + ";)V").equals(mn.desc)) {
                InsnList start = new InsnList();
                start.add(new VarInsnNode(Opcodes.ALOAD, 0));
                start.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, MINECRAFT_SERVER, "aq", "()I", false));
                start.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onTickStart", "(I)V", false));
                mn.instructions.insert(start);

                insertBeforeReturns(mn, () -> {
                    InsnList end = new InsnList();
                    end.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    end.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, MINECRAFT_SERVER, "aq", "()I", false));
                    end.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onTickEnd", "(I)V", false));
                    return end;
                });
                ctx.recordHookHit("CarpetServer.tick");
            } else if ("playerConnected".equals(mn.name) && ("(L" + NotchMappings1122.ENTITY_PLAYER_MP + ";)V").equals(mn.desc)) {
                insertBeforeReturns(mn, () -> {
                    InsnList il = new InsnList();
                    il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, NotchMappings1122.ENTITY, "h_", "()Ljava/lang/String;", false));
                    il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, NotchMappings1122.ENTITY, "bm", "()Ljava/util/UUID;", false));
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onPlayerConnected", "(Ljava/lang/String;Ljava/util/UUID;)V", false));
                    return il;
                });
                ctx.recordHookHit("CarpetServer.playerConnected");
            } else if ("playerDisconnected".equals(mn.name) && ("(L" + NotchMappings1122.ENTITY_PLAYER_MP + ";)V").equals(mn.desc)) {
                insertBeforeReturns(mn, () -> {
                    InsnList il = new InsnList();
                    il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, NotchMappings1122.ENTITY, "h_", "()Ljava/lang/String;", false));
                    il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, NotchMappings1122.ENTITY, "bm", "()Ljava/util/UUID;", false));
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "onPlayerDisconnected", "(Ljava/lang/String;Ljava/util/UUID;)V", false));
                    return il;
                });
                ctx.recordHookHit("CarpetServer.playerDisconnected");
            }
        }

        ClassWriter cw = new JarInspectingClassWriter(cr, ClassWriter.COMPUTE_FRAMES, serverJar, loader);
        cn.accept(cw);
        return cw.toByteArray();
    }

    static void insertBeforeReturns(MethodNode mn, java.util.function.Supplier<InsnList> supplier) {
        for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                mn.instructions.insertBefore(insn, supplier.get());
            }
        }
    }
}
