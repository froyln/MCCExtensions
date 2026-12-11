package dev.mccextensions.adapter.kisde1122;

import dev.mccextensions.api.adapter.AdapterConfig;
import dev.mccextensions.api.adapter.ClassPatch;
import dev.mccextensions.api.adapter.MatchResult;
import dev.mccextensions.api.adapter.PatchContext;
import org.junit.Assume;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

/**
 * Verifies fingerprinting and EVERY bytecode patch with ASM CheckClassAdapter directly against
 * the real, unmodified Kisde-Carpet 1.12.2 JAR on disk (read-only).
 */
public class Kisde1122AdapterTest {
    private static final Path REFERENCE_JAR = Paths.get(
            "/home/froyln/Dev/Kisde-carpet/build/distributions/Kisde-Carpet-1.12.2-end-portal-fix.jar");

    @Test
    public void fingerprintMatchesReferenceKisdeJarAndRejectsInvalidJar() throws Exception {
        Assume.assumeTrue("Reference Kisde-Carpet JAR present", Files.isRegularFile(REFERENCE_JAR));
        Kisde1122Adapter adapter = new Kisde1122Adapter();
        MatchResult res = adapter.inspectJar(REFERENCE_JAR);
        assertTrue("Diagnostics: " + res.diagnostics(), res.isCompatible());
        assertEquals(MatchResult.Status.MATCHED_KNOWN_HASH, res.status());
        assertEquals("Kisde-Carpet-1.12.2-end-portal-fix", res.serverBuildLabel());

        MatchResult invalid = adapter.inspectJar(Paths.get("/nonexistent/fake.jar"));
        assertFalse(invalid.isCompatible());
        assertEquals(MatchResult.Status.INCOMPATIBLE, invalid.status());
    }

    @Test
    public void allPatchesTransformRealKisdeClassesCleanlyAndHitAllExpectedHooks() throws Exception {
        Assume.assumeTrue("Reference Kisde-Carpet JAR present", Files.isRegularFile(REFERENCE_JAR));
        Kisde1122Adapter adapter = new Kisde1122Adapter();
        AdapterConfig cfg = new AdapterConfig(REFERENCE_JAR, REFERENCE_JAR.getParent(), true, true, false,
                Collections.singletonMap("builtIn.rng", "delegated"));

        List<ClassPatch> patches = adapter.createPatches(cfg);
        assertEquals(10, patches.size());

        try (ZipFile zf = new ZipFile(REFERENCE_JAR.toFile());
             java.net.URLClassLoader jarCl = new java.net.URLClassLoader(
                     new java.net.URL[]{REFERENCE_JAR.toUri().toURL()}, getClass().getClassLoader())) {
            for (ClassPatch patch : patches) {
                ZipEntry entry = zf.getEntry(patch.targetInternalName() + ".class");
                assertNotNull("Missing class in reference JAR: " + patch.targetInternalName(), entry);
                byte[] orig = readAll(zf.getInputStream(entry));

                Set<String> hits = new HashSet<>();
                byte[] out = patch.transform(orig, getClass().getClassLoader(), new PatchContext() {
                    @Override public void recordHookHit(String hookId) { hits.add(hookId); }
                    @Override public void fail(String hookId, String message) { org.junit.Assert.fail(hookId + ": " + message); }
                    @Override public boolean verifyBytecode() { return true; }
                });
                assertNotNull(out);

                for (String expected : patch.expectedHookIds()) {
                    assertTrue("Patch " + patch.targetInternalName() + " missed hook " + expected + " (got " + hits + ")",
                            hits.contains(expected));
                }

                // Full ASM CheckClassAdapter + SimpleVerifier assignability verification using reference JAR classloader
                StringWriter sw = new StringWriter();
                CheckClassAdapter.verify(new ClassReader(out), jarCl, false, new PrintWriter(sw));
                assertEquals("CheckClassAdapter errors in " + patch.targetInternalName() + ":\n" + sw,
                        "", sw.toString().trim());
            }
        }
    }

    private static byte[] readAll(InputStream is) throws Exception {
        try (InputStream in = is; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
            return out.toByteArray();
        }
    }
}
