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

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.BLOCK_POS;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_RULE_CATEGORY;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.COMMAND_BASE;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.COMMAND_CARPET;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.ICOMMAND_SENDER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.MINECRAFT_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

public final class CommandCarpetPatch implements ClassPatch {
    private final Path serverJar;

    public CommandCarpetPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return COMMAND_CARPET; }
    @Override public boolean required() { return false; }
    @Override public List<String> expectedHookIds() { return Collections.singletonList("CommandCarpet.tabCompleteCategories"); }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        String tabDesc = "(L" + MINECRAFT_SERVER + ";L" + ICOMMAND_SENDER + ";[Ljava/lang/String;L" + BLOCK_POS + ";)Ljava/util/List;";
        for (MethodNode mn : cn.methods) {
            if ("a".equals(mn.name) && tabDesc.equals(mn.desc)) {
                boolean sawRuleCategoryValues = false;
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof MethodInsnNode) {
                        MethodInsnNode mi = (MethodInsnNode) insn;
                        if (CARPET_RULE_CATEGORY.equals(mi.owner) && "values".equals(mi.name)) {
                            sawRuleCategoryValues = true;
                        } else if (sawRuleCategoryValues && (COMMAND_CARPET.equals(mi.owner) || COMMAND_BASE.equals(mi.owner))
                                && "a".equals(mi.name) && "([Ljava/lang/String;[Ljava/lang/String;)Ljava/util/List;".equals(mi.desc)) {
                            mn.instructions.insertBefore(mi, new MethodInsnNode(
                                    Opcodes.INVOKESTATIC, RUNTIME_BRIDGE,
                                    "appendExtensionCategoryTags", "([Ljava/lang/String;)[Ljava/lang/String;", false));
                            ctx.recordHookHit("CommandCarpet.tabCompleteCategories");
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
