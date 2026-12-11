package dev.mccextensions.gradle;

import dev.mccextensions.api.ExtensionMetadata;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.objectweb.asm.ClassReader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public abstract class VerifyExtensionJarTask extends DefaultTask {
    private static final List<String> FORBIDDEN_PREFIXES = Arrays.asList(
            "java/", "javax/", "net/minecraft/", "carpet/", "dev/mccextensions/api/",
            "dev/mccextensions/runtime/", "dev/mccextensions/agent/", "dev/mccextensions/adapter/"
    );

    @InputFile
    public abstract RegularFileProperty getExtensionJar();

    @OutputFile
    public abstract RegularFileProperty getChecksumFile();

    @TaskAction
    public void verify() {
        File jar = getExtensionJar().get().getAsFile();
        List<String> errors = new ArrayList<>();
        ExtensionMetadata meta = null;

        try (JarFile jf = new JarFile(jar)) {
            JarEntry metaEntry = jf.getJarEntry("mccextension.json");
            if (metaEntry == null) {
                errors.add("Missing mccextension.json at JAR root");
            } else {
                try (InputStream is = jf.getInputStream(metaEntry)) {
                    meta = ExtensionMetadata.parse(is);
                } catch (Exception e) {
                    errors.add("Invalid mccextension.json: " + e.getMessage());
                }
            }

            boolean foundEntrypoint = false;
            String expectedEntryPath = meta == null ? null : meta.entrypoint().replace('.', '/') + ".class";

            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".class") || name.equals("module-info.class")) {
                    continue;
                }
                if (name.equals(expectedEntryPath)) {
                    foundEntrypoint = true;
                }
                for (String forbidden : FORBIDDEN_PREFIXES) {
                    if (name.startsWith(forbidden)) {
                        errors.add("Forbidden package bundled in extension JAR: " + name);
                    }
                }
                byte[] bytes = readAll(jf.getInputStream(entry));
                ClassReader cr = new ClassReader(bytes);
                int majorVersion = ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
                if (majorVersion > 52) {
                    errors.add("Class " + cr.getClassName() + " targets bytecode major " + majorVersion + " (> 52 / Java 8)");
                }
            }
            if (meta != null && !foundEntrypoint) {
                errors.add("Declared entrypoint class not found in JAR: " + meta.entrypoint());
            }
        } catch (IOException e) {
            throw new GradleException("Failed to inspect extension JAR: " + jar, e);
        }

        if (!errors.isEmpty()) {
            StringBuilder sb = new StringBuilder("Extension JAR verification failed for ").append(jar.getName()).append(":\n");
            for (String err : errors) {
                sb.append("  - ").append(err).append('\n');
            }
            throw new GradleException(sb.toString());
        }

        try {
            String sha256 = sha256(jar);
            File out = getChecksumFile().get().getAsFile();
            out.getParentFile().mkdirs();
            Files.write(out.toPath(), (sha256 + "  " + jar.getName() + "\n").getBytes(StandardCharsets.UTF_8));
            getLogger().lifecycle("Verified MCCExtension JAR {} (Java 8, sha256={})", jar.getName(), sha256);
        } catch (Exception e) {
            throw new GradleException("Failed writing SHA-256 checksum", e);
        }
    }

    private static byte[] readAll(InputStream is) throws IOException {
        try (InputStream in = is; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
            return out.toByteArray();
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
