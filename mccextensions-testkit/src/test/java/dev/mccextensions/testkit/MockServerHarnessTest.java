package dev.mccextensions.testkit;

import dev.mccextensions.api.Extension;
import dev.mccextensions.api.ExtensionContext;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.command.CommandSpec;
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
}
