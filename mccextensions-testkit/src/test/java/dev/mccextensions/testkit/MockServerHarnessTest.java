package dev.mccextensions.testkit;

import dev.mccextensions.api.Extension;
import dev.mccextensions.api.ExtensionContext;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.command.CommandSpec;
import dev.mccextensions.api.event.TickEvent;
import dev.mccextensions.api.service.Scheduler.TaskHandle;
import dev.mccextensions.api.rule.RuleDefinition;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class MockServerHarnessTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void rollsBackOnPartialInitFailure() throws Exception {
        MockServerHarness harness = new MockServerHarness(tmp.newFolder().toPath());
        ExtensionMetadata meta = ExtensionMetadata.parse("{\"schemaVersion\":1,\"id\":\"broken\",\"name\":\"Broken\","
                + "\"version\":\"1.0.0\",\"javaVersion\":8,\"entrypoint\":\"a.B\",\"apiVersion\":\"^1.0.0\"}");
        Extension failing = ctx -> {
            ctx.rules().register(RuleDefinition.bool("leakedRule", false).desc("Should rollback").build());
            ctx.commands().register(CommandSpec.builder("leakedcmd").executor(c -> {}).build());
            throw new IllegalStateException("Boom mid-init");
        };
        try {
            harness.loadExtension(failing, meta);
            fail("Expected IllegalStateException");
        } catch (IllegalStateException expected) {
            assertEquals("Boom mid-init", expected.getMessage());
        }
        assertFalse(harness.hasRule("leakedRule"));
        assertFalse(harness.hasCommand("leakedcmd"));
    }

    private ExtensionMetadata metadata(String id) {
        return ExtensionMetadata.parse("{\"id\":\"" + id + "\",\"name\":\"Example\","
                + "\"version\":\"1.0.0\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\"}");
    }

    @Test
    public void aliasConflictPreservesOriginalCommand() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.loadExtension(c -> c.commands().register(CommandSpec.builder("alpha").executor(x -> {}).build()), metadata("one"));
        assertThrows(IllegalStateException.class, () -> server.loadExtension(c ->
                c.commands().register(CommandSpec.builder("beta").aliases("Alpha").executor(x -> {}).build()), metadata("two")));
        assertTrue(server.hasCommand("alpha"));
        assertFalse(server.hasCommand("beta"));
    }

    @Test
    public void unrelatedLoadsPreserveChangedRules() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.putSavedCarpetConf("counter", "3");
        server.loadExtension(c -> c.rules().register(RuleDefinition.integer("counter", 1).desc("Value").build()), metadata("one"));
        assertEquals("3", server.getRule("counter"));
        server.setRule("counter", "9");
        server.loadExtension(c -> {}, metadata("two"));
        assertEquals("9", server.getRule("counter"));
    }

    @Test
    public void removeMixedCaseDefault() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.putSavedCarpetConf("Count", "8");
        server.loadExtension(c -> c.rules().register(RuleDefinition.integer("count", 1).desc("test").build()), metadata("one"));
        assertTrue(server.removeRuleDefault("count"));
        assertTrue(server.savedCarpetConf().isEmpty());
        assertEquals("1", server.getRule("count"));
    }

    @Test
    public void hideDeniedCompletions() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.loadExtension(c -> {
            c.commands().register(CommandSpec.builder("sample").permissionRule("disabled").executor(x -> {})
                    .completer(x -> java.util.Collections.singletonList("option")).build());
            c.commands().register(CommandSpec.builder("admin").requiredOpLevel(2).executor(x -> {})
                    .completer(x -> java.util.Collections.singletonList("option")).build());
        }, metadata("one"));
        assertTrue(server.completeCommand(null, "sample").isEmpty());
        assertTrue(server.completeCommand(null, "admin").isEmpty());
    }

    @Test
    public void continueAfterListenerFailure() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        int[] calls = {0};
        server.loadExtension(c -> {
            c.events().subscribe(String.class, event -> { throw new IllegalStateException("test"); });
            c.events().subscribe(String.class, event -> calls[0]++);
        }, metadata("one"));
        server.fireEvent("event");
        assertEquals(1, calls[0]);
    }

    @Test
    public void shutdownAllowsReload() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        int[] calls = {0};
        Extension extension = c -> {
            c.rules().register(RuleDefinition.bool("flag", false).desc("test").build());
            c.commands().register(CommandSpec.builder("sample").aliases("alias").executor(x -> {}).build());
            c.events().subscribe(String.class, e -> calls[0]++);
        };
        server.loadExtension(extension, metadata("one"));
        server.shutdownExtension(extension);
        assertFalse(server.hasCommand("sample"));
        assertFalse(server.hasCommand("alias"));
        assertFalse(server.hasRule("flag"));
        server.loadExtension(extension, metadata("one"));
        server.fireEvent("event");
        assertEquals(1, calls[0]);
    }

    @Test
    public void ruleCallbackFailureSemantics() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        int[] calls = {0};
        server.loadExtension(c -> {
            c.rules().register(RuleDefinition.bool("validate", true).desc("test")
                    .validator((ctx, value) -> { throw new IllegalStateException("validator"); }).build());
            dev.mccextensions.api.rule.RuleHandle<Boolean> rule =
                    c.rules().register(RuleDefinition.bool("observe", true).desc("test").build());
            rule.onChange((ctx, old, value) -> { throw new IllegalStateException("observer"); });
            rule.onChange((ctx, old, value) -> calls[0]++);
        }, metadata("one"));
        assertFalse(server.setRule("validate", "false"));
        assertEquals("true", server.getRule("validate"));
        assertTrue(server.setRule("observe", "false"));
        assertEquals("false", server.getRule("observe"));
        assertEquals(1, calls[0]);
    }

    @Test
    public void invalidateOldExtensionContexts() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        ExtensionContext[] held = new ExtensionContext[1];
        Extension demo = ctx -> held[0] = ctx;
        server.loadExtension(demo, metadata("one"));
        ExtensionContext old = held[0];
        server.shutdownExtension(demo);
        server.loadExtension(demo, metadata("one"));
        assertThrows(IllegalStateException.class, () ->
                old.rules().register(RuleDefinition.bool("ghost", true).desc("test").build()));
        assertThrows(IllegalStateException.class, () -> old.events().subscribe(String.class, e -> {}));
        assertThrows(IllegalStateException.class, () -> old.scheduler().runAsync(() -> fail()));
        assertThrows(IllegalStateException.class, () -> server.loadExtension(ctx -> {
            held[0] = ctx;
            throw new IllegalStateException("rollback");
        }, metadata("two")));
        assertThrows(IllegalStateException.class, () ->
                held[0].commands().register(CommandSpec.builder("ghost").executor(c -> {}).build()));
        assertFalse(server.hasRule("ghost"));
        assertFalse(server.hasCommand("ghost"));
    }

    @Test
    public void rejectInvalidTickPeriods() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.loadExtension(ctx -> {
            for (int period : new int[]{-1, 0}) {
                assertThrows(IllegalArgumentException.class, () ->
                        ctx.scheduler().scheduleRepeatingTicks(() -> {}, 0, period));
            }
            assertNotNull(ctx.scheduler().scheduleRepeatingTicks(() -> {}, 0, 1));
        }, metadata("one"));
    }

    @Test
    public void failedRunnableReturnsFuture() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.loadExtension(ctx -> {
            RuntimeException failure = new IllegalStateException("task");
            java.util.concurrent.Future<?> future = ctx.server().runOnMainThread(() -> { throw failure; });
            assertSame(failure, assertThrows(java.util.concurrent.ExecutionException.class, future::get).getCause());
        }, metadata("one"));
    }

    @Test
    public void missingCapabilitiesPreventInitialization() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        ExtensionMetadata meta = ExtensionMetadata.parse("{\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0.0\","
                + "\"entrypoint\":\"a.B\",\"apiVersion\":\"*\",\"capabilities\":{\"required\":[\"missing\"]}}");
        assertThrows(IllegalStateException.class, () -> server.loadExtension(ctx -> fail(), meta));
        server.registerCapability("missing", String.class, "ok");
        assertTrue(server.loadExtension(ctx -> {}, meta));
    }

    @Test
    public void tickCapabilityAvailable() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.loadExtension(ctx -> assertTrue(ctx.capabilities().has("events.tick")), metadata("one"));
    }

    @Test
    public void rejectUnpersistableDefaultsBeforeMutation() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.loadExtension(ctx -> ctx.rules().register(RuleDefinition.string("label", "old").desc("test").build()), metadata("one"));
        for (String value : new String[]{"", " padded ", "multi\nline"}) {
            assertFalse(server.setRuleDefault("label", value));
            assertEquals("old", server.getRule("label"));
            assertTrue(server.savedCarpetConf().isEmpty());
        }
        assertTrue(server.setRule("label", " padded "));
    }

    @Test
    public void trackLiveIds() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        Extension first = ctx -> {};
        server.loadExtension(first, metadata("one"));
        assertThrows(IllegalStateException.class, () -> server.loadExtension(ctx -> fail(), metadata("one")));
        server.shutdownExtension(first);
        assertThrows(IllegalStateException.class, () ->
                server.loadExtension(ctx -> { throw new IllegalStateException("failed"); }, metadata("one")));
        assertTrue(server.loadExtension(ctx -> {}, metadata("one")));
    }

    @Test
    public void lifecycleFollowsCallbacksWithoutDuplicateEvents() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        StringBuilder calls = new StringBuilder();
        Extension first = new Extension() {
            public void onInitialize(ExtensionContext ctx) {
                ctx.events().subscribe(dev.mccextensions.api.event.ServerLifecycleEvent.class,
                        event -> calls.append(event.stage()).append(' '));
            }
            public void onServerLoaded(dev.mccextensions.api.ServerContext ctx) { calls.append("server "); }
            public void onWorldsLoaded(dev.mccextensions.api.WorldContext ctx) { calls.append("worlds "); }
            public void onShutdown(dev.mccextensions.api.ShutdownContext ctx) { calls.append("stop"); }
        };
        server.loadExtension(first, metadata("one"));
        server.loadExtension(ctx -> {}, metadata("two"));
        server.shutdownExtension(first);
        assertEquals("server SERVER_LOADED worlds WORLDS_LOADED SHUTTING_DOWN stop", calls.toString());
    }

    @Test
    public void rolledBackLifecycleCannotStopServer() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        ExtensionContext[] saved = {null};
        assertThrows(IllegalStateException.class, () -> server.loadExtension(ctx -> {
            saved[0] = ctx;
            throw new IllegalStateException("failed");
        }, metadata("one")));
        assertThrows(IllegalStateException.class, () -> saved[0].lifecycle().requestShutdown());
        assertThrows(IllegalStateException.class, () ->
                saved[0].lifecycle().requestStagedRestore(tmp.getRoot().toPath(), "world", true));
        assertFalse(server.isShutdownRequested());
        assertNull(server.lastStagedRestoreArchive());
    }

    @Test
    public void reentrantShutdownRunsOnceAndBlocksLateWork() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        int[] calls = {0};
        Extension extension = new Extension() {
            private ExtensionContext context;
            public void onInitialize(ExtensionContext ctx) { context = ctx; }
            public void onShutdown(dev.mccextensions.api.ShutdownContext ctx) {
                if (++calls[0] == 1) server.shutdownExtension(this);
                assertThrows(IllegalStateException.class, () -> context.scheduler().runAsync(() -> {}));
            }
        };
        server.loadExtension(extension, metadata("demo"));
        server.shutdownExtension(extension);
        assertEquals(1, calls[0]);
    }

    @Test
    public void repeatingTasksRunBeforeStartEventsUntilCancelledOrUnloaded() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        StringBuilder order = new StringBuilder();
        TaskHandle[] tasks = new TaskHandle[2];
        Extension ext = ctx -> {
            tasks[0] = ctx.scheduler().scheduleRepeatingTicks(() -> order.append('a'), 1, 2);
            tasks[1] = ctx.scheduler().scheduleRepeatingTicks(() -> order.append('b'), 0, 1);
            ctx.events().subscribe(TickEvent.class, event -> order.append('|'));
        };
        server.loadExtension(ext, metadata("demo"));
        server.fireEvent(new TickEvent(1, TickEvent.Phase.START));
        server.fireEvent(new TickEvent(1, TickEvent.Phase.END));
        tasks[1].cancel();
        for (int i = 2; i <= 4; i++) server.fireEvent(new TickEvent(i, TickEvent.Phase.START));
        server.shutdownExtension(ext);
        server.fireEvent(new TickEvent(5, TickEvent.Phase.START));
        assertEquals("b||a||a|", order.toString());
        assertTrue(tasks[0].isCancelled());
    }

    @Test
    public void delayedTasksFollowVirtualTimeAndOwnership() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        StringBuilder calls = new StringBuilder();
        Extension ext = ctx -> {
            ctx.scheduler().scheduleAsync(() -> calls.append('z'), 20);
            ctx.scheduler().scheduleAsync(() -> calls.append('x'), 1).cancel();
            ctx.scheduler().scheduleAsync(() -> {
                calls.append('a');
                ctx.scheduler().scheduleAsync(() -> calls.append('c'), 2);
            }, 5);
            ctx.scheduler().scheduleAsync(() -> calls.append('b'), 5);
        };
        server.loadExtension(ext, metadata("demo"));
        server.advanceTimeMillis(4);
        assertEquals("", calls.toString());
        server.advanceTimeMillis(3);
        assertEquals("abc", calls.toString());
        server.shutdownExtension(ext);
        server.advanceTimeMillis(20);
        assertEquals("abc", calls.toString());
        assertThrows(IllegalArgumentException.class, () -> server.advanceTimeMillis(-1));
    }

    @Test
    public void listenersSeeCommittedDefaultsAndCannotOverwriteThemWithLiveChanges() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        StringBuilder seen = new StringBuilder();
        server.loadExtension(ctx -> ctx.rules().register(RuleDefinition.integer("count", 1).desc("Count").build())
                .onChange((change, old, value) -> {
                    seen.append(server.savedCarpetConf().get("count")).append(' ');
                    if (value == 2) server.setRule("count", "3");
                }), metadata("demo"));
        assertTrue(server.setRuleDefault("count", "2"));
        assertEquals("2", server.savedCarpetConf().get("count"));
        assertEquals("3", server.getRule("count"));
        assertTrue(server.removeRuleDefault("count"));
        assertEquals("2 2 null ", seen.toString());
    }

    @Test
    public void savedRuleCallbacksMayAddMoreDefaults() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        server.putSavedCarpetConf("alpha", "2").putSavedCarpetConf("beta", "3");
        server.loadExtension(ctx -> {
            ctx.rules().register(RuleDefinition.integer("alpha", 1).desc("Alpha").build())
                    .onChange((change, old, value) -> server.putSavedCarpetConf("other", "4"));
            ctx.rules().register(RuleDefinition.integer("beta", 1).desc("Beta").build());
        }, metadata("demo"));
        assertEquals("3", server.getRule("beta"));
        assertEquals("4", server.savedCarpetConf().get("other"));
    }

    @Test
    public void observerFailuresDoNotRollbackSuccessfulInitialization() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        StringBuilder calls = new StringBuilder();
        Extension ext = new Extension() {
            public void onInitialize(ExtensionContext ctx) {
                ctx.rules().register(RuleDefinition.bool("active", true).desc("Active").build());
            }
            public void onRulesApplied(dev.mccextensions.api.RuleSnapshot snapshot) {
                calls.append('r');
                throw new IllegalStateException("rules");
            }
            public void onServerLoaded(dev.mccextensions.api.ServerContext ctx) {
                calls.append('s');
                throw new IllegalStateException("server");
            }
            public void onWorldsLoaded(dev.mccextensions.api.WorldContext ctx) {
                calls.append('w');
                throw new IllegalStateException("worlds");
            }
        };
        assertTrue(server.loadExtension(ext, metadata("demo")));
        assertEquals("rsw", calls.toString());
        assertTrue(server.hasRule("active"));
        server.shutdownExtension(ext);
        assertFalse(server.hasRule("active"));
    }

    @Test
    public void nestedAdvanceCannotRewindVirtualTime() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        StringBuilder calls = new StringBuilder();
        server.loadExtension(ctx -> {
            ctx.scheduler().scheduleAsync(() -> server.advanceTimeMillis(20), 2);
            ctx.scheduler().scheduleAsync(() -> calls.append('a'), 20);
            ctx.scheduler().scheduleAsync(() -> calls.append('b'), 23);
        }, metadata("demo"));
        server.advanceTimeMillis(5);
        assertEquals("a", calls.toString());
        server.advanceTimeMillis(1);
        assertEquals("ab", calls.toString());
    }

    @Test
    public void shutdownDuringInitEndsLoad() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        StringBuilder calls = new StringBuilder();
        Extension ext = new Extension() {
            public void onInitialize(ExtensionContext ctx) { server.shutdownExtension(this); }
            public void onServerLoaded(dev.mccextensions.api.ServerContext ctx) { calls.append("loaded"); }
        };
        assertFalse(server.loadExtension(ext, metadata("demo")));
        assertEquals("", calls.toString());
        assertTrue(server.loadExtension(ctx -> {}, metadata("demo")));
    }

    @Test
    public void checksApiRangeBeforeInitialization() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        ExtensionMetadata meta = ExtensionMetadata.parse("{\"id\":\"demo\",\"name\":\"Test\","
                + "\"version\":\"1.0.0\",\"entrypoint\":\"a.B\",\"apiVersion\":\"99.0.0\"}");
        assertThrows(IllegalStateException.class, () -> server.loadExtension(ctx -> fail(), meta));
    }

    @Test
    public void matchesAdapterIdentityAndVersion() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        ExtensionMetadata meta = ExtensionMetadata.parse("{\"id\":\"demo\",\"name\":\"Test\","
                + "\"version\":\"1.0.0\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\",\"adapters\":{\"other\":\"^2.0.0\"}}");
        assertThrows(IllegalStateException.class, () -> server.loadExtension(ctx -> fail(), meta));
        server.setServerIdentity("Carpet", "other");
        assertThrows(IllegalStateException.class, () -> server.loadExtension(ctx -> fail(), meta));
        server.setServerIdentity("Carpet", "other", "2.1.0");
        assertTrue(server.loadExtension(ctx -> {}, meta));
    }

    @Test
    public void asyncFailureDoesNotRollbackInitialization() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        assertTrue(server.loadExtension(ctx -> ctx.scheduler().runAsync(() -> {
            throw new IllegalStateException("task");
        }), metadata("demo")));
    }

    @Test
    public void shutdownFailureStillReleasesIdentity() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        Extension ext = new Extension() {
            public void onInitialize(ExtensionContext ctx) {}
            public void onShutdown(dev.mccextensions.api.ShutdownContext ctx) { throw new IllegalStateException(); }
        };
        server.loadExtension(ext, metadata("demo"));
        server.shutdownExtension(ext);
        assertTrue(server.loadExtension(ctx -> {}, metadata("demo")));
    }

    @Test
    public void equalDeadlinesKeepRegistrationOrder() throws Exception {
        MockServerHarness server = new MockServerHarness(tmp.newFolder().toPath());
        java.util.List<Integer> order = new java.util.ArrayList<>();
        server.loadExtension(ctx -> {
            for (int i = 0; i < 1000; i++) {
                int value = i;
                ctx.scheduler().scheduleAsync(() -> order.add(value), 10);
            }
        }, metadata("demo"));
        server.advanceTimeMillis(10);
        assertEquals(1000, order.size());
        for (int i = 0; i < order.size(); i++) assertEquals(i, order.get(i).intValue());
    }
}
