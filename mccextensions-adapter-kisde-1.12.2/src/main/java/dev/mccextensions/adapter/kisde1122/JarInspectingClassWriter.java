package dev.mccextensions.adapter.kisde1122;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * ClassWriter(COMPUTE_FRAMES) that resolves superclass chains by reading class headers directly
 * from the server JAR and JDK/classloader resources instead of calling Class.forName().
 * Prevents re-entrant classloading and ClassCircularityError inside ClassFileTransformer.
 */
public final class JarInspectingClassWriter extends ClassWriter {
    private final Path serverJar;
    private final ClassLoader fallbackLoader;
    private final Map<String, ClassMeta> cache = new HashMap<>();

    private static final class ClassMeta {
        final String superName;
        final boolean isInterface;
        ClassMeta(String superName, boolean isInterface) {
            this.superName = superName;
            this.isInterface = isInterface;
        }
    }

    public JarInspectingClassWriter(ClassReader cr, int flags, Path serverJar, ClassLoader fallbackLoader) {
        super(cr, flags);
        this.serverJar = serverJar;
        this.fallbackLoader = fallbackLoader == null ? JarInspectingClassWriter.class.getClassLoader() : fallbackLoader;
    }

    public JarInspectingClassWriter(int flags, Path serverJar, ClassLoader fallbackLoader) {
        super(flags);
        this.serverJar = serverJar;
        this.fallbackLoader = fallbackLoader == null ? JarInspectingClassWriter.class.getClassLoader() : fallbackLoader;
    }

    @Override
    protected String getCommonSuperClass(String type1, String type2) {
        if ("java/lang/Object".equals(type1) || "java/lang/Object".equals(type2)) {
            return "java/lang/Object";
        }
        if (type1.equals(type2)) {
            return type1;
        }
        ClassMeta m1 = resolveMeta(type1);
        ClassMeta m2 = resolveMeta(type2);
        if (m1 == null || m2 == null || m1.isInterface || m2.isInterface) {
            return "java/lang/Object";
        }
        Set<String> ancestors1 = new HashSet<>();
        String cur = type1;
        while (cur != null) {
            ancestors1.add(cur);
            ClassMeta cm = resolveMeta(cur);
            cur = cm == null ? null : cm.superName;
        }
        cur = type2;
        while (cur != null) {
            if (ancestors1.contains(cur)) {
                return cur;
            }
            ClassMeta cm = resolveMeta(cur);
            cur = cm == null ? null : cm.superName;
        }
        return "java/lang/Object";
    }

    private ClassMeta resolveMeta(String internalName) {
        if (cache.containsKey(internalName)) {
            return cache.get(internalName);
        }
        ClassMeta meta = readFromResource(internalName);
        if (meta == null && serverJar != null) {
            meta = readFromJar(internalName);
        }
        cache.put(internalName, meta);
        return meta;
    }

    private ClassMeta readFromResource(String internalName) {
        String resource = internalName + ".class";
        InputStream is = fallbackLoader.getResourceAsStream(resource);
        if (is == null) {
            is = ClassLoader.getSystemResourceAsStream(resource);
        }
        if (is == null) return null;
        try (InputStream in = is) {
            ClassReader cr = new ClassReader(in);
            return new ClassMeta(cr.getSuperName(), (cr.getAccess() & org.objectweb.asm.Opcodes.ACC_INTERFACE) != 0);
        } catch (IOException e) {
            return null;
        }
    }

    private ClassMeta readFromJar(String internalName) {
        try (ZipFile zf = new ZipFile(serverJar.toFile())) {
            ZipEntry entry = zf.getEntry(internalName + ".class");
            if (entry == null) return null;
            try (InputStream in = zf.getInputStream(entry)) {
                ClassReader cr = new ClassReader(in);
                return new ClassMeta(cr.getSuperName(), (cr.getAccess() & org.objectweb.asm.Opcodes.ACC_INTERFACE) != 0);
            }
        } catch (IOException e) {
            return null;
        }
    }
}
