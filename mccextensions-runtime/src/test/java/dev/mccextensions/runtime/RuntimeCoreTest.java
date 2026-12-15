package dev.mccextensions.runtime;

import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.rule.RuleCategoryTag;
import dev.mccextensions.api.rule.RuleDefinition;
import dev.mccextensions.api.rule.RuleHandle;
import dev.mccextensions.api.rule.ValidationResult;
import dev.mccextensions.api.service.Scheduler.TaskHandle;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class RuntimeCoreTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void committedRegistrationsStayActiveAfterInitialization() {
        RegistrationTransaction tx = new RegistrationTransaction("test");
        StringBuilder undone = new StringBuilder();
        tx.recordUndo(() -> undone.append("init"));
        tx.commit();
        tx.recordUndo(() -> undone.append("later"));
        tx.rollback();
        assertEquals("", undone.toString());
    }

    @Test
    public void concurrentRegistrationsDuringDispatchStartOnNextTick() throws Exception {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        try {
            StringBuilder calls = new StringBuilder();
            Thread producer = new Thread(() -> {
                for (int i = 0; i < 1000; i++) {
                    scheduler.scheduleRepeatingTicks(() -> calls.append('a'), 0, 2);
                }
            });
            scheduler.scheduleRepeatingTicks(() -> {
                producer.start();
                try {
                    producer.join(5000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (!producer.isAlive()) calls.append('b');
            }, 0, 10);
            scheduler.onServerTick();
            assertEquals("b", calls.toString());
            scheduler.onServerTick();
            assertEquals(1001, calls.length());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    public void mixedPeriodsKeepRegistrationOrderAndHonorCancellationDuringDispatch() {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        try {
            StringBuilder calls = new StringBuilder();
            TaskHandle[] last = new TaskHandle[1];
            scheduler.scheduleRepeatingTicks(() -> calls.append('a'), 2, 1);
            scheduler.scheduleRepeatingTicks(() -> calls.append('b'), 0, 2);
            scheduler.scheduleRepeatingTicks(() -> calls.append('c'), 0, 1);
            scheduler.scheduleRepeatingTicks(() -> {
                calls.append('d');
                last[0].cancel();
            }, 2, 3);
            last[0] = scheduler.scheduleRepeatingTicks(() -> calls.append('e'), 0, 1);
            for (int i = 0; i < 6; i++) {
                scheduler.onServerTick();
                calls.append(' ');
            }
            assertEquals("bce ce abcd ac abc acd ", calls.toString());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    public void repeatingTasksWakeOnTimeAndRespectTickSnapshots() {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        try {
            StringBuilder calls = new StringBuilder();
            scheduler.scheduleRepeatingTicks(() -> calls.append('a'), 3, 2);
            scheduler.onServerTick();
            scheduler.onServerTick();
            TaskHandle b = scheduler.scheduleRepeatingTicks(() -> {
                calls.append('b');
                scheduler.scheduleRepeatingTicks(() -> calls.append('c'), 0, 10);
            }, 0, 1);
            scheduler.onServerTick();
            assertEquals("b", calls.toString());
            b.cancel();
            scheduler.onServerTick();
            assertEquals("bac", calls.toString());
            scheduler.onServerTick();
            assertEquals("bac", calls.toString());
            scheduler.onServerTick();
            assertEquals("baca", calls.toString());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    public void losslessCarpetConfPreservesRemovedExtensionRules() throws Exception {
        Path conf = tmp.newFolder().toPath().resolve("carpet.conf");
        LosslessCarpetConfStore store = new LosslessCarpetConfStore();

        store.setEntry(conf, "chatBridgeEnabled", "true");
        store.setEntry(conf, "pushLimit", "16");
        // Simulate chatBridge extension removed: operator changes pushLimit and removes another rule
        store.setEntry(conf, "pushLimit", "20");

        LosslessCarpetConfStore.ParsedConf parsed = store.read(conf);
        Map<String, String> all = parsed.allEntries();
        assertEquals("true", all.get("chatBridgeEnabled"));
        assertEquals("20", all.get("pushLimit"));

        // Active lookup when chatBridge is absent hides it while preserving on disk
        Map<String, String> activeWithoutExt = parsed.activeEntries(k -> k.equalsIgnoreCase("pushLimit"));
        assertFalse(activeWithoutExt.containsKey("chatBridgeEnabled"));
        assertEquals("20", activeWithoutExt.get("pushLimit"));

        // Removing pushLimit still preserves chatBridgeEnabled
        store.removeEntry(conf, "pushLimit");
        assertEquals("true", store.read(conf).allEntries().get("chatBridgeEnabled"));
        assertFalse(store.read(conf).allEntries().containsKey("pushLimit"));
    }

    @Test
    public void dependencyResolverOrdersDagAndDetectsCyclesAndConflicts() {
        ExtensionDiscovery.DiscoveredExtension a = mockExt("alpha", "1.0.0", Collections.<String, String>emptyMap(), Collections.<String>emptyList(), Collections.<String>emptyList());
        ExtensionDiscovery.DiscoveredExtension b = mockExt("beta", "1.0.0", Collections.singletonMap("alpha", "^1.0.0"), Collections.<String>emptyList(), Collections.<String>emptyList());
        ExtensionDiscovery.DiscoveredExtension c = mockExt("gamma", "1.0.0", Collections.singletonMap("beta", "^1.0.0"), Collections.<String>emptyList(), Collections.<String>emptyList());

        DependencyResolver resolver = new DependencyResolver();
        List<ExtensionDiscovery.DiscoveredExtension> ordered = resolver.resolve(Arrays.asList(c, b, a));
        assertEquals("alpha", ordered.get(0).metadata().id());
        assertEquals("beta", ordered.get(1).metadata().id());
        assertEquals("gamma", ordered.get(2).metadata().id());

        // Cycle check
        ExtensionDiscovery.DiscoveredExtension x = mockExt("x_ext", "1.0.0", Collections.singletonMap("y_ext", "^1.0.0"), Collections.<String>emptyList(), Collections.<String>emptyList());
        ExtensionDiscovery.DiscoveredExtension y = mockExt("y_ext", "1.0.0", Collections.singletonMap("x_ext", "^1.0.0"), Collections.<String>emptyList(), Collections.<String>emptyList());
        try {
            resolver.resolve(Arrays.asList(x, y));
            fail("Expected circular dependency failure");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Circular"));
        }

        // Exclusive slot collision
        ExtensionDiscovery.DiscoveredExtension s1 = mockExt("light_a", "1.0.0", Collections.<String, String>emptyMap(), Collections.<String>emptyList(), Collections.singletonList("lighting-engine"));
        ExtensionDiscovery.DiscoveredExtension s2 = mockExt("light_b", "1.0.0", Collections.<String, String>emptyMap(), Collections.<String>emptyList(), Collections.singletonList("lighting-engine"));
        try {
            resolver.resolve(Arrays.asList(s1, s2));
            fail("Expected exclusive slot collision");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("lighting-engine"));
        }
    }

    @Test
    public void ruleRegistryValidationPresetsAndRollback() {
        ExtensionRuleRegistry reg = new ExtensionRuleRegistry();
        RuleHandle<Integer> handle = reg.register("backups", RuleDefinition.integer("backupSlots", 5)
                .desc("Backup slots")
                .categories(RuleCategoryTag.FEATURE)
                .tags("backups")
                .options(3, 5, 10)
                .creativeDefault("10")
                .validator((ctx, v) -> v >= 1 && v <= 50 ? ValidationResult.accept() : ValidationResult.reject("out of range"))
                .build());

        assertEquals(Integer.valueOf(5), handle.get());
        assertFalse(reg.set("backupSlots", "0", false));
        assertEquals(Integer.valueOf(5), handle.get());
        assertTrue(reg.set("backupSlots", "10", false));
        assertEquals(Integer.valueOf(10), handle.get());

        reg.resetToVanilla(false);
        assertEquals(Integer.valueOf(5), handle.get());
        reg.resetToCreative(false);
        assertEquals(Integer.valueOf(10), handle.get());

        assertTrue(reg.findAll("backups").contains("backupSlots"));
        assertTrue(reg.findAll("extensions").contains("backupSlots"));

        RegistrationTransaction tx = new RegistrationTransaction("backups");
        tx.recordUndo(() -> reg.unregister("backupSlots"));
        tx.rollback();
        assertFalse(reg.hasExtensionRule("backupSlots"));
    }

    private static ExtensionDiscovery.DiscoveredExtension mockExt(String id, String version, Map<String, String> reqDeps,
                                                                  List<String> conflicts, List<String> slots) {
        StringBuilder depsJson = new StringBuilder("{");
        int i = 0;
        for (Map.Entry<String, String> e : reqDeps.entrySet()) {
            if (i++ > 0) depsJson.append(',');
            depsJson.append('"').append(e.getKey()).append("\":\"").append(e.getValue()).append('"');
        }
        depsJson.append('}');
        StringBuilder slotsJson = new StringBuilder("[");
        for (int j = 0; j < slots.size(); j++) {
            if (j > 0) slotsJson.append(',');
            slotsJson.append('"').append(slots.get(j)).append('"');
        }
        slotsJson.append(']');
        String json = "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"" + version
                + "\",\"javaVersion\":8,\"entrypoint\":\"a.B\",\"apiVersion\":\"^1.0.0\","
                + "\"dependencies\":{\"required\":" + depsJson + "},\"exclusiveSlots\":" + slotsJson + "}";
        return new ExtensionDiscovery.DiscoveredExtension(null, ExtensionMetadata.parse(json));
    }

    @Test
    public void snapshotLookupRemainsStable() {
        ExtensionRuleRegistry rules = new ExtensionRuleRegistry();
        rules.register("demo", RuleDefinition.integer("sampleValue", 1).desc("Example").build());
        dev.mccextensions.api.RuleSnapshot snapshot = rules.snapshot();
        rules.set("sampleValue", "2", false);
        assertEquals("1", snapshot.get("SAMPLEVALUE"));
        assertEquals(snapshot.get("sampleValue"), snapshot.allValues().get("sampleValue"));
    }

    @Test
    public void stringRuleValuesAreCaseSensitive() {
        ExtensionRuleRegistry rules = new ExtensionRuleRegistry();
        RuleHandle<String> label = rules.register("demo", RuleDefinition.string("label", "ABC").desc("Label").build());
        assertTrue(rules.set("LABEL", "abc", false));
        assertFalse(label.isDefault());
        assertEquals(Collections.singletonList("label"), rules.findNonDefault(false));
    }

    private enum Mode {
        A, B;
        @Override public String toString() { return "mode-" + name(); }
    }

    @Test
    public void enumRulesRoundTripUsingNames() {
        ExtensionRuleRegistry rules = new ExtensionRuleRegistry();
        rules.register("demo", RuleDefinition.enumeration("mode", Mode.class, Mode.A).desc("Mode").build());
        assertTrue(rules.set("mode", "B", false));
        rules.resetToVanilla(false);
        assertEquals("A", rules.get("mode"));
    }

    @Test
    public void unrepresentableValuesLeaveConfigIntact() throws Exception {
        Path file = tmp.newFile().toPath();
        LosslessCarpetConfStore store = new LosslessCarpetConfStore();
        store.setEntry(file, "label", "first value");
        for (String value : Arrays.asList("", " x", "x ", "x\ny", "bad\uD800", "\uDC00")) {
            assertThrows(java.io.IOException.class, () -> store.setEntry(file, "label", value));
        }
        assertEquals("first value", store.read(file).allEntries().get("label"));
        assertTrue(store.setEntry(file, "label", "\uD83D\uDE00"));
        assertEquals("\uD83D\uDE00", store.read(file).allEntries().get("label"));
    }

    @Test
    public void cancelledDelaysLeaveTheQueueImmediately() throws Exception {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        try {
            scheduler.scheduleAsync(() -> {}, 60000).cancel();
            java.lang.reflect.Field field = RuntimeScheduler.class.getDeclaredField("asyncExecutor");
            field.setAccessible(true);
            java.util.concurrent.ScheduledThreadPoolExecutor executor =
                    (java.util.concurrent.ScheduledThreadPoolExecutor) field.get(scheduler);
            assertTrue(executor.getQueue().isEmpty());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    public void shutdownRejectsNewWorkAndStopsCurrentBatch() {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        StringBuilder calls = new StringBuilder();
        scheduler.scheduleRepeatingTicks(scheduler::shutdown, 0, 1);
        scheduler.scheduleRepeatingTicks(() -> calls.append("late"), 0, 1);
        scheduler.onServerTick();
        scheduler.onServerTick();
        assertEquals("", calls.toString());
        assertThrows(java.util.concurrent.RejectedExecutionException.class,
                () -> scheduler.scheduleRepeatingTicks(() -> {}, 0, 1));
    }

    @Test
    public void rejectedRegistrationsCannotEscapeRollback() throws Exception {
        Path root = tmp.newFolder().toPath();
        dev.mccextensions.api.adapter.AdapterConfig config =
                new dev.mccextensions.api.adapter.AdapterConfig(root, root, false, false, false, null);
        MCCExtensionsRuntime runtime = new MCCExtensionsRuntime(root, root, root, null, false, null, config, null);
        RegistrationTransaction tx = new RegistrationTransaction("demo");
        java.lang.reflect.Method create = MCCExtensionsRuntime.class.getDeclaredMethod(
                "createContext", ExtensionMetadata.class, RegistrationTransaction.class);
        create.setAccessible(true);
        ExtensionMetadata meta = mockExt("demo", "1.0.0", Collections.emptyMap(),
                Collections.emptyList(), Collections.emptyList()).metadata();
        dev.mccextensions.api.ExtensionContext context = (dev.mccextensions.api.ExtensionContext)
                create.invoke(runtime, meta, tx);
        dev.mccextensions.api.service.LifecycleService lifecycle = context.lifecycle();
        tx.rollback();
        assertThrows(IllegalStateException.class, lifecycle::requestShutdown);
        assertThrows(IllegalStateException.class, () -> lifecycle.requestStagedRestore(root, "world", true));
        StringBuilder calls = new StringBuilder();
        assertThrows(IllegalStateException.class, () ->
                context.scheduler().scheduleRepeatingTicks(() -> calls.append("late"), 0, 1));
        assertThrows(IllegalStateException.class, () ->
                context.rules().register(RuleDefinition.bool("lateRule", false).desc("Late").build()));
        runtime.onTickStart(1);
        assertEquals("", calls.toString());
        assertFalse(context.rules().hasRule("lateRule"));
        runtime.onServerStopping("test");
    }

    @Test
    public void lockedCommandsIgnorePresets() throws Exception {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        registry.register("demo", RuleDefinition.commandPermission("commandSample", "ops").desc("test")
                .bugFixDefault("true").creativeDefault("true").survivalDefault("true").build());
        registry.resetToBugFixes(true);
        assertEquals("false", registry.get("commandSample"));
        registry.resetToCreative(true);
        assertEquals("false", registry.get("commandSample"));
        registry.resetToSurvival(true);
        assertEquals("false", registry.get("commandSample"));
        registry.resetToCreative(false);
        assertEquals("true", registry.get("commandSample"));
    }

    @Test
    public void retainMixedEndings() throws Exception {
        Path file = tmp.newFile().toPath();
        String text = "# notes\r\ncount 1\rinactive abc\nother true";
        java.nio.file.Files.write(file, text.getBytes("UTF-8"));
        LosslessCarpetConfStore store = new LosslessCarpetConfStore();
        store.removeEntry(file, "absent");
        assertArrayEquals(text.getBytes("UTF-8"), java.nio.file.Files.readAllBytes(file));
        store.setEntry(file, "count", "2");
        assertArrayEquals(text.replace("count 1", "count 2").getBytes("UTF-8"), java.nio.file.Files.readAllBytes(file));
    }

    @Test
    public void lastCaseVariantWins() throws Exception {
        Path file = tmp.newFile().toPath();
        java.nio.file.Files.write(file, Arrays.asList("count 1", "Count 2", "count 3"));
        LosslessCarpetConfStore.ParsedConf parsed = new LosslessCarpetConfStore().read(file);
        assertEquals(Collections.singletonMap("count", "3"), parsed.allEntries());
        assertEquals(parsed.allEntries(), parsed.activeEntries(k -> k.equalsIgnoreCase("count")));
    }

    @Test
    public void unsubscribeIsIdempotent() throws Exception {
        RuntimeEventBus bus = new RuntimeEventBus();
        int[] calls = {0};
        dev.mccextensions.api.event.EventListener<String> listener = event -> calls[0]++;
        dev.mccextensions.api.event.Subscription sub = bus.subscribe(String.class, listener);
        bus.subscribe(String.class, listener);
        sub.unsubscribe();
        sub.unsubscribe();
        bus.post("test");
        assertEquals(1, calls[0]);
    }

    @Test
    public void shutdownCancelsQueuedWork() throws Exception {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        TaskHandle async = scheduler.scheduleAsync(() -> fail(), 3600000);
        TaskHandle delayed = scheduler.scheduleRepeatingTicks(() -> fail(), 10, 5);
        TaskHandle recurring = scheduler.scheduleRepeatingTicks(() -> {}, 0, 1);
        scheduler.onServerTick();
        scheduler.shutdown();
        assertTrue(async.isCancelled());
        assertTrue(delayed.isCancelled());
        assertTrue(recurring.isCancelled());
    }

    @Test
    public void cancelOnlyAffectedTickTasks() throws Exception {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        try {
            int[] calls = {0};
            TaskHandle recurring = scheduler.scheduleRepeatingTicks(() -> calls[0]++, 0, 1);
            TaskHandle delayed = scheduler.scheduleRepeatingTicks(() -> fail(), 2, 1);
            scheduler.scheduleRepeatingTicks(() -> calls[0]++, 2, 1);
            scheduler.onServerTick();
            recurring.cancel();
            delayed.cancel();
            delayed.cancel();
            scheduler.onServerTick();
            scheduler.onServerTick();
            assertEquals(2, calls[0]);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    public void preserveRecoveryFiles() throws Exception {
        Path file = tmp.newFolder().toPath().resolve("carpet.conf");
        Path recovery = file.resolveSibling("carpet.conf.tmp");
        java.nio.file.Files.write(recovery, new byte[]{7});
        new LosslessCarpetConfStore().setEntry(file, "count", "1");
        assertArrayEquals(new byte[]{7}, java.nio.file.Files.readAllBytes(recovery));
    }

    @Test
    public void bomDoesNotHideLockOrFirstRule() throws Exception {
        Path file = tmp.newFile().toPath();
        LosslessCarpetConfStore store = new LosslessCarpetConfStore();
        java.nio.file.Files.write(file, "\uFEFFlocked\r\ncount 1".getBytes("UTF-8"));
        assertTrue(store.read(file).isLocked());
        assertFalse(store.setEntry(file, "count", "2"));
        assertFalse(store.removeEntry(file, "count"));
        java.nio.file.Files.write(file, "\uFEFFcount 1".getBytes("UTF-8"));
        store.setEntry(file, "count", "2");
        assertArrayEquals("\uFEFFcount 2".getBytes("UTF-8"), java.nio.file.Files.readAllBytes(file));
    }

    @Test
    public void overlappingExportsResolveIndependentlyOfOrder() throws Exception {
        java.net.URL empty = tmp.newFolder().toURI().toURL();
        java.net.URL junit = org.junit.Assert.class.getProtectionDomain().getCodeSource().getLocation();
        try (ExtensionClassLoader broad = new ExtensionClassLoader("broad", empty, null, false, null);
             ExtensionClassLoader specific = new ExtensionClassLoader("specific", junit, null, false, null)) {
            Map<String, ExtensionClassLoader> exports = new java.util.LinkedHashMap<>();
            exports.put("org.", broad);
            exports.put("org.junit.", specific);
            try (ExtensionClassLoader consumer = new ExtensionClassLoader("consumer", empty, null, false, exports)) {
                assertSame(specific, consumer.loadClass("org.junit.Assert").getClassLoader());
            }
            exports.put("org.", specific);
            exports.put("org.junit.", broad);
            try (ExtensionClassLoader consumer = new ExtensionClassLoader("fallback", empty, null, false, exports)) {
                assertSame(specific, consumer.loadClass("org.junit.Assert").getClassLoader());
            }
        }
    }

    @Test
    public void saveAfterShutdownDoesNotReachExtensions() throws Exception {
        Path root = tmp.newFolder().toPath();
        dev.mccextensions.api.adapter.AdapterConfig config =
                new dev.mccextensions.api.adapter.AdapterConfig(root, root, false, false, false, null);
        MCCExtensionsRuntime runtime = new MCCExtensionsRuntime(root, root, root, null, false, null, config, null);
        int[] calls = {0};
        runtime.events().subscribe(dev.mccextensions.api.event.WorldSaveEvent.class, e -> calls[0]++);
        runtime.events().subscribe(dev.mccextensions.api.event.ServerLifecycleEvent.class, e -> calls[0]++);
        runtime.onWorldsSaved();
        runtime.onServerStopping("test");
        runtime.onWorldsSaved();
        assertEquals(2, calls[0]);
        assertThrows(IllegalStateException.class, () -> runtime.events().subscribe(String.class, e -> {}));
    }

    @Test
    public void failedPersistenceLeavesValueAndListenersAlone() throws Exception {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        RuleHandle<Integer> rule = registry.register("demo", RuleDefinition.integer("probe", 1).desc("test").build());
        int[] calls = {0};
        rule.onChange((ctx, before, after) -> calls[0]++);
        assertFalse(registry.set("probe", "5", false, (name, value) -> false));
        assertEquals("1", registry.get("probe"));
        assertEquals(0, calls[0]);
        assertTrue(registry.set("probe", "05", false, (name, value) -> value.equals("5")));
        assertEquals(1, calls[0]);
    }

    @Test
    public void rejectedResetDoesNotEraseSavedDefault() throws Exception {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        registry.register("demo", RuleDefinition.integer("probe", 1).desc("test")
                .validator((ctx, value) -> value == 1 ? ValidationResult.reject("blocked") : ValidationResult.accept()).build());
        assertTrue(registry.set("probe", "5", true));
        assertFalse(registry.set("probe", registry.getDefault("probe", false), false, (name, value) -> {
            fail("Rejected reset reached the file store");
            return true;
        }));
        assertEquals("5", registry.get("probe"));
    }

    @Test
    public void preserveFileMode() throws Exception {
        Path file = tmp.newFile().toPath();
        org.junit.Assume.assumeTrue(java.nio.file.Files.getFileStore(file).supportsFileAttributeView("posix"));
        java.util.Set<java.nio.file.attribute.PosixFilePermission> mode =
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-r-----");
        java.nio.file.Files.setPosixFilePermissions(file, mode);
        LosslessCarpetConfStore store = new LosslessCarpetConfStore();
        store.setEntry(file, "rule", "true");
        assertEquals(mode, java.nio.file.Files.getPosixFilePermissions(file));
        store.removeEntry(file, "rule");
        assertEquals(mode, java.nio.file.Files.getPosixFilePermissions(file));
    }

    @Test
    public void mixedCasePermissionHonorsLock() throws Exception {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        registry.register("demo", RuleDefinition.commandPermission("CommandFoo", "ops").desc("test")
                .creativeDefault("true").build());
        registry.resetToCreative(true);
        assertEquals("false", registry.get("commandfoo"));
        assertEquals("false", registry.getDefault("COMMANDFOO", true));
    }

    @Test
    public void ordinaryCommandPrefixedRulesKeepTypedDefaults() throws Exception {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        registry.register("demo", RuleDefinition.integer("commandLimit", 1).desc("test").creativeDefault("5").build());
        registry.register("demo", RuleDefinition.commandPermission("manage", "ops").desc("test").build());
        registry.register("demo", RuleDefinition.bool("commandFlag", true).desc("test").build());
        registry.set("commandLimit", "3", false);
        registry.resetToVanilla(true);
        assertEquals("1", registry.get("commandLimit"));
        assertEquals("1", registry.getDefault("commandLimit", true));
        assertEquals("false", registry.get("manage"));
        assertEquals("false", registry.get("commandFlag"));
        registry.resetToCreative(true);
        assertEquals("5", registry.get("commandLimit"));
    }

    @Test
    public void shutdownInvalidatesCommittedContext() throws Exception {
        Path root = tmp.newFolder().toPath();
        dev.mccextensions.api.adapter.AdapterConfig config =
                new dev.mccextensions.api.adapter.AdapterConfig(root, root, false, false, false, null);
        MCCExtensionsRuntime runtime = new MCCExtensionsRuntime(root, root, root, null, false, null, config, null);
        RegistrationTransaction tx = new RegistrationTransaction("demo");
        java.lang.reflect.Method create = MCCExtensionsRuntime.class.getDeclaredMethod(
                "createContext", ExtensionMetadata.class, RegistrationTransaction.class);
        create.setAccessible(true);
        ExtensionMetadata meta = mockExt("demo", "1.0.0", Collections.emptyMap(),
                Collections.emptyList(), Collections.emptyList()).metadata();
        dev.mccextensions.api.ExtensionContext context = (dev.mccextensions.api.ExtensionContext)
                create.invoke(runtime, meta, tx);
        tx.commit();
        runtime.onServerStopping("test");
        assertThrows(IllegalStateException.class, () ->
                context.rules().register(RuleDefinition.bool("lateRule", false).desc("Late").build()));
        assertThrows(IllegalStateException.class, context.lifecycle()::requestShutdown);
        assertFalse(context.rules().hasRule("lateRule"));
    }

    @Test
    public void onlyOneConcurrentRuleOwnerWins() throws Exception {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        java.util.concurrent.CyclicBarrier gate = new java.util.concurrent.CyclicBarrier(2);
        registry.setBuiltInRuleChecker(name -> {
            try {
                gate.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return false;
        });
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.function.Function<String, Boolean> register = name -> {
                try {
                    registry.register(name, RuleDefinition.bool(name, true).desc("Test").build());
                    return true;
                } catch (IllegalStateException duplicate) {
                    return false;
                }
            };
            java.util.concurrent.Future<Boolean> first = pool.submit(() -> register.apply("count"));
            java.util.concurrent.Future<Boolean> second = pool.submit(() -> register.apply("Count"));
            assertNotEquals(first.get(), second.get());
            assertTrue(registry.hasExtensionRule("count"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void equalPackageExportsKeepBothProviders() throws Exception {
        java.net.URL empty = tmp.newFolder().toURI().toURL();
        java.net.URL junit = org.junit.Assert.class.getProtectionDomain().getCodeSource().getLocation();
        try (ExtensionClassLoader first = new ExtensionClassLoader("first", empty, null, false, null);
             ExtensionClassLoader second = new ExtensionClassLoader("second", junit, null, false, null)) {
            List<Map.Entry<String, ExtensionClassLoader>> exports = Arrays.asList(
                    new java.util.AbstractMap.SimpleImmutableEntry<>("org.junit.", first),
                    new java.util.AbstractMap.SimpleImmutableEntry<>("org.junit.", second));
            try (ExtensionClassLoader consumer = new ExtensionClassLoader("consumer", empty, null, exports, false)) {
                assertSame(second, consumer.loadClass("org.junit.Assert").getClassLoader());
            }
        }
    }

    @Test
    public void clientFailureDoesNotUndoCommittedValue() {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        registry.register("demo", RuleDefinition.integer("count", 1).desc("Count").build());
        int[] sent = {0};
        registry.setClientNotifier((name, value) -> {
            sent[0]++;
            throw new IllegalStateException("offline");
        });
        assertTrue(registry.set("count", "2", false));
        assertEquals(1, sent[0]);
        assertEquals("2", registry.get("count"));
    }

    @Test
    public void updateAndRemovalPreserveRelativeConfigLink() throws Exception {
        Path dir = tmp.newFolder().toPath();
        Path target = dir.resolve("shared.conf");
        java.nio.file.Files.write(target, "# shared\n".getBytes("UTF-8"));
        Path link = java.nio.file.Files.createSymbolicLink(dir.resolve("carpet.conf"), target.getFileName());
        LosslessCarpetConfStore store = new LosslessCarpetConfStore();
        assertTrue(store.setEntry(link, "label", "updated"));
        assertEquals("updated", store.read(target).allEntries().get("label"));
        assertTrue(store.removeEntry(link, "label"));
        assertEquals(target.getFileName(), java.nio.file.Files.readSymbolicLink(link));
        assertArrayEquals("# shared\n".getBytes("UTF-8"), java.nio.file.Files.readAllBytes(target));
    }

    @Test
    public void malformedRuleNamesLeaveConfigIntact() throws Exception {
        Path file = tmp.newFile().toPath();
        LosslessCarpetConfStore store = new LosslessCarpetConfStore();
        store.setEntry(file, "other", "keep");
        for (String key : Arrays.asList("\uFEFFcount", "\0count", "name\uD800")) {
            assertThrows(java.io.IOException.class, () -> store.setEntry(file, key, "2"));
        }
        assertEquals(Collections.singletonMap("other", "keep"), store.read(file).allEntries());
    }

    @Test
    public void commandLockTakesPrecedenceOverCustomValidators() {
        ExtensionRuleRegistry registry = new ExtensionRuleRegistry();
        registry.register("demo", RuleDefinition.commandPermission("commandDemo", "ops").desc("Command")
                .validator((ctx, value) -> "ops".equals(value) ? ValidationResult.accept()
                        : ValidationResult.reject("ops only")).build());
        assertFalse(registry.set("commandDemo", "false", false));
        registry.resetToVanilla(true);
        assertEquals("false", registry.get("commandDemo"));
        registry.resetToVanilla(false);
        assertEquals("ops", registry.get("commandDemo"));
    }

    @Test
    public void snapshotUsesRegistryCaseRules() throws Exception {
        ExtensionRuleRegistry rules = new ExtensionRuleRegistry();
        rules.register("demo", RuleDefinition.bool("i", true).desc("Latin").build());
        rules.register("demo", RuleDefinition.bool("\u0131", false).desc("Dotless").build());
        assertEquals(2, rules.snapshot().allValues().size());
        assertEquals("true", rules.snapshot().get("I"));
        assertEquals("false", rules.snapshot().get("\u0131"));
    }

    @Test
    public void resetRestoresInitialStateEvenWhenValidatorRejectsIt() throws Exception {
        ExtensionRuleRegistry rules = new ExtensionRuleRegistry();
        rules.register("demo", RuleDefinition.bool("flag", false).desc("Test")
                .validator((ctx, value) -> value ? ValidationResult.accept() : ValidationResult.reject("off")).build());
        assertTrue(rules.set("flag", "true", false));
        assertFalse(rules.set("flag", "false", false));
        rules.resetToVanilla(false);
        assertEquals("false", rules.get("flag"));
    }

    @Test
    public void managementRequiresFullOperatorPermissions() throws Exception {
        Path root = tmp.newFolder().toPath();
        dev.mccextensions.api.adapter.AdapterConfig config =
                new dev.mccextensions.api.adapter.AdapterConfig(root, root, false, false, false, null);
        MCCExtensionsRuntime runtime = new MCCExtensionsRuntime(root, root, root, null, false, null, config, null);
        dev.mccextensions.api.command.CommandSpec command = runtime.adminCommand();
        assertEquals("MCCExtensions", command.name());
        assertEquals(4, command.requiredOpLevel());
        assertTrue(command.aliases().contains("mccextensions"));
    }

    @Test
    public void unloadReleasesCommittedRegistrationsExactlyOnce() {
        RegistrationTransaction tx = new RegistrationTransaction("demo");
        StringBuilder calls = new StringBuilder();
        tx.recordRegistration(() -> calls.append("first"));
        tx.commit();
        tx.recordRegistration(() -> calls.append("last"));
        tx.unload();
        tx.unload();
        assertEquals("lastfirst", calls.toString());
        assertThrows(IllegalStateException.class, tx::ensureActive);
    }

    @Test
    public void reloadRefusesToInterruptActiveWork() throws Exception {
        RuntimeScheduler scheduler = new RuntimeScheduler();
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch finish = new java.util.concurrent.CountDownLatch(1);
        try {
            scheduler.runAsync(() -> {
                started.countDown();
                try { finish.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(scheduler.pauseIfIdle());
        } finally {
            finish.countDown();
            scheduler.shutdown();
        }
    }

    @Test
    public void reloadHonorsLockedCommandsAndSavedRules() throws Exception {
        Path conf = tmp.newFile().toPath();
        java.nio.file.Files.write(conf, Arrays.asList("locked", "commandDemo ops", "count 7", "inactive value"));
        ExtensionRuleRegistry rules = new ExtensionRuleRegistry();
        rules.register("demo", RuleDefinition.commandPermission("commandDemo", "ops").desc("Command").build());
        rules.register("demo", RuleDefinition.integer("count", 1).desc("Count").build());
        rules.applySavedRules(new LosslessCarpetConfStore().read(conf));
        assertEquals("false", rules.get("commandDemo"));
        assertEquals("7", rules.get("count"));
        assertFalse(rules.hasExtensionRule("inactive"));
    }
}
