package dev.mccextensions.api;

import dev.mccextensions.api.rule.RuleCategoryTag;
import dev.mccextensions.api.rule.RuleDefinition;
import org.junit.Test;

import static org.junit.Assert.*;

public class ApiCoreTest {
    private enum CaseMode { ON, on }

    @Test
    public void semVerRangeMatching() {
        SemVer v = SemVer.parse("1.2.3");
        assertTrue(v.satisfies("^1.0.0"));
        assertTrue(v.satisfies(">=1.0.0 <2.0.0"));
        assertTrue(v.satisfies("~1.2.0"));
        assertFalse(v.satisfies("^2.0.0"));
        assertFalse(v.satisfies("<1.2.3"));
        assertTrue(SemVer.parse("0.2.5").satisfies("^0.2.0"));
        assertFalse(SemVer.parse("0.3.0").satisfies("^0.2.0"));
    }

    @Test
    public void metadataParsingAndValidation() {
        String json = "{"
                + "\"schemaVersion\": 1,"
                + "\"id\": \"chatbridge\","
                + "\"name\": \"ChatBridge\","
                + "\"version\": \"1.0.0\","
                + "\"javaVersion\": 8,"
                + "\"entrypoint\": \"com.example.ChatBridge\","
                + "\"apiVersion\": \"^1.0.0\","
                + "\"capabilities\": {\"required\": [\"carpet.rules\", \"commands\"]},"
                + "\"adapters\": {\"kisde-carpet-1.12.2\": \">=1.0.0 <2.0.0\"}"
                + "}";
        ExtensionMetadata meta = ExtensionMetadata.parse(json);
        assertEquals("chatbridge", meta.id());
        assertEquals(SemVer.parse("1.0.0"), meta.semVer());
        assertEquals(2, meta.capabilities().required().size());
    }

    @Test(expected = IllegalArgumentException.class)
    public void metadataRejectsNonJava8() {
        String json = "{\"schemaVersion\":1,\"id\":\"bad\",\"name\":\"Bad\",\"version\":\"1.0.0\","
                + "\"javaVersion\":17,\"entrypoint\":\"a.B\",\"apiVersion\":\"^1.0.0\"}";
        ExtensionMetadata.parse(json);
    }

    @Test
    public void ruleDefinitionEnforcesDefaultInOptions() {
        RuleDefinition<Integer> valid = RuleDefinition.integer("backupSlots", 5)
                .desc("Number of backup slots")
                .categories(RuleCategoryTag.FEATURE)
                .options(3, 5, 10)
                .build();
        assertEquals(Integer.valueOf(5), valid.defaultValue());
        assertEquals(3, valid.options().size());

        try {
            RuleDefinition.integer("brokenRule", 7)
                    .desc("Broken options")
                    .options(1, 2, 3)
                    .build();
            fail("Expected IllegalArgumentException when default is not in options");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Carpet Client"));
        }
    }

    @Test
    public void commandPermissionRuleDefaultsAndValidation() {
        RuleDefinition<String> rule = RuleDefinition.commandPermission("commandDemo", "ops")
                .desc("Demo command permission")
                .build();
        assertTrue(rule.validator().validate(null, "true").isValid());
        assertTrue(rule.validator().validate(null, "ops").isValid());
        assertTrue(rule.validator().validate(null, "2").isValid());
        assertFalse(rule.validator().validate(null, "admin").isValid());
    }

    @Test
    public void comparesPrereleaseIdentifiers() {
        assertTrue(SemVer.parse("1.0.0-rc.10").satisfies(">1.0.0-rc.2"));
        assertTrue(SemVer.parse("1.0.0-a").satisfies(">1.0.0-99999999999999999999"));
        assertTrue(SemVer.parse("1.0.0-a.1").satisfies(">1.0.0-a"));
    }

    @Test
    public void rejectsMalformedVersions() {
        for (String value : new String[]{"01.0.0", "1.0.0-rc..2", "1.0.0-01", "1.0.0+build."}) {
            assertThrows(IllegalArgumentException.class, () -> SemVer.parse(value));
        }
        assertEquals("1.0.0+01", SemVer.parse("1.0.0+01").toString());
    }

    @Test
    public void checksEveryRangeAlternative() {
        for (String range : new String[]{"|| >=99.0.0", "* ||", "* || invalid", ">2.0.0 invalid"}) {
            assertThrows(IllegalArgumentException.class, () -> SemVer.parse("1.0.0").satisfies(range));
        }
    }

    @Test
    public void rejectInvalidPresets() throws Exception {
        assertThrows(IllegalArgumentException.class, () ->
                RuleDefinition.integer("count", 1).desc("test").creativeDefault("oops").build());
        assertThrows(IllegalArgumentException.class, () ->
                RuleDefinition.bool("flag", true).desc("test").survivalDefault("yes").build());
    }

    @Test
    public void rejectUnpersistableNames() throws Exception {
        for (String name : new String[]{"#private", "a\tb", "a\nb", "\uFEFFcount", "\0count", "name\uD800"}) {
            assertThrows(IllegalArgumentException.class, () -> RuleDefinition.bool(name, true).desc("test").build());
        }
    }

    @Test
    public void validateRangesEvenWhenProviderAbsent() throws Exception {
        String prefix = "{\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0.0\",\"entrypoint\":\"a.B\",";
        for (String fields : new String[]{"\"apiVersion\":\"oops\"",
                "\"apiVersion\":\"*\",\"adapters\":{\"demo\":\"oops\"}",
                "\"apiVersion\":\"*\",\"dependencies\":{\"required\":{\"invalid id\":\"*\"}}",
                "\"apiVersion\":\"*\",\"dependencies\":{\"optional\":{\"UPPER\":\"*\"}}",
                "\"apiVersion\":\"*\",\"dependencies\":{\"optional\":{\"other\":\"bad\"}}",
                "\"apiVersion\":\"*\",\"dependencies\":{\"required\":{\"other\":null}}"}) {
            assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(prefix + fields + "}"));
        }
    }

    @Test
    public void validatePackageExports() throws Exception {
        String prefix = "{\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0.0\",\"entrypoint\":\"a.B\",";
        String json = prefix + "\"apiVersion\":\"*\",\"exports\":[";
        for (String pkg : new String[]{"null", "\"a..b\"", "\" \"", "\"/bad\""}) {
            assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(json + pkg + "]}"));
        }
        ExtensionMetadata.parse(json + "\"example.api\",\"other.api.\"]}");
    }

    @Test
    public void maxVersionRanges() throws Exception {
        assertTrue(SemVer.parse("2147483647.0.0").satisfies("^2147483647.0.0"));
        assertTrue(SemVer.parse("0.2147483647.1").satisfies("^0.2147483647.0"));
        assertTrue(SemVer.parse("0.0.2147483647").satisfies("^0.0.2147483647"));
        assertTrue(SemVer.parse("1.2147483647.0").satisfies("~1.2147483647.0"));
        assertFalse(SemVer.parse("2.0.0").satisfies("~1.2147483647.0"));
    }

    @Test
    public void invalidCommandTokens() throws Exception {
        for (String token : new String[]{null, "", "two words", "two\twords", "a\nb"}) {
            assertThrows(IllegalArgumentException.class, () -> dev.mccextensions.api.command.CommandSpec.builder(token));
            assertThrows(IllegalArgumentException.class, () ->
                    dev.mccextensions.api.command.CommandSpec.builder("sample").aliases(token));
        }
    }

    @Test
    public void caseDistinctEnumsRoundTrip() throws Exception {
        for (CaseMode value : CaseMode.values()) {
            assertSame(value, RuleDefinition.parseValue(CaseMode.class, RuleDefinition.formatValue(value)));
        }
        assertSame(CaseMode.ON, RuleDefinition.parseValue(CaseMode.class, "On"));
    }

    @Test
    public void nullRuleCategoryRejected() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> RuleDefinition.bool("flag", true)
                .categories(RuleCategoryTag.FEATURE, null).desc("test").build());
    }

    @Test
    public void permissionPresetValidation() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> RuleDefinition.commandPermission("demo", "ops")
                .desc("test").creativeDefault("bad").build());
        assertThrows(IllegalArgumentException.class, () -> RuleDefinition.commandPermission("demo", "ops")
                .desc("test").bugFixDefault("5").build());
        RuleDefinition.commandPermission("demo", "ops").desc("test").survivalDefault("0").build();
        RuleDefinition.string("demo", "test").desc("test").creativeDefault("other").build();
    }

    @Test
    public void requireNamedEntrypointPackage() {
        String json = "{\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0.0\","
                + "\"apiVersion\":\"*\",\"entrypoint\":\"RootExt\"}";
        assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(json));
        assertEquals("demo.RootExt", ExtensionMetadata.parse(json.replace("RootExt", "demo.RootExt")).entrypoint());
    }

    @Test
    public void permissionValidatorsMayOnlyNarrowAllowedLevels() {
        RuleDefinition<String> rule = RuleDefinition.commandPermission("commandDemo", "ops").desc("Test")
                .validator((ctx, value) -> "0".equals(value)
                        ? dev.mccextensions.api.rule.ValidationResult.reject("Disabled")
                        : dev.mccextensions.api.rule.ValidationResult.accept()).build();
        assertFalse(rule.validator().validate(null, "invalid").isValid());
        assertFalse(rule.validator().validate(null, "0").isValid());
        assertTrue(rule.validator().validate(null, "ops").isValid());
    }

    @Test
    public void rejectNullVersionsButKeepOmittedDefaults() {
        String base = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\"";
        ExtensionMetadata meta = ExtensionMetadata.parse(base + "}");
        assertEquals(1, meta.schemaVersion());
        assertEquals(8, meta.javaVersion());
        for (String field : new String[]{"schemaVersion", "javaVersion"}) {
            assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(base + ",\"" + field + "\":null}"));
        }
    }

    @Test
    public void conflictsMustNameValidExtensions() {
        String base = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\","
                + "\"apiVersion\":\"*\",\"conflicts\":[";
        for (String invalid : new String[]{"null", "\"Bad Id\"", "\"\""}) {
            assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(base + invalid + "]}"));
        }
        assertEquals("another", ExtensionMetadata.parse(base + "\"another\"]}").conflicts().get(0));
    }

    @Test
    public void rejectSelfDependenciesBeforeGraphResolution() {
        for (String kind : new String[]{"required", "optional"}) {
            String json = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\","
                    + "\"apiVersion\":\"*\",\"dependencies\":{\"" + kind + "\":{\"demo\":\"*\"}}}";
            assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(json));
        }
    }

    @Test
    public void rejectsImpossiblePermissionOptions() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> RuleDefinition.commandPermission("cmd", "ops")
                .desc("Test").options("ops", "junk").build());
    }

    @Test
    public void rejectsNullOption() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> RuleDefinition.string("text", "ok")
                .desc("Test").options("ok", null).build());
    }

    @Test
    public void rejectsDuplicateMetadataFields() throws Exception {
        String base = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\",";
        assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(base + "\"id\":\"second\"}"));
    }

    @Test
    public void rejectsSingleQuotedMetadata() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(
                "{'id':'demo','version':'1.0.0','name':'Demo','entrypoint':'a.B','apiVersion':'*'}"));
    }

    @Test
    public void rejectsNullCapability() throws Exception {
        String base = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\",";
        assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(base + "\"capabilities\":{\"required\":[null]}}"));
    }

    @Test
    public void rejectsRepeatedSlots() throws Exception {
        String base = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\",";
        assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(base + "\"exclusiveSlots\":[\"demo\",\"demo\"]}"));
    }

    @Test
    public void rejectsNullSlots() throws Exception {
        String base = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\",";
        assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(base + "\"exclusiveSlots\":[null]}"));
    }

    @Test
    public void rejectsSelfConflict() throws Exception {
        String base = "{\"id\":\"demo\",\"version\":\"1.0.0\",\"name\":\"Demo\",\"entrypoint\":\"a.B\",\"apiVersion\":\"*\",";
        assertThrows(IllegalArgumentException.class, () -> ExtensionMetadata.parse(base + "\"conflicts\":[\"demo\"]}"));
    }
}
