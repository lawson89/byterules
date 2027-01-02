package io.byterules.agent.config;

import io.byterules.agent.TestResources;
import org.junit.jupiter.api.Assumptions;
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

        Path manifest = TestResources.copyTo(
                "fixtures/config/full-metadata/bundle.toml",
                bundleDir.resolve(BundleLoader.MANIFEST_FILE_NAME));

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
        assertEquals(iconFile.toAbsolutePath().normalize(), meta.findIconPath().orElse(null));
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
        assertEquals("Rule violation: io.byterules.security.owasp:exact-rule", r1.getEffectiveMessage());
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
        assertEquals(Collections.singletonList("com.example.PaymentService"), r3.getTarget().getClasses());
        assertEquals(Arrays.asList("java.lang.String", "double"), r3.getTarget().getParams());
        assertEquals("(java.lang.String,double)", r3.getTarget().getParamsDescriptor());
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
    void defaultsActionToAuditModeToSecurityAndSupportsStringDate(@TempDir Path tempDir) throws Exception {
        String toml = TestResources.readString("fixtures/config/minimal/bundle.toml");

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
    void testModeGatingExcludesTestRulesUnlessEnabled(@TempDir Path tempDir) throws Exception {
        String toml = TestResources.readString("fixtures/config/gating/bundle.toml");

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
            RuleBundle propBundle = loader.parseBundle(toml, tempDir, BundleLoader.isTestModeEnabled());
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

        TestResources.copyTo("fixtures/config/multi/a-bundle/bundle.toml", aBundle.resolve("bundle.toml"));
        TestResources.copyTo("fixtures/config/multi/b-bundle/bundle.toml", bBundle.resolve("bundle.toml"));
        Path standaloneManifest = TestResources.copyTo(
                "fixtures/config/multi/standalone/bundle.toml",
                standalone.resolve("bundle.toml"));

        // Load from parent directory + direct manifest path
        BundleSet set = loader.loadBundles(Arrays.asList(root, standaloneManifest), false);
        assertEquals(3, set.size());
        assertEquals("io.byterules.a", set.getBundles().get(0).getMetadata().getId());
        assertTrue(set.getBundles().get(0).getMetadata().isEnabled());
        assertEquals(1, set.getBundles().get(0).getRules().size());
        assertEquals(
                "io.byterules.a:shared-rule-id",
                set.getBundles().get(0).getRules().get(0).getQualifiedId());
        assertEquals("io.byterules.b", set.getBundles().get(1).getMetadata().getId());
        assertFalse(set.getBundles().get(1).getMetadata().isEnabled());
        assertEquals("io.byterules.standalone", set.getBundles().get(2).getMetadata().getId());
        assertTrue(set.getBundles().get(2).getMetadata().isEnabled());
        assertEquals(1, set.getBundles().get(2).getRules().size());
        assertEquals(
                "io.byterules.standalone:shared-rule-id",
                set.getBundles().get(2).getRules().get(0).getQualifiedId());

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

        TestResources.copyTo("fixtures/config/duplicate/bundle.toml", b1.resolve("bundle.toml"));
        TestResources.copyTo("fixtures/config/duplicate/bundle.toml", b2.resolve("bundle.toml"));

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
        assertEquals(pngIcon.toAbsolutePath().normalize(), validPng.getMetadata().findIconPath().orElse(null));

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

    @Test
    void rejectsSymlinksEscapingBundleDirectory(@TempDir Path tempDir) throws Exception {
        Path bundleDir = Files.createDirectories(tempDir.resolve("bundle"));
        Path outsideDir = Files.createDirectories(tempDir.resolve("outside"));
        Path outsideHandler = outsideDir.resolve("Escape.java");
        Path outsideScript = outsideDir.resolve("escape.jexl");
        Path outsideIcon = outsideDir.resolve("escape.svg");
        Files.write(outsideHandler, "class Escape {}".getBytes(StandardCharsets.UTF_8));
        Files.write(outsideScript, "true".getBytes(StandardCharsets.UTF_8));
        Files.write(outsideIcon, "<svg/>".getBytes(StandardCharsets.UTF_8));

        Path handlersDir = Files.createDirectories(bundleDir.resolve("handlers"));
        Path scriptsDir = Files.createDirectories(bundleDir.resolve("scripts"));
        Path handlerLink = handlersDir.resolve("Escape.java");
        Path scriptLink = scriptsDir.resolve("escape.jexl");
        Path iconLink = bundleDir.resolve("icon.svg");
        Path linkedParent = bundleDir.resolve("linked-dir");

        boolean symlinksSupported = true;
        try {
            Files.createSymbolicLink(handlerLink, outsideHandler);
            Files.createSymbolicLink(scriptLink, outsideScript);
            Files.createSymbolicLink(iconLink, outsideIcon);
            Files.createSymbolicLink(linkedParent, outsideDir);
        } catch (UnsupportedOperationException | SecurityException | java.io.IOException ex) {
            symlinksSupported = false;
        }
        Assumptions.assumeTrue(symlinksSupported, "OS does not allow creating symbolic links in test environment");

        RuleConfigException handlerEx = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]", "id = 'sym'", "name = 'Sym'", "version = '1.0.0'",
                "[[rules]]", "id = 'r1'", "classes = ['A']", "method = 'm'", "handler = 'handlers/Escape.java'"
        ), bundleDir, false));
        assertTrue(handlerEx.getMessage().contains("symbolic link"), handlerEx.getMessage());

        RuleConfigException scriptEx = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]", "id = 'sym'", "name = 'Sym'", "version = '1.0.0'",
                "[[rules]]", "id = 'r2'", "classes = ['A']", "method = 'm'", "script = 'scripts/escape.jexl'"
        ), bundleDir, false));
        assertTrue(scriptEx.getMessage().contains("symbolic link"), scriptEx.getMessage());

        RuleConfigException iconEx = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]", "id = 'sym'", "name = 'Sym'", "version = '1.0.0'",
                "icon = 'icon.svg'"
        ), bundleDir, false));
        assertTrue(iconEx.getMessage().contains("symbolic link"), iconEx.getMessage());

        RuleConfigException parentEx = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]", "id = 'sym'", "name = 'Sym'", "version = '1.0.0'",
                "[[rules]]", "id = 'r3'", "classes = ['A']", "method = 'm'", "handler = 'linked-dir/Missing.java'"
        ), bundleDir, false));
        assertTrue(parentEx.getMessage().contains("symbolic link"), parentEx.getMessage());
    }

    @Test
    void allowsBundleInsideSymlinkedParentDirectoryWhileRejectingEscapingSymlinks(@TempDir Path tempDir) throws Exception {
        Path realRoot = Files.createDirectories(tempDir.resolve("real-root"));
        Path realBundleDir = Files.createDirectories(realRoot.resolve("bundle"));
        Path handlersDir = Files.createDirectories(realBundleDir.resolve("handlers"));
        Files.write(handlersDir.resolve("Ok.java"), "class Ok {}".getBytes(StandardCharsets.UTF_8));
        Files.write(realBundleDir.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'sym-parent'",
                "name = 'SymParent'",
                "version = '1.0.0'",
                "[[rules]]",
                "id = 'r1'",
                "classes = ['A']",
                "method = 'm'",
                "handler = 'handlers/Ok.java'"
        ).getBytes(StandardCharsets.UTF_8));

        Path outsideDir = Files.createDirectories(tempDir.resolve("outside"));
        Path outsideHandler = outsideDir.resolve("Escape.java");
        Files.write(outsideHandler, "class Escape {}".getBytes(StandardCharsets.UTF_8));

        Path linkedRoot = tempDir.resolve("linked-root");
        boolean symlinksSupported = true;
        try {
            Files.createSymbolicLink(linkedRoot, realRoot);
            Files.createSymbolicLink(handlersDir.resolve("Escape.java"), outsideHandler);
        } catch (UnsupportedOperationException | SecurityException | java.io.IOException ex) {
            symlinksSupported = false;
        }
        Assumptions.assumeTrue(symlinksSupported, "OS does not allow creating symbolic links in test environment");

        Path symlinkedBundleDir = linkedRoot.resolve("bundle");
        RuleBundle loaded = loader.loadBundle(symlinkedBundleDir, false);
        assertEquals("sym-parent", loaded.getMetadata().getId());
        assertEquals(1, loaded.getRules().size());

        RuleConfigException escapeEx = assertThrows(RuleConfigException.class, () -> loader.parseBundle(String.join("\n",
                "[bundle]", "id = 'sym-parent'", "name = 'SymParent'", "version = '1.0.0'",
                "[[rules]]", "id = 'r2'", "classes = ['A']", "method = 'm'", "handler = 'handlers/Escape.java'"
        ), symlinkedBundleDir, false));
        assertTrue(escapeEx.getMessage().contains("symbolic link"), escapeEx.getMessage());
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
                Arguments.of("class_regex removed as unknown key", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'old-regex'", "class_regex = 'com\\.example\\..*'", "method = 'm'", "expr = 'true'"
                ), "Unknown key 'class_regex'"),
                Arguments.of("mutually exclusive class and supertype", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'class-and-super'", "class = 'A'", "supertype = 'S'", "method = 'm'", "expr = 'true'"
                ), "mutually exclusive"),
                Arguments.of("mutually exclusive classes and supertype", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'classes-and-super'", "classes = ['A']", "supertype = 'S'", "method = 'm'", "expr = 'true'"
                ), "mutually exclusive"),
                Arguments.of("missing target matcher", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'no-target'", "method = 'm'", "expr = 'true'"
                ), "Specify exactly one of 'class', 'classes', or 'supertype'"),
                Arguments.of("wildcard params rejected", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'wildcard-param'", "class = 'A'", "method = 'm'", "params = ['java.lang.String', '*']", "expr = 'true'"
                ), "Wildcard '*' is not supported in 'params'"),
                Arguments.of("unknown rule key", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'unknown'", "classes = ['A']", "method = 'm'", "expr = 'true'", "extra_key = 123"
                ), "Unknown key 'extra_key'"),
                Arguments.of("classes contains non-string element", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'bad-classes'", "classes = [123]", "method = 'm'", "expr = 'true'"
                ), "Element classes[0] must be a non-blank string"),
                Arguments.of("params not an array", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'bad-params'", "classes = ['A']", "method = 'm'", "params = 'java.lang.String'", "expr = 'true'"
                ), "Key 'params' must be an array of strings"),
                Arguments.of("params contains blank element", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'blank-param'", "classes = ['A']", "method = 'm'", "params = ['java.lang.String', '  ']", "expr = 'true'"
                ), "Element params[1] must be a non-blank string"),
                Arguments.of("mutually exclusive class and classes", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'both-cls'", "class = 'A'", "classes = ['A']", "method = 'm'", "expr = 'true'"
                ), "mutually exclusive"),
                Arguments.of("mutually exclusive method and methods", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'both-m'", "class = 'A'", "method = 'm'", "methods = ['m']", "expr = 'true'"
                ), "mutually exclusive"),
                Arguments.of("empty methods array", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'empty-methods'", "class = 'A'", "methods = []", "expr = 'true'"
                ), "non-empty array"),
                Arguments.of("missing method and methods", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "[[rules]]", "id = 'no-m'", "class = 'A'", "expr = 'true'"
                ), "Missing 'method' or 'methods'"),
                Arguments.of("wildcard jexl_allow", String.join("\n",
                        "[bundle]", "id = 'b'", "name = 'B'", "version = '1.0.0'",
                        "jexl_allow = ['*']"
                ), "Wildcard '*' is not allowed")
        );
    }

    @Test
    void splitsBundlePathsForWindowsAndUnixSeparatorsWithoutBreakingDriveLetters() {
        assertEquals(
                Arrays.asList("C:\\bundles\\one", "D:\\bundles\\two"),
                RuleFiles.splitPathTokens(" C:\\bundles\\one ; ; D:\\bundles\\two ", ';'));
        assertEquals(
                Arrays.asList("/opt/bundles/one", "/opt/bundles/two"),
                RuleFiles.splitPathTokens(" /opt/bundles/one : : /opt/bundles/two ", ':'));
    }

    @Test
    void parsesParamsOverloadAndConstructorTargets(@TempDir Path tempDir) {
        String toml = String.join("\n",
                "[bundle]",
                "id = 'overload-bundle'",
                "name = 'Overload Bundle'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'zero-arg'",
                "classes = ['com.example.Svc']",
                "method = 'call'",
                "params = []",
                "expr = 'true'",
                "",
                "[[rules]]",
                "id = 'exact-ctor'",
                "classes = ['com.example.Svc']",
                "method = '<init>'",
                "params = ['java.lang.String', 'int']",
                "expr = 'true'"
        );
        RuleBundle bundle = loader.parseBundle(toml, tempDir, false);
        assertEquals(2, bundle.getRules().size());

        TargetMatcherSpec zeroArg = bundle.getRules().get(0).getTarget();
        assertTrue(zeroArg.hasParams());
        assertTrue(zeroArg.getParams().isEmpty());
        assertEquals("()", zeroArg.getParamsDescriptor());
        assertTrue(zeroArg.matchesParamsDescriptor("()"));
        assertFalse(zeroArg.matchesParamsDescriptor("(int)"));
        assertFalse(zeroArg.hasConstructor());

        TargetMatcherSpec ctor = bundle.getRules().get(1).getTarget();
        assertTrue(ctor.hasConstructor());
        assertEquals("(java.lang.String,int)", ctor.getParamsDescriptor());
        assertTrue(ctor.matchesParamsDescriptor("(java.lang.String,int)"));
        assertFalse(ctor.matchesParamsDescriptor("(java.lang.String,long)"));
    }

    @Test
    void parsesClassShorthandMethodsArrayAndJexlAllow(@TempDir Path tempDir) {
        String toml = String.join("\n",
                "[bundle]",
                "id = 'ergonomics-bundle'",
                "name = 'Ergonomics'",
                "version = '1.0.0'",
                "jexl_allow = ['com.example.domain.*', 'com.example.dto.*']",
                "",
                "[[rules]]",
                "id = 'multi-method-rule'",
                "class = 'com.example.SqlSvc'",
                "methods = ['execute', 'executeQuery', 'executeUpdate']",
                "expr = 'true'"
        );

        RuleBundle bundle = loader.parseBundle(toml, tempDir, false);
        assertEquals(
                Arrays.asList("com.example.domain.*", "com.example.dto.*"),
                bundle.getMetadata().getJexlAllow());

        TargetMatcherSpec target = bundle.getRules().get(0).getTarget();
        assertEquals(Collections.singletonList("com.example.SqlSvc"), target.getClasses());
        assertEquals(Arrays.asList("execute", "executeQuery", "executeUpdate"), target.getMethods());
        assertEquals("execute", target.getMethods().get(0));
        assertTrue(target.matchesMethod("executeQuery"));
        assertFalse(target.matchesMethod("other"));
    }
}