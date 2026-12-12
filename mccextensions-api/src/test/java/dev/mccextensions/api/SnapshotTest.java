package dev.mccextensions.api;

import dev.mccextensions.api.service.WorldSaveService;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class SnapshotTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test(timeout = 10000)
    public void processingUsesAnIsolatedCopyAndCleansUpAfterFailure() throws Exception {
        Path world = tmp.newFolder().toPath();
        Path level = Files.write(world.resolve("level.dat"), new byte[]{1});
        WorldSaveService service = action -> action.run(world);
        CountDownLatch resume = new CountDownLatch(1);
        AtomicReference<Path> copy = new AtomicReference<>();
        CompletableFuture<Void> processing = service.withConsistentSnapshotAsync(path -> {
            copy.set(path);
            assertTrue(resume.await(5, TimeUnit.SECONDS));
            assertArrayEquals(new byte[]{1}, Files.readAllBytes(path.resolve("level.dat")));
            throw new java.io.IOException("archive failed");
        });
        Files.write(level, new byte[]{2});
        resume.countDown();
        ExecutionException failure = assertThrows(ExecutionException.class, () -> processing.get(5, TimeUnit.SECONDS));
        assertEquals("archive failed", failure.getCause().getMessage());
        assertFalse(Files.exists(copy.get()));
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(level));
    }

    @Test
    public void retainNestedSessionFiles() throws Exception {
        Path world = tmp.newFolder().toPath();
        Files.createFile(world.resolve("session.lock"));
        Files.createFile(Files.createDirectory(world.resolve("ext")).resolve("session.lock"));
        WorldSaveService service = action -> action.run(world);
        service.withConsistentSnapshotAsync(copy -> {
            assertFalse(Files.exists(copy.resolve("session.lock")));
            assertTrue(Files.exists(copy.resolve("ext/session.lock")));
        }).get(5, TimeUnit.SECONDS);
    }
}
