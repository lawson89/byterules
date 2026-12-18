package io.byterules.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleLoaderTest {

    private final BundleLoader loader = new BundleLoader();

    @Test
    void parsesFullBundleMetadataDefaultsAndRuleOverrides(@TempDir Path tempDir) throws Exception {
        Path bundleDir = tempDir.resolve("owasp-bundle");
        Files.createDirectories(bundleDir);
        Path iconFile = bundleDir.resolve("icon.svg");
        Files.write(iconFile, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8));

        String toml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.security.owasp'",
                "name = 'OWASP Guardrails'",
                "version = '1.2.3'",
                "description = 'Core OWASP runtime checks'",
                "category = 'security'",
                "tags = ['owasp', 'sql', 'runtime']",
                "author = 'ByteRules Team'",
                "date = 2026-12-18",
                "license = 'Apache-2.0'",
                "url = 'https://byterules.io/bundles/owasp'",
                "repository = 'https://github.com/byterules/bundles'",
                "icon = 'icon.svg'",
                "enabled = true",
                "default_mode = 'TEST'",
                "default_action = 'BLOCK'",
                "",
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
                "mode = 'SECURITY'",
                "action = 'AUDIT'",
                "message = 'Audited SQL'",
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

        Path manifest = bundleDir.resolve(BundleLoader.MANIFEST_FILE_NAME);
        Files.write(manifest, toml.getBytes(StandardCharsets.UTF_8));

        RuleBundle bundle = loader.loadBundle(bundleDir, true);
        assertEquals(bundleDir.toAbsolutePath().normalize(), bundle.getBaseDirectory());
        assertEquals(manifest.toAbsolutePath().normalize(), bundle.getManifestFile());

        BundleMetadata meta = bundle.getMetadata();
        assertEquals("io.byterules.security.owasp", meta.getId());
        assertEquals("OWASP Guardrails", meta.getName());
        assertEquals("1.2.3", meta.getVersion());
        assertEquals("Core OWASP runtime checks", meta.getDescription());
        assertEquals("security", meta.getCategory());
        assertEquals(Arrays.asList("owasp", "sql", "runtime"), meta.getTags());
        assertEquals("ByteRules Team", meta.getAuthor());
        assertEquals("2026-12-18", meta.getDate());
        assertEquals("Apache-2.0", meta.getLicense());
        assertEquals("https://byterules.io/bundles/owasp", meta.getUrl());
        assertEquals("https://github.com/byterules/bundles", meta.getRepository());
        assertEquals("icon.svg", meta.getIcon());
        assertEquals(iconFile.toAbsolutePath().normalize(), meta.getIconPath());
        assertTrue(meta.findIconPath().isPresent());
        assertTrue(meta.isEnabled());
        assertEquals(RuleMode.TEST, meta.getDefaultMode());
        assertEquals(RuleAction.BLOCK, meta.getDefaultAction());
        assertEquals(RuleAction.BLOCK, meta.getEffectiveDefaultAction());

        assertEquals(3, bundle.getRules().size());

        RuleDefinition r1 = bundle.getRules().get(0);
        assertEquals("io.byterules.security.owasp", r1.getBundleId());
        assertEquals("exact-rule", r1.getId());
        assertEquals("io.byterules.security.owasp:exact-rule", r1.getQualifiedId());
        assertTrue(r1.isEnabled());
        assertEquals(Arrays.asList("java.net.Socket", "java.net.ServerSocket"), r1.getTarget().getClasses());
        assertEquals(RuleWhen.ENTRY, r1.getWhen());
        assertEquals(RuleMode.TEST, r1.getMode());
        assertEquals(RuleAction.BLOCK, r1.getAction());
        assertEquals("Rule io.byterules.security.owasp:exact-rule", r1.getEffectiveMessage());
        assertEquals(HandlerSourceType.JAVA_FILE, r1.getHandlerSource().getType());
        assertEquals(
                bundleDir.resolve("handlers/SocketGuard.java").toAbsolutePath().normalize(),
                r1.getHandlerSource().getResolvedPath());

        RuleDefinition r2 = bundle.getRules().get(1);
        assertFalse(r2.isEnabled());
        assertEquals("java.sql.Statement", r2.getTarget().getSupertype());
        assertEquals(RuleWhen.EXIT, r2.getWhen());
        assertEquals(RuleMode.SECURITY, r2.getMode());
        assertEquals(RuleAction.AUDIT, r2.getAction());
        assertEquals("Audited SQL", r2.getEffectiveMessage());
        assertEquals(HandlerSourceType.JEXL_EXPR, r2.getHandlerSource().getType());
        assertNull(r2.getHandlerSource().getResolvedPath());

        RuleDefinition r3 = bundle.getRules().get(2);
        assertTrue(r3.getTarget().hasClassRegex());
        assertTrue(r3.getTarget().matchesClassName("com.example.PaymentService"));
        assertFalse(r3.getTarget().matchesClassName("org.other.Service"));
        assertEquals(RuleWhen.BOTH, r3.getWhen());
        assertEquals(RuleMode.TEST, r3.getMode());
        assertEquals(RuleAction.INJECT, r3.getAction());
        assertEquals(HandlerSourceType.JEXL_SCRIPT, r3.getHandlerSource().getType());
        assertEquals(
                bundleDir.resolve("scripts/check.jexl").toAbsolutePath().normalize(),
                r3.getHandlerSource().getResolvedPath());
    }

    @Test
    void defaultsActionToAuditModeToSecurityAndSupportsStringDate(@TempDir Path tempDir) {
        String toml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.minimal'",
                "name = 'Minimal'",
                "version = '0.1.0'",
                "date = '2026-12-18'",
                "",
                "[[rules]]",
                "id = 'r1'",
                "classes = ['com.example.App']",
                "method = 'run'",
                "expr = 'true'"
        );

        RuleBundle bundle = loader.parseBundle(toml, tempDir, false);
        BundleMetadata meta = bundle.getMetadata();
        assertEquals("2026-12-18", meta.getDate());
        assertTrue(meta.isEnabled());
        assertEquals(RuleMode.SECURITY, meta.getDefaultMode());
        assertNull(meta.getDefaultAction());
        assertEquals(RuleAction.AUDIT, meta.getEffectiveDefaultAction());
        assertFalse(meta.findIconPath().isPresent());

        RuleDefinition rule = bundle.getRules().get(0);
        assertEquals(RuleMode.SECURITY, rule.getMode());
        assertEquals(RuleAction.AUDIT, rule.getAction());
    }

    @Test
    void testModeGatingExcludesTestRulesUnlessEnabled(@TempDir Path tempDir) {
        String toml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.gating'",
                "name = 'Gating'",
                "version = '1.0.0'",
                "",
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

        RuleBundle prodBundle = loader.parseBundle(toml, tempDir, false);
        assertEquals(1, prodBundle.getRules().size());
        assertEquals("sec-rule", prodBundle.getRules().get(0).getId());

        RuleBundle testBundle = loader.parseBundle(toml, tempDir, true);
        assertEquals(2, testBundle.getRules().size());
        assertEquals("test-rule", testBundle.getRules().get(1).getId());

        String previous = System.getProperty(BundleLoader.TEST_ENABLED_PROPERTY);
        try {
            System.setProperty(BundleLoader.TEST_ENABLED_PROPERTY, "true");
            assertTrue(BundleLoader.isTestModeEnabled());
            RuleBundle propBundle = loader.parseBundle(toml, tempDir);
            assertEquals(2, propBundle.getRules().size());
        } finally {
            if (previous == null) {
                System.clearProperty(BundleLoader.TEST_ENABLED_PROPERTY);
            } else {
                System.setProperty(BundleLoader.TEST_ENABLED_PROPERTY, previous);
            }
        }
    }

    @Test
    void loadsSingleBundleDirManifestParentDirAndMultiplePathsDeterministically(@TempDir Path tempDir)
            throws Exception {
        Path root = tempDir.resolve("bundles");
        Path bBundle = root.resolve("b-bundle");
        Path aBundle = root.resolve("a-bundle");
        Path standalone = tempDir.resolve("standalone-bundle");
        Files.createDirectories(bBundle);
        Files.createDirectories(aBundle);
        Files.createDirectories(standalone);

        Files.write(aBundle.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'io.byterules.a'",
                "name = 'Bundle A'",
                "version = '1.0.0'",
                "[[rules]]",
                "id = 'shared-rule-id'",
                "classes = ['com.example.A']",
                "method = 'a'",
                "expr = 'true'"
        ).getBytes(StandardCharsets.UTF_8));

        Files.write(bBundle.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'io.byterules.b'",
                "name = 'Bundle B'",
                "version = '1.0.0'",
                "enabled = false",
                "[[rules]]",
                "id = 'shared-rule-id'",
                "classes = ['com.example.B']",
                "method = 'b'",
                "expr = 'true'"
        ).getBytes(StandardCharsets.UTF_8));

        Path standaloneManifest = standalone.resolve("bundle.toml");
        Files.write(standaloneManifest, String.join("\n",
                "[bundle]",
                "id = 'io.byterules.standalone'",
                "name = 'Standalone'",
                "version = '1.0.0'",
                "[[rules]]",
                "id = 'shared-rule-id'",
                "classes = ['com.example.C']",
                "method = 'c'",
                "expr = 'true'"
        ).getBytes(StandardCharsets.UTF_8));

        // Load from parent directory + direct manifest path
        BundleSet set = loader.loadBundles(Arrays.asList(root, standaloneManifest), false);
        assertEquals(3, set.size());
        assertEquals("io.byterules.a", set.getBundles().get(0).getMetadata().getId());
        assertEquals("io.byterules.b", set.getBundles().get(1).getMetadata().getId());
        assertEquals("io.byterules.standalone", set.getBundles().get(2).getMetadata().getId());

        // Disabled bundle is excluded from getEnabledBundles() and getRules()
        assertEquals(2, set.getEnabledBundles().size());
        assertEquals(2, set.getRules().size());
        assertEquals("io.byterules.a:shared-rule-id", set.getRules().get(0).getQualifiedId());
        assertEquals("io.byterules.standalone:shared-rule-id", set.getRules().get(1).getQualifiedId());

        // Single bundle directory
        BundleSet single = loader.loadBundles(Collections.singletonList(aBundle), false);
        assertEquals(1, single.size());
    }

    @Test
    void rejectsDuplicateBundleIdsAcrossPaths(@TempDir Path tempDir) throws Exception {
        Path b1 = tempDir.resolve("one");
        Path b2 = tempDir.resolve("two");
        Files.createDirectories(b1);
        Files.createDirectories(b2);

        String manifest = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.dup'",
                "name = 'Dup'",
                "version = '1.0.0'"
        );
        Files.write(b1.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));
        Files.write(b2.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));

        RuleConfigException ex = assertThrows(
                RuleConfigException.class,
                () -> loader.loadBundles(Arrays.asList(b1, b2), false));
        assertTrue(ex.getMessage().contains("Duplicate bundle id 'io.byterules.dup'"));
    }

    @Test
    void validatesIconFileExistenceExtensionAndTraversal(@TempDir Path tempDir) throws Exception {
        Path pngIcon = tempDir.resolve("badge.PNG");
        Files.write(pngIcon, new byte[]{1, 2, 3});

        RuleBundle validPng = loader.parseBundle(String.join("\n",
                "[bundle]",
                "id = 'io.byterules.png'",
                "name = 'PNG'",
                "version = '1.0.0'",
                "icon = 'badge.PNG'"
        ), tempDir, false);
        assertEquals(pngIcon.toAbsolutePath().normalize(), validPng.getMetadata().getIconPath());

        RuleConfigException missingIcon = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]",
                "id = 'io.byterules.missing-icon'",
                "name = 'Missing'",
                "version = '1.0.0'",
                "icon = 'missing.svg'"
        ), tempDir, false));
        assertTrue(missingIcon.getMessage().contains("does not exist"));

        RuleConfigException badExt = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]",
                "id = 'io.byterules.bad-ext'",
                "name = 'BadExt'",
                "version = '1.0.0'",
                "icon = 'icon.jpg'"
        ), tempDir, false));
        assertTrue(badExt.getMessage().contains(".svg or .png"));

        Path outside = tempDir.resolve("outside.svg").toAbsolutePath().normalize();
        RuleConfigException absIcon = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]",
                "id = 'io.byterules.abs-icon'",
                "name = 'AbsIcon'",
                "version = '1.0.0'",
                "icon = '" + outside.toString().replace("\\", "\\\\") + "'"
        ), tempDir, false));
        assertTrue(absIcon.getMessage().contains("relative path"));

        RuleConfigException traversalIcon = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]",
                "id = 'io.byterules.trav-icon'",
                "name = 'TravIcon'",
                "version = '1.0.0'",
                "icon = '../escape.svg'"
        ), tempDir, false));
        assertTrue(traversalIcon.getMessage().contains(".."));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBundleCases")
    void rejectsValidationErrors(String caseName, String toml, String expectedMessagePart, @TempDir Path tempDir) {
        RuleConfigException ex = assertThrows(
                RuleConfigException.class,
                () -> loader.parseBundle(toml, tempDir, false));
        assertNotNull(ex.getMessage());
        assertTrue(
                ex.getMessage().contains(expectedMessagePart),
                "Expected '" + expectedMessagePart + "' in: " + ex.getMessage());
    }

    private static Stream<Arguments> invalidBundleCases() {
        return Stream.of(
                Arguments.of("syntax error", "[bundle\nid = 'x'", "Failed to parse bundle TOML"),
                Arguments.of("unknown top-level key", String.join("\n",
                        "extra_top = 1",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'"
                ), "Unknown top-level key 'extra_top'"),
                Arguments.of("missing bundle table", "[[rules]]\nid = 'r'\nclasses = ['A']\nmethod = 'm'\nexpr = 'true'",
                        "Missing required [bundle] table"),
                Arguments.of("missing bundle id", "[bundle]\nname = 'N'\nversion = '1.0.0'",
                        "Missing required key 'id' in [bundle]"),
                Arguments.of("unknown bundle key", "[bundle]\nid = 'b'\nname = 'N'\nversion = '1.0.0'\nextra = 1",
                        "Unknown key 'extra' in [bundle]"),
                Arguments.of("invalid default_action", "[bundle]\nid = 'b'\nname = 'N'\nversion = '1.0.0'\ndefault_action = 'DENY'",
                        "Invalid 'default_action' value 'DENY'"),
                Arguments.of("duplicate rule id in bundle", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'dup'", "classes = ['A']", "method = 'm'", "expr = 'true'",
                        "[[rules]]", "id = 'dup'", "classes = ['B']", "method = 'm'", "expr = 'true'"
                ), "Duplicate rule id 'dup'"),
                Arguments.of("handler traversal", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'r'", "classes = ['A']", "method = 'm'", "handler = '../Escape.java'"
                ), "must not escape the bundle directory"),
                Arguments.of("script traversal", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'r'", "classes = ['A']", "method = 'm'", "script = '../escape.jexl'"
                ), "must not escape the bundle directory"),
                Arguments.of("missing target", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'no-target'", "method = 'm'", "expr = 'true'"
                ), "Missing target matcher"),
                Arguments.of("conflicting handler sources", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'conflict'", "classes = ['A']", "method = 'm'", "handler = 'A.java'", "expr = 'true'"
                ), "Conflicting handler sources"),
                Arguments.of("missing handler source", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'no-source'", "classes = ['A']", "method = 'm'"
                ), "Missing handler source"),
                Arguments.of("invalid when enum", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'bad-enum'", "classes = ['A']", "method = 'm'", "when = 'NEVER'", "expr = 'true'"
                ), "Invalid 'when' value 'NEVER'"),
                Arguments.of("invalid mode enum", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'bad-mode'", "classes = ['A']", "method = 'm'", "mode = 'DEBUG'", "expr = 'true'"
                ), "Invalid 'mode' value 'DEBUG'"),
                Arguments.of("invalid action enum", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'bad-action'", "classes = ['A']", "method = 'm'", "action = 'LOG'", "expr = 'true'"
                ), "Invalid 'action' value 'LOG'"),
                Arguments.of("invalid regex", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'bad-regex'", "class_regex = '[unclosed'", "method = 'm'", "expr = 'true'"
                ), "Invalid 'class_regex' pattern"),
                Arguments.of("unknown rule key", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'unknown'", "classes = ['A']", "method = 'm'", "expr = 'true'", "extra_key = 123"
                ), "Unknown key 'extra_key'")
        );
    }
}