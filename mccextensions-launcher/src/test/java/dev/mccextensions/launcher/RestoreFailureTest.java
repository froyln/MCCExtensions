package dev.mccextensions.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class RestoreFailureTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void corruptArchiveLeavesWorldAndManifestIntact() throws Exception {
        Path root = tmp.getRoot().toPath();
        Path level = tmp.newFile("level.dat").toPath();
        Path world = tmp.newFolder("world").toPath();
        Files.move(level, world.resolve("level.dat"));
        Path zip = tmp.newFile("bad.zip").toPath();
        Files.write(root.resolve(StagedRestoreExecutor.MANIFEST_FILE),
                Collections.singletonList("{\"backupArchive\":\"" + zip + "\"}"));
        try {
            StagedRestoreExecutor.applyPendingRestore(root, root);
            fail("Accepted empty archive");
        } catch (IOException expected) {
            assertTrue(Files.exists(world.resolve("level.dat")));
            assertTrue(StagedRestoreExecutor.hasPendingRestore(root));
        }
    }
}
