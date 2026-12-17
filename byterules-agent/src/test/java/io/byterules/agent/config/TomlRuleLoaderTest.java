package io.byterules.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TomlRuleLoaderTest {

    private final TomlRuleLoader loader = new TomlRuleLoader();

    @Test
    void parsesAllTargetTypesDefaultsAndResolvesRelativePaths(@TempDir Path tempDir) throws Exception {
        String toml = String.join("\n",
                "[[rules]]",
                "id = 'exact-rule'",
                "classes = ['java.net.Socket', 'java.net.ServerSocket']",
                "method = 'connect'",
                "handler = 'handlers/SocketGuard.java'",
                "",
                "[[rules]]",
                "id = 'supertype-rule'",
                "enabled = false",
                "supertype = 'java.sql.Statement'",
                "method = 'executeQuery'",
                "when = 'exit'",
                "action = 'block'",
                "message = 'Blocked SQL'",
                "expr = 'args[0] != null'",
                "",
                "[[rules]]",
                "id = 'regex-rule'",
                "class_regex = 'com\\.example\\..*Service'",
                "method = 'transfer'",
                "when = 'BOTH'",
                "action = 'INJECT'",
                "script = 'scripts/check.jexl'"
        );

        Path rulesFile = tempDir.resolve("rules.toml");
        Files.write(rulesFile, toml.getBytes(StandardCharsets.UTF_8));

        RuleConfig config = loader.load(rulesFile, false);
        assertEquals(tempDir.toAbsolutePath().normalize(), config.getBaseDirectory());
        assertFalse(config.isTestModeEnabled());
        assertEquals(3, config.getRules().size());

        RuleDefinition r1 = config.getRules().get(0);
        assertEquals("exact-rule", r1.getId());
        assertTrue(r1.isEnabled());
        assertEquals(Arrays.asList("java.net.Socket", "java.net.ServerSocket"), r1.getTarget().getClasses());
        assertTrue(r1.getTarget().matchesClassName("java.net.Socket"));
        assertFalse(r1.getTarget().matchesClassName("java.lang.String"));
        assertEquals(RuleWhen.ENTRY, r1.getWhen());
        assertEquals(RuleMode.SECURITY, r1.getMode());
        assertEquals(RuleAction.LOG, r1.getAction());
        assertEquals("Rule exact-rule", r1.getEffectiveMessage());
        assertEquals(HandlerSourceType.JAVA_FILE, r1.getHandlerSource().getType());
        assertEquals(
                tempDir.resolve("handlers/SocketGuard.java").toAbsolutePath().normalize(),
                r1.getHandlerSource().getResolvedPath());

        RuleDefinition r2 = config.getRules().get(1);
        assertFalse(r2.isEnabled());
        assertEquals("java.sql.Statement", r2.getTarget().getSupertype());
        assertEquals(RuleWhen.EXIT, r2.getWhen());
        assertEquals(RuleAction.BLOCK, r2.getAction());
        assertEquals("Blocked SQL", r2.getEffectiveMessage());
        assertEquals(HandlerSourceType.JEXL_EXPR, r2.getHandlerSource().getType());
        assertNull(r2.getHandlerSource().getResolvedPath());

        RuleDefinition r3 = config.getRules().get(2);
        assertTrue(r3.getTarget().hasClassRegex());
        assertTrue(r3.getTarget().matchesClassName("com.example.PaymentService"));
        assertFalse(r3.getTarget().matchesClassName("org.other.Service"));
        assertEquals(RuleWhen.BOTH, r3.getWhen());
        assertEquals(RuleAction.INJECT, r3.getAction());
        assertEquals(HandlerSourceType.JEXL_SCRIPT, r3.getHandlerSource().getType());
        assertEquals(
                tempDir.resolve("scripts/check.jexl").toAbsolutePath().normalize(),
                r3.getHandlerSource().getResolvedPath());
    }

    @Test
    void testModeGatingExcludesTestRulesUnlessEnabled(@TempDir Path tempDir) {
        String toml = String.join("\n",
                "[[rules]]",
                "id = 'sec-rule'",
                "classes = ['com.example.App']",
                "method = 'run'",
                "expr = 'true'",
                "",
                "[[rules]]",
                "id = 'test-rule'",
                "classes = ['com.example.App']",
                "method = 'run'",
                "mode = 'TEST'",
                "expr = 'true'"
        );

        RuleConfig defaultConfig = loader.parse(toml, tempDir, false);
        assertEquals(1, defaultConfig.getRules().size());
        assertEquals("sec-rule", defaultConfig.getRules().get(0).getId());

        RuleConfig enabledConfig = loader.parse(toml, tempDir, true);
        assertEquals(2, enabledConfig.getRules().size());
        assertEquals("test-rule", enabledConfig.getRules().get(1).getId());

        String previous = System.getProperty(TomlRuleLoader.TEST_ENABLED_PROPERTY);
        try {
            System.setProperty(TomlRuleLoader.TEST_ENABLED_PROPERTY, "true");
            assertTrue(TomlRuleLoader.isTestModeEnabled());
            RuleConfig propConfig = loader.parse(toml, tempDir);
            assertEquals(2, propConfig.getRules().size());
        } finally {
            if (previous == null) {
                System.clearProperty(TomlRuleLoader.TEST_ENABLED_PROPERTY);
            } else {
                System.setProperty(TomlRuleLoader.TEST_ENABLED_PROPERTY, previous);
            }
        }
    }

    @Test
    void rejectsValidationErrors(@TempDir Path tempDir) {
        assertThrows(RuleConfigException.class, () -> loader.parse("[[rules]\nid = 'x'", tempDir, false));

        String dupIds = String.join("\n",
                "[[rules]]", "id = 'dup'", "classes = ['A']", "method = 'm'", "expr = 'true'",
                "[[rules]]", "id = 'dup'", "classes = ['B']", "method = 'm'", "expr = 'true'"
        );
        RuleConfigException dupEx = assertThrows(RuleConfigException.class, () -> loader.parse(dupIds, tempDir, false));
        assertTrue(dupEx.getMessage().contains("Duplicate rule id 'dup'"));

        String missingTarget = String.join("\n",
                "[[rules]]", "id = 'no-target'", "method = 'm'", "expr = 'true'"
        );
        assertThrows(RuleConfigException.class, () -> loader.parse(missingTarget, tempDir, false));

        String conflicting = String.join("\n",
                "[[rules]]", "id = 'conflict'", "classes = ['A']", "method = 'm'", "handler = 'A.java'", "expr = 'true'"
        );
        assertThrows(RuleConfigException.class, () -> loader.parse(conflicting, tempDir, false));

        String missingSource = String.join("\n",
                "[[rules]]", "id = 'no-source'", "classes = ['A']", "method = 'm'"
        );
        assertThrows(RuleConfigException.class, () -> loader.parse(missingSource, tempDir, false));

        String badEnum = String.join("\n",
                "[[rules]]", "id = 'bad-enum'", "classes = ['A']", "method = 'm'", "when = 'NEVER'", "expr = 'true'"
        );
        assertThrows(RuleConfigException.class, () -> loader.parse(badEnum, tempDir, false));

        String badRegex = String.join("\n",
                "[[rules]]", "id = 'bad-regex'", "class_regex = '[unclosed'", "method = 'm'", "expr = 'true'"
        );
        assertThrows(RuleConfigException.class, () -> loader.parse(badRegex, tempDir, false));

        String unknownKey = String.join("\n",
                "[[rules]]", "id = 'unknown'", "classes = ['A']", "method = 'm'", "expr = 'true'", "extra_key = 123"
        );
        RuleConfigException unknownEx = assertThrows(
                RuleConfigException.class,
                () -> loader.parse(unknownKey, tempDir, false));
        assertNotNull(unknownEx.getMessage());
        assertTrue(unknownEx.getMessage().contains("Unknown key 'extra_key'"));
    }
}
