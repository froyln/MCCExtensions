package dev.mccextensions.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Extracts bundled runtime (api/runtime/agent) and adapter JARs from mccextensions.jar
 * into mccextensions/runtime/ and mccextensions/adapters/ when missing or updated.
 */
public final class RuntimeExtractor {
    private static final String[] BUNDLED_RESOURCES = {
            "runtime/mccextensions-api.jar",
            "runtime/mccextensions-runtime.jar",
            "runtime/mccextensions-agent.jar",
            "adapters/adapter-kisde-carpet-1.12.2.jar"
    };

    private RuntimeExtractor() {}

    public static void ensureExtracted(Path homeDir) throws IOException {
        for (String rel : BUNDLED_RESOURCES) {
            String resPath = "/mccextensions-bundle/" + rel + ".bin";
            try (InputStream is = RuntimeExtractor.class.getResourceAsStream(resPath)) {
                if (is == null) {
                    continue; // running from IDE/unit test without shadow bundle
                }
                byte[] bundledBytes = readAll(is);
                Path dest = homeDir.resolve(rel);
                if (Files.isRegularFile(dest)) {
                    byte[] existing = Files.readAllBytes(dest);
                    if (Arrays.equals(sha256Bytes(existing), sha256Bytes(bundledBytes))) {
                        continue;
                    }
                }
                Files.createDirectories(dest.getParent());
                Files.write(dest, bundledBytes);
            }
        }
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = is.read(buf)) != -1) out.write(buf, 0, r);
        return out.toByteArray();
    }

    private static byte[] sha256Bytes(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
