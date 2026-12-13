package dev.mccextensions.gradle;

import dev.mccextensions.api.ExtensionMetadata;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.objectweb.asm.ClassReader;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public abstract class VerifyExtensionJarTask extends DefaultTask {
    @InputFile
    public abstract RegularFileProperty getExtensionJar();

    @OutputFile
    public abstract RegularFileProperty getChecksumFile();

    @TaskAction
    public void verify() {
        File jar = getExtensionJar().get().getAsFile();
        File out = getChecksumFile().get().getAsFile();
        try {
            if (Files.exists(out.toPath()) && Files.isSameFile(jar.toPath(), out.toPath())) {
                throw new GradleException("Checksum and extension JAR must be separate files");
            }
            if (Files.isRegularFile(out.toPath())) Files.delete(out.toPath());
        } catch (IOException failure) {
            throw new GradleException("Cannot invalidate old checksum " + out, failure);
        }
        try (JarFile jf = new JarFile(jar)) {
            ExtensionMetadata.verifyJar(jf);
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.endsWith(".class") && !name.equals("module-info.class")) {
                    try (InputStream in = jf.getInputStream(entry)) {
                        new ClassReader(in).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {}, 0);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new GradleException("Extension JAR verification failed for " + jar + ": " + e.getMessage(), e);
        }

        try {
            String sha256 = sha256(jar);
            out.getParentFile().mkdirs();
            Files.write(out.toPath(), (sha256 + "  " + jar.getName() + "\n").getBytes(StandardCharsets.UTF_8));
            getLogger().lifecycle("Verified MCCExtension JAR {} (Java 8, sha256={})", jar.getName(), sha256);
        } catch (Exception e) {
            throw new GradleException("Failed writing SHA-256 checksum", e);
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream is = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) md.update(buf, 0, r);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}
