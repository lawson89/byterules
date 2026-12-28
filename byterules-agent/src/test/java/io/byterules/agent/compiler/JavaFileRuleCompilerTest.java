package io.byterules.agent.compiler;

import io.byterules.agent.TestResources;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleBlockedException;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleMetadata;
import java.util.Collections;
import org.codehaus.janino.SimpleCompiler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaFileRuleCompilerTest {

    private final JavaFileRuleCompiler compiler = new JavaFileRuleCompiler();

    @AfterEach
    void cleanupDispatcher() {
        RuleDispatcher.setAuditSink(null);
    }

    @Test
    void compilesAndExecutesPackagedHandlerWithPhaseFiltering(@TempDir Path tempDir) throws Throwable {
        Path javaFile = TestResources.copyTo(
                "fixtures/compiler/java/AuditGuard.java",
                tempDir.resolve("AuditGuard.java"));

        List<String> audits = new ArrayList<>();
        AuditSink sink = audits::add;

        RuleHandler entryOnly = compiler.compileFile(javaFile, RuleWhen.ENTRY, null);
        InvocationContext ctx = new InvocationContext(
                "com.example.App#run()", null, new Object[0], "ok", null, sink);
        entryOnly.onEnter(ctx);
        entryOnly.onExit(ctx);
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("com.example.App#run()"));

        audits.clear();
        RuleHandler both = compiler.compileFile(javaFile, RuleWhen.BOTH, null);
        both.onEnter(ctx);
        both.onExit(ctx);
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).endsWith("com.example.App#run()"));
        assertTrue(audits.get(1).endsWith("ok"));
    }

    @Test
    void usesParentClassLoaderToResolveIsolatedAppClasses(@TempDir Path tempDir) throws Throwable {
        String isolatedSource = TestResources.readString("fixtures/compiler/java/CustomToken.java");
        SimpleCompiler isolatedCompiler = new SimpleCompiler();
        isolatedCompiler.setParentClassLoader(JavaFileRuleCompilerTest.class.getClassLoader());
        isolatedCompiler.cook("CustomToken.java", isolatedSource);
        ClassLoader appClassLoader = isolatedCompiler.getClassLoader();

        Path javaFile = TestResources.copyTo(
                "fixtures/compiler/java/TokenGuard.java",
                tempDir.resolve("TokenGuard.java"));

        assertThrows(
                RuleCompilationException.class,
                () -> compiler.compileFile(javaFile, RuleWhen.ENTRY, JavaFileRuleCompilerTest.class.getClassLoader()));

        RuleHandler handler = compiler.compileFile(javaFile, RuleWhen.ENTRY, appClassLoader);
        List<String> audits = new ArrayList<>();
        handler.onEnter(new InvocationContext("sig", null, new Object[0], null, null, audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("12345"));
    }

    @Test
    void recompilesModifiedHandlerWithDisposableClassLoader(@TempDir Path tempDir) throws Throwable {
        Path javaFile = TestResources.copyTo(
                "fixtures/compiler/java/ReloadableGuardV1.java",
                tempDir.resolve("ReloadableGuard.java"));

        PhaseAwareRuleHandler h1 = (PhaseAwareRuleHandler) compiler.compileFile(javaFile, RuleWhen.ENTRY, null);
        List<String> audits = new ArrayList<>();
        h1.onEnter(new InvocationContext("sig", null, new Object[0], null, null, audits::add));
        assertTrue(audits.get(0).endsWith("] 1"));

        TestResources.copyTo("fixtures/compiler/java/ReloadableGuardV2.java", javaFile);

        PhaseAwareRuleHandler h2 = (PhaseAwareRuleHandler) compiler.compileFile(javaFile, RuleWhen.ENTRY, null);
        audits.clear();
        h2.onEnter(new InvocationContext("sig", null, new Object[0], null, null, audits::add));
        assertTrue(audits.get(0).endsWith("] 2"));

        assertNotSame(h1.getDelegate().getClass(), h2.getDelegate().getClass());
        assertNotSame(h1.getDelegate().getClass().getClassLoader(), h2.getDelegate().getClass().getClassLoader());
    }

    @Test
    void reportsDiagnosticsOnSyntaxErrorOrNonRuleHandler(@TempDir Path tempDir) throws Exception {
        Path badSyntax = tempDir.resolve("Broken.java");
        Files.write(badSyntax, "public class Broken { invalid syntax".getBytes(StandardCharsets.UTF_8));
        RuleCompilationException syntaxEx = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compileFile(badSyntax, RuleWhen.ENTRY, null));
        assertTrue(syntaxEx.getMessage().contains("Broken.java"));

        Path notAHandler = tempDir.resolve("PlainClass.java");
        Files.write(notAHandler, "public class PlainClass {}".getBytes(StandardCharsets.UTF_8));
        RuleCompilationException typeEx = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compileFile(notAHandler, RuleWhen.ENTRY, null));
        assertTrue(typeEx.getMessage().contains("RuleHandler"));
    }

    @Test
    void supportsRuleMetadataConstructorInjectionAndActionEnforceToggling(@TempDir Path tempDir) throws Throwable {
        Path javaFile = tempDir.resolve("MetaAwareGuard.java");
        String src = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "import io.byterules.bootstrap.RuleMetadata;",
                "public class MetaAwareGuard implements RuleHandler {",
                "    private final RuleMetadata meta;",
                "    public MetaAwareGuard(RuleMetadata meta) { this.meta = meta; }",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        ctx.enforce(\"enforced:\" + meta.getQualifiedId());",
                "    }",
                "}");
        Files.write(javaFile, src.getBytes(StandardCharsets.UTF_8));

        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, null, null, "run");

        RuleDefinition auditRule = new RuleDefinition(
                "sec", "guard", true, target, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "default msg", HandlerSource.javaFile("MetaAwareGuard.java", javaFile));
        RuleHandler auditHandler = compiler.compile(auditRule, null);
        List<String> audits = new ArrayList<>();
        RuleDispatcher.invokeEnter(
                auditHandler,
                new InvocationContext("App#run", null, new Object[0], null, null, audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).contains("[AUDIT]"));
        assertTrue(audits.get(0).contains("[rule=sec:guard]"));
        assertTrue(audits.get(0).endsWith("enforced:sec:guard"));

        RuleDefinition blockRule = new RuleDefinition(
                "sec", "guard", true, target, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.BLOCK,
                "default msg", HandlerSource.javaFile("MetaAwareGuard.java", javaFile));
        RuleHandler blockHandler = compiler.compile(blockRule, null);
        audits.clear();
        RuleBlockedException ex = assertThrows(RuleBlockedException.class, () ->
                RuleDispatcher.invokeEnter(
                        blockHandler,
                        new InvocationContext("App#run", null, new Object[0], null, null, audits::add)));
        assertEquals("enforced:sec:guard", ex.getMessage());
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).contains("[BLOCK]"));
    }

    @Test
    void compilesMultiFileBundleWithSiblingHelperAndDisposableClassLoader(@TempDir Path tempDir) throws Throwable {
        Path handlersDir = tempDir.resolve("handlers");
        Files.createDirectories(handlersDir);

        Path helperFile = handlersDir.resolve("BundleHelper.java");
        Files.write(helperFile, String.join("\n",
                "package demo.bundle;",
                "public final class BundleHelper {",
                "    public static String tag(String input) {",
                "        return \"tagged:\" + input;",
                "    }",
                "}").getBytes(StandardCharsets.UTF_8));

        Path handlerFile1 = handlersDir.resolve("FirstHandler.java");
        Files.write(handlerFile1, String.join("\n",
                "package demo.bundle;",
                "import io.byterules.bootstrap.AbstractRuleHandler;",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleMetadata;",
                "public class FirstHandler extends AbstractRuleHandler {",
                "    public FirstHandler(RuleMetadata metadata) { super(metadata); }",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        audit(ctx, BundleHelper.tag(argString(ctx, 0)));",
                "    }",
                "}").getBytes(StandardCharsets.UTF_8));

        Path handlerFile2 = handlersDir.resolve("SecondHandler.java");
        Files.write(handlerFile2, String.join("\n",
                "package demo.bundle;",
                "import io.byterules.bootstrap.AbstractRuleHandler;",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleMetadata;",
                "public class SecondHandler extends AbstractRuleHandler {",
                "    public SecondHandler(RuleMetadata metadata) { super(metadata); }",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        enforce(ctx, BundleHelper.tag(\"blocked\"));",
                "    }",
                "}").getBytes(StandardCharsets.UTF_8));
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, null, null, "run");
        RuleDefinition r1 = new RuleDefinition(
                "multi", "first", true, target, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "msg1", HandlerSource.javaFile("handlers/FirstHandler.java", handlerFile1));
        RuleDefinition r2 = new RuleDefinition(
                "multi", "second", true, target, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.BLOCK,
                "msg2", HandlerSource.javaFile("handlers/SecondHandler.java", handlerFile2));

        List<RuleDefinition> rules = java.util.Arrays.asList(r1, r2);
        java.util.Map<String, RuleHandler> compiled1 = compiler.compileBundle(tempDir, rules, null);
        PhaseAwareRuleHandler p1 = (PhaseAwareRuleHandler) compiled1.get("multi:first");
        PhaseAwareRuleHandler p2 = (PhaseAwareRuleHandler) compiled1.get("multi:second");
        assertTrue(p1.getDelegate().getClass().getClassLoader() == p2.getDelegate().getClass().getClassLoader());

        List<String> audits = new ArrayList<>();
        RuleDispatcher.invokeEnter(
                p1,
                new InvocationContext("App#run", null, new Object[]{"ok"}, null, null, audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("tagged:ok"));

        RuleBlockedException blocked = assertThrows(RuleBlockedException.class, () ->
                RuleDispatcher.invokeEnter(
                        p2,
                        new InvocationContext("App#run", null, new Object[0], null, null, audits::add)));
        assertEquals("tagged:blocked", blocked.getMessage());

        // Reloading produces a fresh disposable ClassLoader
        java.util.Map<String, RuleHandler> compiled2 = compiler.compileBundle(tempDir, rules, null);
        PhaseAwareRuleHandler p1Reloaded = (PhaseAwareRuleHandler) compiled2.get("multi:first");
        assertNotSame(p1.getDelegate().getClass().getClassLoader(), p1Reloaded.getDelegate().getClass().getClassLoader());
    }

    @Test
    void rejectsHandlerFileWithoutMatchingRuleHandlerInsteadOfFallback(@TempDir Path tempDir) throws Exception {
        Path handlersDir = Files.createDirectories(tempDir.resolve("handlers"));
        Path validHandler = handlersDir.resolve("ValidHandler.java");
        Files.write(validHandler, String.join("\n",
                "import io.byterules.bootstrap.AbstractRuleHandler;",
                "import io.byterules.bootstrap.InvocationContext;",
                "public class ValidHandler extends AbstractRuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        audit(ctx, \"valid\");",
                "    }",
                "}").getBytes(StandardCharsets.UTF_8));

        Path helperOnly = handlersDir.resolve("HelperOnly.java");
        Files.write(helperOnly, String.join("\n",
                "public class HelperOnly {",
                "    public static String ping() { return \"pong\"; }",
                "}").getBytes(StandardCharsets.UTF_8));

        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, null, null, "run");
        RuleDefinition validRule = new RuleDefinition(
                "strict", "valid", true, target, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "m1", HandlerSource.javaFile("handlers/ValidHandler.java", validHandler));
        RuleDefinition wrongRule = new RuleDefinition(
                "strict", "wrong", true, target, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "m2", HandlerSource.javaFile("handlers/HelperOnly.java", helperOnly));

        RuleCompilationException ex = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compileBundle(tempDir, java.util.Arrays.asList(validRule, wrongRule), null));
        assertTrue(ex.getMessage().contains("HelperOnly"), ex.getMessage());
    }

    @Test
    void extractsPackageNameIgnoringLeadingCommentsAndBom() {
        assertEquals("com.real.pkg", JavaFileRuleCompiler.extractPackageName(
                "/* package fake.block; */\npackage com.real.pkg;\npublic class A {}"));
        assertEquals("com.real.pkg", JavaFileRuleCompiler.extractPackageName(
                "// package fake.line;\npackage com.real.pkg;\npublic class A {}"));
        assertEquals("com.real.pkg", JavaFileRuleCompiler.extractPackageName(
                "\uFEFF  /* c1 */\n// c2\n  /* c3 */ package com.real.pkg ;\npublic class A {}"));
        assertEquals("", JavaFileRuleCompiler.extractPackageName(
                "/* package fake.only; */\npublic class A { String s = \"package nope;\"; }"));
        assertEquals("", JavaFileRuleCompiler.extractPackageName(
                "/* unclosed comment package fake;"));
    }
}
