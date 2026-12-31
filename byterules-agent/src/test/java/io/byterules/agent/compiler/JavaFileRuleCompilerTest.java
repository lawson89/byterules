package io.byterules.agent.compiler;

import io.byterules.agent.TestResources;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleBlockedException;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleHandler;
import org.codehaus.janino.SimpleCompiler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaFileRuleCompilerTest {

    private static final TargetMatcherSpec SAMPLE_TARGET = new TargetMatcherSpec(
            Collections.singletonList("com.example.App"), null, "run");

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

        RuleHandler entryOnly = compileSingle(tempDir, "entry", RuleWhen.ENTRY, RuleAction.AUDIT, javaFile, null);
        InvocationContext ctx = new InvocationContext(
                "com.example.App#run()", null, new Object[0], "ok", null, sink);
        entryOnly.onEnter(ctx);
        entryOnly.onExit(ctx);
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("com.example.App#run()"));

        audits.clear();
        RuleHandler both = compileSingle(tempDir, "both", RuleWhen.BOTH, RuleAction.AUDIT, javaFile, null);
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
                () -> compileSingle(
                        tempDir, "tok", RuleWhen.ENTRY, RuleAction.AUDIT, javaFile,
                        JavaFileRuleCompilerTest.class.getClassLoader()));

        RuleHandler handler = compileSingle(tempDir, "tok", RuleWhen.ENTRY, RuleAction.AUDIT, javaFile, appClassLoader);
        List<String> audits = new ArrayList<>();
        handler.onEnter(new InvocationContext("sig", null, new Object[0], null, null, audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("12345"));
    }

    @Test
    void reportsDiagnosticsOnSyntaxErrorOrNonRuleHandler(@TempDir Path tempDir) throws Exception {
        Path syntaxDir = Files.createDirectories(tempDir.resolve("syntax"));
        Path badSyntax = syntaxDir.resolve("Broken.java");
        Files.write(badSyntax, "public class Broken { invalid syntax".getBytes(StandardCharsets.UTF_8));
        RuleCompilationException syntaxEx = assertThrows(
                RuleCompilationException.class,
                () -> compileSingle(syntaxDir, "bad", RuleWhen.ENTRY, RuleAction.AUDIT, badSyntax, null));
        assertTrue(syntaxEx.getMessage().contains("Broken.java"));

        Path nonHandlerDir = Files.createDirectories(tempDir.resolve("non-handler"));
        Path notAHandler = nonHandlerDir.resolve("PlainClass.java");
        Files.write(notAHandler, "public class PlainClass {}".getBytes(StandardCharsets.UTF_8));
        RuleCompilationException typeEx = assertThrows(
                RuleCompilationException.class,
                () -> compileSingle(nonHandlerDir, "plain", RuleWhen.ENTRY, RuleAction.AUDIT, notAHandler, null));
        assertTrue(typeEx.getMessage().contains("RuleHandler"));
    }

    @Test
    void supportsRuleMetadataAndActionEnforceToggling(@TempDir Path tempDir) throws Throwable {
        Path javaFile = tempDir.resolve("MetaAwareGuard.java");
        String src = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class MetaAwareGuard implements RuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        ctx.enforce(\"enforced:\" + ctx.rule().getQualifiedId());",
                "    }",
                "}");
        Files.write(javaFile, src.getBytes(StandardCharsets.UTF_8));

        RuleHandler auditHandler = compileSingle(tempDir, "guard", RuleWhen.ENTRY, RuleAction.AUDIT, javaFile, null);
        List<String> audits = new ArrayList<>();
        RuleDispatcher.invokeEnter(
                auditHandler,
                new InvocationContext("App#run", null, new Object[0], null, null, audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).contains("[AUDIT]"));
        assertTrue(audits.get(0).contains("[rule=sec:guard]"));
        assertTrue(audits.get(0).endsWith("enforced:sec:guard"));

        RuleHandler blockHandler = compileSingle(tempDir, "guard", RuleWhen.ENTRY, RuleAction.BLOCK, javaFile, null);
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
        Path handlersDir = Files.createDirectories(tempDir.resolve("handlers"));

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
                "public class FirstHandler extends AbstractRuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        audit(ctx, BundleHelper.tag(argString(ctx, 0)));",
                "    }",
                "}").getBytes(StandardCharsets.UTF_8));

        Path handlerFile2 = handlersDir.resolve("SecondHandler.java");
        Files.write(handlerFile2, String.join("\n",
                "package demo.bundle;",
                "import io.byterules.bootstrap.AbstractRuleHandler;",
                "import io.byterules.bootstrap.InvocationContext;",
                "public class SecondHandler extends AbstractRuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        enforce(ctx, BundleHelper.tag(\"blocked\"));",
                "    }",
                "}").getBytes(StandardCharsets.UTF_8));

        RuleDefinition r1 = new RuleDefinition(
                "multi", "first", true, SAMPLE_TARGET, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "msg1", HandlerSource.javaFile("handlers/FirstHandler.java", handlerFile1));
        RuleDefinition r2 = new RuleDefinition(
                "multi", "second", true, SAMPLE_TARGET, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.BLOCK,
                "msg2", HandlerSource.javaFile("handlers/SecondHandler.java", handlerFile2));

        List<RuleDefinition> rules = Arrays.asList(r1, r2);
        Map<String, RuleHandler> compiled1 = compiler.compileBundle(tempDir, rules, Collections.<Path>emptySet(), null);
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
        Map<String, RuleHandler> compiled2 = compiler.compileBundle(tempDir, rules, Collections.<Path>emptySet(), null);
        PhaseAwareRuleHandler p1Reloaded = (PhaseAwareRuleHandler) compiled2.get("multi:first");
        assertNotSame(p1.getDelegate().getClass(), p1Reloaded.getDelegate().getClass());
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

        RuleDefinition validRule = new RuleDefinition(
                "strict", "valid", true, SAMPLE_TARGET, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "m1", HandlerSource.javaFile("handlers/ValidHandler.java", validHandler));
        RuleDefinition wrongRule = new RuleDefinition(
                "strict", "wrong", true, SAMPLE_TARGET, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "m2", HandlerSource.javaFile("handlers/HelperOnly.java", helperOnly));

        RuleCompilationException ex = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compileBundle(
                        tempDir, Arrays.asList(validRule, wrongRule), Collections.<Path>emptySet(), null));
        assertTrue(ex.getMessage().contains("HelperOnly"), ex.getMessage());
    }

    @Test
    void rejectsCrossPackageSameNameHandlerAndAddsBundleContextOnMultiRuleCompileError(@TempDir Path tempDir)
            throws Exception {
        Path pkgA = Files.createDirectories(tempDir.resolve("handlers/pkgA"));
        Path pkgB = Files.createDirectories(tempDir.resolve("handlers/pkgB"));
        Path guardA = pkgA.resolve("Guard.java");
        Path guardB = pkgB.resolve("Guard.java");
        Files.write(guardA, String.join("\n",
                "package pkgA;",
                "import io.byterules.bootstrap.AbstractRuleHandler;",
                "import io.byterules.bootstrap.InvocationContext;",
                "public class Guard extends AbstractRuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        audit(ctx, \"a\");",
                "    }",
                "}").getBytes(StandardCharsets.UTF_8));
        Files.write(guardB, String.join("\n",
                "package pkgB;",
                "public class Guard {",
                "    public static void noop() {}",
                "}").getBytes(StandardCharsets.UTF_8));

        RuleDefinition ruleA = new RuleDefinition(
                "strict", "a", true, SAMPLE_TARGET, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "m1", HandlerSource.javaFile("handlers/pkgA/Guard.java", guardA));
        RuleDefinition ruleB = new RuleDefinition(
                "strict", "b", true, SAMPLE_TARGET, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT,
                "m2", HandlerSource.javaFile("handlers/pkgB/Guard.java", guardB));

        RuleCompilationException mismatchEx = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compileBundle(
                        tempDir, Arrays.asList(ruleA, ruleB), Collections.<Path>emptySet(), null));
        assertTrue(mismatchEx.getMessage().contains("pkgB.Guard"), mismatchEx.getMessage());

        // Broken syntax in a multi-rule bundle preserves bundle context and Janino File '...' diagnostic
        Files.write(guardB, String.join("\n",
                "package pkgB;",
                "public class Guard { broken syntax !!! }").getBytes(StandardCharsets.UTF_8));
        RuleCompilationException syntaxEx = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compileBundle(
                        tempDir, Arrays.asList(ruleA, ruleB), Collections.<Path>emptySet(), null));
        assertTrue(syntaxEx.getMessage().contains("strict"), syntaxEx.getMessage());
        assertTrue(syntaxEx.getMessage().contains(tempDir.toAbsolutePath().normalize().toString()),
                syntaxEx.getMessage());
        assertTrue(syntaxEx.getMessage().contains("File '"), syntaxEx.getMessage());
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

    private RuleHandler compileSingle(
            Path bundleDir,
            String ruleId,
            RuleWhen when,
            RuleAction action,
            Path javaFile,
            ClassLoader parentClassLoader) {
        RuleDefinition rule = new RuleDefinition(
                "sec", ruleId, true, SAMPLE_TARGET, when, RuleMode.SECURITY, action,
                "default msg", HandlerSource.javaFile(javaFile.getFileName().toString(), javaFile));
        Map<String, RuleHandler> compiled = compiler.compileBundle(
                bundleDir, Collections.singletonList(rule), Collections.<Path>emptySet(), parentClassLoader);
        return compiled.get(rule.getQualifiedId());
    }
}