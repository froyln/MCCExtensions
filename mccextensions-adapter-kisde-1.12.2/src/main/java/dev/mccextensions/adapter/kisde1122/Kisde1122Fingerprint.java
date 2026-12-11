package dev.mccextensions.adapter.kisde1122;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.mccextensions.api.adapter.MatchResult;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 2-tier server build identification:
 *  Tier 1: Known SHA-256 registry (known-builds.json)
 *  Tier 2: Structural bytecode contract verification across Carpet + 1.12.2 Notch targets
 */
public final class Kisde1122Fingerprint {
    private static final Map<String, String> KNOWN_BUILDS = loadKnownBuilds();

    private static Map<String, String> loadKnownBuilds() {
        try (InputStream is = Kisde1122Fingerprint.class.getResourceAsStream("/known-builds.json")) {
            if (is == null) return Collections.emptyMap();
            Type type = new TypeToken<Map<String, String>>() {}.getType();
            Map<String, String> map = new Gson().fromJson(new InputStreamReader(is, StandardCharsets.UTF_8), type);
            return map == null ? Collections.<String, String>emptyMap() : map;
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    public MatchResult inspect(Path serverJar, String adapterId, String adapterVersion) {
        List<String> diagnostics = new ArrayList<>();
        if (serverJar == null || !Files.isRegularFile(serverJar)) {
            diagnostics.add("Server JAR does not exist: " + serverJar);
            return new MatchResult(MatchResult.Status.INCOMPATIBLE, adapterId, adapterVersion, null, "", diagnostics);
        }

        String sha256;
        try {
            sha256 = sha256(serverJar);
        } catch (Exception e) {
            diagnostics.add("Failed hashing server JAR: " + e.getMessage());
            return new MatchResult(MatchResult.Status.INCOMPATIBLE, adapterId, adapterVersion, null, "", diagnostics);
        }

        try (ZipFile zf = new ZipFile(serverJar.toFile())) {
            // 1. MinecraftServer identity check
            ClassNode mcServer = readClass(zf, NotchMappings1122.MINECRAFT_SERVER);
            if (mcServer == null) {
                diagnostics.add("Missing net/minecraft/server/MinecraftServer.class");
            } else {
                if (!methodContainsLdc(mcServer, "getServerModName", "()Ljava/lang/String;", "Kisde-Carpet")) {
                    diagnostics.add("MinecraftServer.getServerModName() does not return 'Kisde-Carpet'");
                }
                if (!hasMethod(mcServer, "u", "()V") || !hasMethod(mcServer, "x", "()V") || !hasMethod(mcServer, "C", "()V")) {
                    diagnostics.add("MinecraftServer missing expected 1.12.2 Notch methods (u/x/C)");
                }
            }

            // 2. CarpetServer
            ClassNode carpetServer = readClass(zf, NotchMappings1122.CARPET_SERVER);
            if (carpetServer == null) {
                diagnostics.add("Missing carpet/CarpetServer.class");
            } else {
                requireMethod(carpetServer, "init", "(Lnet/minecraft/server/MinecraftServer;)V", diagnostics);
                requireMethod(carpetServer, "onServerLoaded", "(Lnet/minecraft/server/MinecraftServer;)V", diagnostics);
                requireMethod(carpetServer, "onLoadAllWorlds", "(Lnet/minecraft/server/MinecraftServer;)V", diagnostics);
                requireMethod(carpetServer, "tick", "(Lnet/minecraft/server/MinecraftServer;)V", diagnostics);
                requireMethod(carpetServer, "playerConnected", "(Loq;)V", diagnostics);
                requireMethod(carpetServer, "playerDisconnected", "(Loq;)V", diagnostics);
            }

            // 3. CarpetSettings + RuleCategory.KISDE
            ClassNode carpetSettings = readClass(zf, NotchMappings1122.CARPET_SETTINGS);
            if (carpetSettings == null) {
                diagnostics.add("Missing carpet/CarpetSettings.class");
            } else {
                requireMethod(carpetSettings, "hasRule", "(Ljava/lang/String;)Z", diagnostics);
                requireMethod(carpetSettings, "get", "(Ljava/lang/String;)Ljava/lang/String;", diagnostics);
                requireMethod(carpetSettings, "set", "(Ljava/lang/String;Ljava/lang/String;)Z", diagnostics);
                requireMethod(carpetSettings, "findAll", "(Ljava/lang/String;)[Ljava/lang/String;", diagnostics);
                requireMethod(carpetSettings, "findNonDefault", "()[Ljava/lang/String;", diagnostics);
                requireMethod(carpetSettings, "applySettingsFromConf", "(Lnet/minecraft/server/MinecraftServer;)V", diagnostics);
                requireMethod(carpetSettings, "readConf", "(Lnet/minecraft/server/MinecraftServer;)Ljava/util/Map;", diagnostics);
                requireMethod(carpetSettings, "addOrSetPermarule", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;Ljava/lang/String;)Z", diagnostics);
                requireMethod(carpetSettings, "removePermarule", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)Z", diagnostics);
                requireMethod(carpetSettings, "findStartupOverrides", "(Lnet/minecraft/server/MinecraftServer;)[Ljava/lang/String;", diagnostics);
            }

            ClassNode ruleCategory = readClass(zf, NotchMappings1122.CARPET_RULE_CATEGORY);
            if (ruleCategory == null || !hasField(ruleCategory, "KISDE")) {
                diagnostics.add("Missing Kisde-Carpet RuleCategory.KISDE enum constant");
            }

            // 4. CarpetCommands & LoggerRegistry
            ClassNode carpetCommands = readClass(zf, NotchMappings1122.CARPET_COMMANDS);
            if (carpetCommands == null || !hasMethod(carpetCommands, "register", "(Lbj;)V")) {
                diagnostics.add("Missing carpet/commands/CarpetCommands.register(Lbj;)V");
            }
            ClassNode loggerRegistry = readClass(zf, NotchMappings1122.LOGGER_REGISTRY);
            if (loggerRegistry == null || !hasMethod(loggerRegistry, "initLoggers", "(Lnet/minecraft/server/MinecraftServer;)V")) {
                diagnostics.add("Missing carpet/logging/LoggerRegistry.initLoggers");
            }

            // 5. Core Notch classes
            ClassNode dedicatedServer = readClass(zf, NotchMappings1122.DEDICATED_SERVER);
            if (dedicatedServer == null || !hasMethod(dedicatedServer, "j", "()Z") || !hasMethod(dedicatedServer, "B", "()V")) {
                diagnostics.add("Missing DedicatedServer (nz) expected 1.12.2 methods j()Z / B()V");
            }
            ClassNode commandHandler = readClass(zf, NotchMappings1122.COMMAND_HANDLER);
            if (commandHandler == null || !hasMethod(commandHandler, "a", "(Lbk;)Lbk;")) {
                diagnostics.add("Missing CommandHandler (bj) method a(Lbk;)Lbk;");
            }
            ClassNode netHandler = readClass(zf, NotchMappings1122.NET_HANDLER_PLAY_SERVER);
            if (netHandler == null || !hasMethod(netHandler, "a", "(Lla;)V")) {
                diagnostics.add("Missing NetHandlerPlayServer (pa) method a(Lla;)V");
            }
            ClassNode playerList = readClass(zf, NotchMappings1122.PLAYER_LIST);
            if (playerList == null || !hasMethod(playerList, "a", "(Lhh;Z)V")) {
                diagnostics.add("Missing PlayerList (pl) method a(Lhh;Z)V");
            }
        } catch (IOException e) {
            diagnostics.add("Invalid or unreadable JAR archive: " + e.getMessage());
        }

        if (!diagnostics.isEmpty()) {
            return new MatchResult(MatchResult.Status.INCOMPATIBLE, adapterId, adapterVersion, null, sha256, diagnostics);
        }

        String knownLabel = KNOWN_BUILDS.get(sha256);
        if (knownLabel != null) {
            return new MatchResult(MatchResult.Status.MATCHED_KNOWN_HASH, adapterId, adapterVersion, knownLabel, sha256, diagnostics);
        }
        return new MatchResult(MatchResult.Status.MATCHED_STRUCTURAL, adapterId, adapterVersion,
                "Kisde-Carpet-1.12.2 (structural match)", sha256, diagnostics);
    }

    private static ClassNode readClass(ZipFile zf, String internalName) throws IOException {
        ZipEntry entry = zf.getEntry(internalName + ".class");
        if (entry == null) return null;
        try (InputStream is = zf.getInputStream(entry)) {
            ClassReader cr = new ClassReader(is);
            ClassNode cn = new ClassNode();
            cr.accept(cn, 0);
            return cn;
        }
    }

    private static boolean hasMethod(ClassNode cn, String name, String desc) {
        for (MethodNode mn : cn.methods) {
            if (mn.name.equals(name) && mn.desc.equals(desc)) return true;
        }
        return false;
    }

    private static void requireMethod(ClassNode cn, String name, String desc, List<String> diagnostics) {
        if (!hasMethod(cn, name, desc)) {
            diagnostics.add("Missing " + cn.name + "." + name + desc);
        }
    }

    private static boolean hasField(ClassNode cn, String name) {
        for (FieldNode fn : cn.fields) {
            if (fn.name.equals(name)) return true;
        }
        return false;
    }

    private static boolean methodContainsLdc(ClassNode cn, String name, String desc, String expectedLdc) {
        for (MethodNode mn : cn.methods) {
            if (mn.name.equals(name) && mn.desc.equals(desc)) {
                for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof LdcInsnNode && expectedLdc.equals(((LdcInsnNode) insn).cst)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream is = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) md.update(buf, 0, r);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
