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
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_RULE_CATEGORY;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.CARPET_SETTINGS;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.MINECRAFT_SERVER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.RUNTIME_BRIDGE;

/**
 * Patches carpet/CarpetSettings so extension rules participate natively in /carpet, tab completion,
 * presets, client sync, and lossless carpet.conf persistence, while honoring built-in rule suppression.
 */
public final class CarpetSettingsPatch implements ClassPatch {
    private final Path serverJar;

    public CarpetSettingsPatch(Path serverJar) {
        this.serverJar = serverJar;
    }

    @Override public String targetInternalName() { return CARPET_SETTINGS; }
    @Override public boolean required() { return true; }

    @Override
    public List<String> expectedHookIds() {
        return Arrays.asList(
                "CarpetSettings.hasRule",
                "CarpetSettings.get",
                "CarpetSettings.getDefault",
                "CarpetSettings.getDescription",
                "CarpetSettings.getExtraInfo",
                "CarpetSettings.getOptions",
                "CarpetSettings.getActualName",
                "CarpetSettings.isDouble",
                "CarpetSettings.getCategories",
                "CarpetSettings.set",
                "CarpetSettings.findAll",
                "CarpetSettings.findNonDefault",
                "CarpetSettings.resetToVanilla",
                "CarpetSettings.resetToBugFixes",
                "CarpetSettings.resetToCreative",
                "CarpetSettings.resetToSurvival",
                "CarpetSettings.readConf",
                "CarpetSettings.addOrSetPermarule",
                "CarpetSettings.removePermarule",
                "CarpetSettings.findStartupOverrides"
        );
    }

    @Override
    public byte[] transform(byte[] originalBytes, ClassLoader loader, PatchContext ctx) {
        ClassReader cr = new ClassReader(originalBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        // Inject small static helper to map String[] category names to RuleCategory[]
        cn.methods.add(createCategoryMapperHelper());
        // Inject small static helper implementing Predicate<String> for readConfLossless
        cn.methods.add(createReadConfBridgeMethod());

        for (MethodNode mn : cn.methods) {
            switch (mn.name) {
                case "hasRule":
                    if ("(Ljava/lang/String;)Z".equals(mn.desc)) {
                        patchHasRule(mn);
                        ctx.recordHookHit("CarpetSettings.hasRule");
                    }
                    break;
                case "get":
                    if ("(Ljava/lang/String;)Ljava/lang/String;".equals(mn.desc)) {
                        patchStringGetterWithSuppression(mn, "getExtensionRule", "false");
                        ctx.recordHookHit("CarpetSettings.get");
                    }
                    break;
                case "getDefault":
                    if ("(Ljava/lang/String;)Ljava/lang/String;".equals(mn.desc)) {
                        patchGetDefault(mn);
                        ctx.recordHookHit("CarpetSettings.getDefault");
                    }
                    break;
                case "getDescription":
                    if ("(Ljava/lang/String;)Ljava/lang/String;".equals(mn.desc)) {
                        patchStringGetter(mn, "getExtensionDescription");
                        ctx.recordHookHit("CarpetSettings.getDescription");
                    }
                    break;
                case "getExtraInfo":
                    if ("(Ljava/lang/String;)[Ljava/lang/String;".equals(mn.desc)) {
                        patchStringArrayGetter(mn, "getExtensionExtraInfo");
                        ctx.recordHookHit("CarpetSettings.getExtraInfo");
                    }
                    break;
                case "getOptions":
                    if ("(Ljava/lang/String;)[Ljava/lang/String;".equals(mn.desc)) {
                        patchStringArrayGetter(mn, "getExtensionOptions");
                        ctx.recordHookHit("CarpetSettings.getOptions");
                    }
                    break;
                case "getActualName":
                    if ("(Ljava/lang/String;)Ljava/lang/String;".equals(mn.desc)) {
                        patchStringGetter(mn, "getExtensionActualName");
                        ctx.recordHookHit("CarpetSettings.getActualName");
                    }
                    break;
                case "isDouble":
                    if ("(Ljava/lang/String;)Z".equals(mn.desc)) {
                        patchIsDouble(mn);
                        ctx.recordHookHit("CarpetSettings.isDouble");
                    }
                    break;
                case "getCategories":
                    if (("(Ljava/lang/String;)[L" + CARPET_RULE_CATEGORY + ";").equals(mn.desc)) {
                        patchGetCategories(mn);
                        ctx.recordHookHit("CarpetSettings.getCategories");
                    }
                    break;
                case "set":
                    if ("(Ljava/lang/String;Ljava/lang/String;)Z".equals(mn.desc)) {
                        patchSet(mn);
                        ctx.recordHookHit("CarpetSettings.set");
                    }
                    break;
                case "findAll":
                    if ("(Ljava/lang/String;)[Ljava/lang/String;".equals(mn.desc)) {
                        patchFindAll(mn);
                        ctx.recordHookHit("CarpetSettings.findAll");
                    }
                    break;
                case "findNonDefault":
                    if ("()[Ljava/lang/String;".equals(mn.desc)) {
                        patchFindNonDefault(mn);
                        ctx.recordHookHit("CarpetSettings.findNonDefault");
                    }
                    break;
                case "resetToVanilla":
                    if ("()V".equals(mn.desc)) {
                        patchReset(mn, "resetExtensionsToVanilla");
                        ctx.recordHookHit("CarpetSettings.resetToVanilla");
                    }
                    break;
                case "resetToBugFixes":
                    if ("()V".equals(mn.desc)) {
                        patchReset(mn, "resetExtensionsToBugFixes");
                        ctx.recordHookHit("CarpetSettings.resetToBugFixes");
                    }
                    break;
                case "resetToCreative":
                    if ("()V".equals(mn.desc)) {
                        patchReset(mn, "resetExtensionsToCreative");
                        ctx.recordHookHit("CarpetSettings.resetToCreative");
                    }
                    break;
                case "resetToSurvival":
                    if ("()V".equals(mn.desc)) {
                        patchReset(mn, "resetExtensionsToSurvival");
                        ctx.recordHookHit("CarpetSettings.resetToSurvival");
                    }
                    break;
                case "readConf":
                    if (("(L" + MINECRAFT_SERVER + ";)Ljava/util/Map;").equals(mn.desc)) {
                        replaceReadConf(mn);
                        ctx.recordHookHit("CarpetSettings.readConf");
                    }
                    break;
                case "addOrSetPermarule":
                    if (("(L" + MINECRAFT_SERVER + ";Ljava/lang/String;Ljava/lang/String;)Z").equals(mn.desc)) {
                        replaceAddOrSetPermarule(mn);
                        ctx.recordHookHit("CarpetSettings.addOrSetPermarule");
                    }
                    break;
                case "removePermarule":
                    if (("(L" + MINECRAFT_SERVER + ";Ljava/lang/String;)Z").equals(mn.desc)) {
                        replaceRemovePermarule(mn);
                        ctx.recordHookHit("CarpetSettings.removePermarule");
                    }
                    break;
                case "findStartupOverrides":
                    if (("(L" + MINECRAFT_SERVER + ";)[Ljava/lang/String;").equals(mn.desc)) {
                        replaceFindStartupOverrides(mn);
                        ctx.recordHookHit("CarpetSettings.findStartupOverrides");
                    }
                    break;
                default:
                    break;
            }
        }

        // Also zero out suppressed built-in RNG rule defaults in <clinit> when disabled/delegated
        for (MethodNode mn : cn.methods) {
            if ("<clinit>".equals(mn.name)) {
                CarpetServerPatch.insertBeforeReturns(mn, () -> {
                    InsnList il = new InsnList();
                    LabelNode skip = new LabelNode();
                    il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isBuiltInRngEnabled", "()Z", false));
                    il.add(new JumpInsnNode(Opcodes.IFNE, skip));
                    il.add(new InsnNode(Opcodes.ICONST_0));
                    il.add(new FieldInsnNode(Opcodes.PUTSTATIC, CARPET_SETTINGS, "commandRNG", "Z"));
                    il.add(new InsnNode(Opcodes.ICONST_0));
                    il.add(new FieldInsnNode(Opcodes.PUTSTATIC, CARPET_SETTINGS, "netherRNG", "Z"));
                    il.add(new InsnNode(Opcodes.ICONST_0));
                    il.add(new FieldInsnNode(Opcodes.PUTSTATIC, CARPET_SETTINGS, "endRNG", "Z"));
                    il.add(skip);
                    return il;
                });
            }
        }

        ClassWriter cw = new JarInspectingClassWriter(cr, ClassWriter.COMPUTE_FRAMES, serverJar, loader);
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static void patchHasRule(MethodNode mn) {
        InsnList il = new InsnList();
        LabelNode notSuppressed = new LabelNode();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isRuleSuppressed", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notSuppressed));
        il.add(new InsnNode(Opcodes.ICONST_0));
        il.add(new InsnNode(Opcodes.IRETURN));
        il.add(notSuppressed);

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "hasExtensionRule", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notExt));
        il.add(new InsnNode(Opcodes.ICONST_1));
        il.add(new InsnNode(Opcodes.IRETURN));
        il.add(notExt);

        mn.instructions.insert(il);
    }

    private static void patchStringGetterWithSuppression(MethodNode mn, String bridgeMethod, String suppressedReturn) {
        InsnList il = new InsnList();
        LabelNode notSuppressed = new LabelNode();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isRuleSuppressed", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notSuppressed));
        il.add(new LdcInsnNode(suppressedReturn));
        il.add(new InsnNode(Opcodes.ARETURN));
        il.add(notSuppressed);

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, bridgeMethod, "(Ljava/lang/String;)Ljava/lang/String;", false));
        il.add(new InsnNode(Opcodes.DUP));
        il.add(new JumpInsnNode(Opcodes.IFNULL, notExt));
        il.add(new InsnNode(Opcodes.ARETURN));
        il.add(notExt);
        il.add(new InsnNode(Opcodes.POP));

        mn.instructions.insert(il);
    }

    private static void patchGetDefault(MethodNode mn) {
        InsnList il = new InsnList();
        LabelNode notSuppressed = new LabelNode();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isRuleSuppressed", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notSuppressed));
        il.add(new LdcInsnNode("false"));
        il.add(new InsnNode(Opcodes.ARETURN));
        il.add(notSuppressed);

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new FieldInsnNode(Opcodes.GETSTATIC, CARPET_SETTINGS, "locked", "Z"));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "getExtensionDefault", "(Ljava/lang/String;Z)Ljava/lang/String;", false));
        il.add(new InsnNode(Opcodes.DUP));
        il.add(new JumpInsnNode(Opcodes.IFNULL, notExt));
        il.add(new InsnNode(Opcodes.ARETURN));
        il.add(notExt);
        il.add(new InsnNode(Opcodes.POP));

        mn.instructions.insert(il);
    }

    private static void patchStringGetter(MethodNode mn, String bridgeMethod) {
        InsnList il = new InsnList();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, bridgeMethod, "(Ljava/lang/String;)Ljava/lang/String;", false));
        il.add(new InsnNode(Opcodes.DUP));
        il.add(new JumpInsnNode(Opcodes.IFNULL, notExt));
        il.add(new InsnNode(Opcodes.ARETURN));
        il.add(notExt);
        il.add(new InsnNode(Opcodes.POP));

        mn.instructions.insert(il);
    }

    private static void patchStringArrayGetter(MethodNode mn, String bridgeMethod) {
        InsnList il = new InsnList();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, bridgeMethod, "(Ljava/lang/String;)[Ljava/lang/String;", false));
        il.add(new InsnNode(Opcodes.DUP));
        il.add(new JumpInsnNode(Opcodes.IFNULL, notExt));
        il.add(new InsnNode(Opcodes.ARETURN));
        il.add(notExt);
        il.add(new InsnNode(Opcodes.POP));

        mn.instructions.insert(il);
    }

    private static void patchIsDouble(MethodNode mn) {
        InsnList il = new InsnList();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "hasExtensionRule", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notExt));
        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isExtensionDouble", "(Ljava/lang/String;)Z", false));
        il.add(new InsnNode(Opcodes.IRETURN));
        il.add(notExt);

        mn.instructions.insert(il);
    }

    private static void patchGetCategories(MethodNode mn) {
        InsnList il = new InsnList();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "getExtensionCategoryNames", "(Ljava/lang/String;)[Ljava/lang/String;", false));
        il.add(new InsnNode(Opcodes.DUP));
        il.add(new JumpInsnNode(Opcodes.IFNULL, notExt));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "mccextensions$mapCategories", "([Ljava/lang/String;)[L" + CARPET_RULE_CATEGORY + ";", false));
        il.add(new InsnNode(Opcodes.ARETURN));
        il.add(notExt);
        il.add(new InsnNode(Opcodes.POP));

        mn.instructions.insert(il);
    }

    private static void patchSet(MethodNode mn) {
        InsnList il = new InsnList();
        LabelNode notSuppressed = new LabelNode();
        LabelNode notExt = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "isRuleSuppressed", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notSuppressed));
        il.add(new InsnNode(Opcodes.ICONST_0));
        il.add(new InsnNode(Opcodes.IRETURN));
        il.add(notSuppressed);

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "hasExtensionRule", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notExt));
        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "setExtensionRule", "(Ljava/lang/String;Ljava/lang/String;)Z", false));
        il.add(new InsnNode(Opcodes.IRETURN));
        il.add(notExt);

        mn.instructions.insert(il);
    }

    private static void patchFindAll(MethodNode mn) {
        for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn.getOpcode() == Opcodes.ARETURN) {
                InsnList il = new InsnList();
                il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "mergeFindAll", "([Ljava/lang/String;Ljava/lang/String;)[Ljava/lang/String;", false));
                mn.instructions.insertBefore(insn, il);
            }
        }
    }

    private static void patchFindNonDefault(MethodNode mn) {
        for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn.getOpcode() == Opcodes.ARETURN) {
                InsnList il = new InsnList();
                il.add(new FieldInsnNode(Opcodes.GETSTATIC, CARPET_SETTINGS, "locked", "Z"));
                il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "mergeFindNonDefault", "([Ljava/lang/String;Z)[Ljava/lang/String;", false));
                mn.instructions.insertBefore(insn, il);
            }
        }
    }

    private static void patchReset(MethodNode mn, String bridgeMethod) {
        CarpetServerPatch.insertBeforeReturns(mn, () -> {
            InsnList il = new InsnList();
            il.add(new FieldInsnNode(Opcodes.GETSTATIC, CARPET_SETTINGS, "locked", "Z"));
            il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, bridgeMethod, "(Z)V", false));
            return il;
        });
    }

    private static void replaceReadConf(MethodNode mn) {
        mn.instructions.clear();
        mn.tryCatchBlocks.clear();
        mn.localVariables = null;
        InsnList il = new InsnList();
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "mccextensions$readConfLossless", "()Ljava/util/Map;", false));
        il.add(new InsnNode(Opcodes.ARETURN));
        mn.instructions.add(il);
    }

    private static void replaceAddOrSetPermarule(MethodNode mn) {
        // boolean addOrSetPermarule(MinecraftServer server, String name, String val)
        mn.instructions.clear();
        mn.tryCatchBlocks.clear();
        mn.localVariables = null;
        InsnList il = new InsnList();
        LabelNode fail = new LabelNode();

        il.add(new FieldInsnNode(Opcodes.GETSTATIC, CARPET_SETTINGS, "locked", "Z"));
        il.add(new JumpInsnNode(Opcodes.IFNE, fail));

        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "hasRule", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, fail));

        // Validate & apply value FIRST before persisting to carpet.conf
        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new VarInsnNode(Opcodes.ALOAD, 2));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "set", "(Ljava/lang/String;Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, fail));

        // Write losslessly using actual canonical name and stored value
        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "getActualName", "(Ljava/lang/String;)Ljava/lang/String;", false));
        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "get", "(Ljava/lang/String;)Ljava/lang/String;", false));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "writeConfPermarule", "(Ljava/lang/String;Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, fail));

        il.add(new InsnNode(Opcodes.ICONST_1));
        il.add(new InsnNode(Opcodes.IRETURN));

        il.add(fail);
        il.add(new InsnNode(Opcodes.ICONST_0));
        il.add(new InsnNode(Opcodes.IRETURN));
        mn.instructions.add(il);
    }

    private static void replaceRemovePermarule(MethodNode mn) {
        // boolean removePermarule(MinecraftServer server, String name)
        mn.instructions.clear();
        mn.tryCatchBlocks.clear();
        mn.localVariables = null;
        InsnList il = new InsnList();
        LabelNode fail = new LabelNode();

        il.add(new FieldInsnNode(Opcodes.GETSTATIC, CARPET_SETTINGS, "locked", "Z"));
        il.add(new JumpInsnNode(Opcodes.IFNE, fail));

        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "hasRule", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, fail));

        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "removeConfPermarule", "(Ljava/lang/String;)Z", false));
        il.add(new JumpInsnNode(Opcodes.IFEQ, fail));

        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "getDefault", "(Ljava/lang/String;)Ljava/lang/String;", false));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "set", "(Ljava/lang/String;Ljava/lang/String;)Z", false));
        il.add(new InsnNode(Opcodes.IRETURN));

        il.add(fail);
        il.add(new InsnNode(Opcodes.ICONST_0));
        il.add(new InsnNode(Opcodes.IRETURN));
        mn.instructions.add(il);
    }

    private static void replaceFindStartupOverrides(MethodNode mn) {
        mn.instructions.clear();
        mn.tryCatchBlocks.clear();
        mn.localVariables = null;
        InsnList il = new InsnList();
        il.add(new FieldInsnNode(Opcodes.GETSTATIC, CARPET_SETTINGS, "locked", "Z"));
        il.add(new InsnNode(Opcodes.ACONST_NULL));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_SETTINGS, "findAll", "(Ljava/lang/String;)[Ljava/lang/String;", false));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME_BRIDGE, "findActiveStartupOverrides", "(Z[Ljava/lang/String;)[Ljava/lang/String;", false));
        il.add(new InsnNode(Opcodes.ARETURN));
        mn.instructions.add(il);
    }

    private static MethodNode createCategoryMapperHelper() {
        MethodNode mn = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "mccextensions$mapCategories",
                "([Ljava/lang/String;)[L" + CARPET_RULE_CATEGORY + ";",
                null, null);
        // RuleCategory[] out = new RuleCategory[names.length];
        // for (int i = 0; i < names.length; i++) out[i] = RuleCategory.valueOf(names[i]);
        // return out;
        InsnList il = new InsnList();
        LabelNode loopStart = new LabelNode();
        LabelNode loopEnd = new LabelNode();

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new InsnNode(Opcodes.ARRAYLENGTH));
        il.add(new TypeInsnNode(Opcodes.ANEWARRAY, CARPET_RULE_CATEGORY));
        il.add(new VarInsnNode(Opcodes.ASTORE, 1));
        il.add(new InsnNode(Opcodes.ICONST_0));
        il.add(new VarInsnNode(Opcodes.ISTORE, 2));

        il.add(loopStart);
        il.add(new VarInsnNode(Opcodes.ILOAD, 2));
        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new InsnNode(Opcodes.ARRAYLENGTH));
        il.add(new JumpInsnNode(Opcodes.IF_ICMPGE, loopEnd));

        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new VarInsnNode(Opcodes.ILOAD, 2));
        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new VarInsnNode(Opcodes.ILOAD, 2));
        il.add(new InsnNode(Opcodes.AALOAD));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, CARPET_RULE_CATEGORY, "valueOf", "(Ljava/lang/String;)L" + CARPET_RULE_CATEGORY + ";", false));
        il.add(new InsnNode(Opcodes.AASTORE));

        il.add(new org.objectweb.asm.tree.IincInsnNode(2, 1));
        il.add(new JumpInsnNode(Opcodes.GOTO, loopStart));

        il.add(loopEnd);
        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new InsnNode(Opcodes.ARETURN));
        mn.instructions.add(il);
        return mn;
    }

    private static MethodNode createReadConfBridgeMethod() {
        // private static Map mccextensions$readConfLossless() {
        //   boolean[] lockedArr = new boolean[1];
        //   Map map = RuntimeBridge.readConfLossless(lockedArr, new HasRulePredicate()); // or via static helper in adapter
        // }
        // Actually even simpler: call adapter helper KisdeConfHelper.readConf(lockedArr) which calls CarpetSettings.hasRule via reflection OR direct helper!
        // Here we pass a tiny adapter-side helper dev/mccextensions/adapter/kisde1122/bridge/KisdeCarpetConfHelper.readConf(boolean[]) -> Map!
        MethodNode mn = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "mccextensions$readConfLossless", "()Ljava/util/Map;", null, null);
        InsnList il = new InsnList();
        LabelNode notLocked = new LabelNode();

        il.add(new InsnNode(Opcodes.ICONST_1));
        il.add(new org.objectweb.asm.tree.IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_BOOLEAN));
        il.add(new VarInsnNode(Opcodes.ASTORE, 0));

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                "dev/mccextensions/adapter/kisde1122/bridge/KisdeCarpetConfHelper",
                "readConf", "([Z)Ljava/util/Map;", false));
        il.add(new VarInsnNode(Opcodes.ASTORE, 1));

        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new InsnNode(Opcodes.ICONST_0));
        il.add(new InsnNode(Opcodes.BALOAD));
        il.add(new JumpInsnNode(Opcodes.IFEQ, notLocked));
        il.add(new InsnNode(Opcodes.ICONST_1));
        il.add(new FieldInsnNode(Opcodes.PUTSTATIC, CARPET_SETTINGS, "locked", "Z"));

        il.add(notLocked);
        il.add(new VarInsnNode(Opcodes.ALOAD, 1));
        il.add(new InsnNode(Opcodes.ARETURN));
        mn.instructions.add(il);
        return mn;
    }
}
