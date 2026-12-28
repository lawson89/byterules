package io.byterules.agent.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.byterules.agent.TestResources;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BundleValidatorTest {

    @TempDir
    Path tempDir;

    @Test
    void printsHelpAndReturnsOk() {
        CliOutput helpOut = runValidatorCli("--help");
        assertEquals(BundleValidator.EXIT_OK, helpOut.exitCode);
        assertTrue(helpOut.stdout.contains("--validate"), "Expected --validate in help:\n" + helpOut.stdout);
        assertTrue(helpOut.stdout.contains("--test-mode"), "Expected --test-mode in help:\n" + helpOut.stdout);

        CliOutput shortHelpOut = runValidatorCli("-h");
        assertEquals(BundleValidator.EXIT_OK, shortHelpOut.exitCode);
        assertTrue(shortHelpOut.stdout.contains("Usage:"), "Expected Usage in -h output:\n" + shortHelpOut.stdout);
    }

    @Test
    void returnsUsageErrorForInvalidArguments() {
        CliOutput noArgs = runValidatorCli();
        assertEquals(BundleValidator.EXIT_USAGE_ERROR, noArgs.exitCode);
        assertTrue(noArgs.stderr.contains("--validate"), noArgs.stderr);

        CliOutput unknownFlag = runValidatorCli("--unknown-flag");
        assertEquals(BundleValidator.EXIT_USAGE_ERROR, unknownFlag.exitCode);
        assertTrue(unknownFlag.stderr.contains("Unknown option"), unknownFlag.stderr);

        CliOutput missingPaths = runValidatorCli("--validate");
        assertEquals(BundleValidator.EXIT_USAGE_ERROR, missingPaths.exitCode);
        assertTrue(missingPaths.stderr.contains("at least one"), missingPaths.stderr);
    }

    @Test
    void validatesCoreBundleWithAndWithoutTestMode() throws IOException {
        Path coreBundle = TestResources.copyFiles(
                "fixtures/compiler/ruleset/core-bundle",
                tempDir.resolve("core-bundle"),
                "bundle.toml",
                "handlers/SocketGuard.java");

        CliOutput standardOut = runValidatorCli("--validate", coreBundle.toString());
        assertEquals(BundleValidator.EXIT_OK, standardOut.exitCode, standardOut.stderr);
        assertTrue(standardOut.stdout.contains("io.byterules.test (1.0.0) - 1 compiled rule(s)"), standardOut.stdout);
        assertTrue(standardOut.stdout.contains("test-mode=off"), standardOut.stdout);

        CliOutput testModeOut = runValidatorCli("--validate", "--test-mode", coreBundle.toString());
        assertEquals(BundleValidator.EXIT_OK, testModeOut.exitCode, testModeOut.stderr);
        assertTrue(testModeOut.stdout.contains("io.byterules.test (1.0.0) - 2 compiled rule(s)"), testModeOut.stdout);
        assertTrue(testModeOut.stdout.contains("test-mode=on"), testModeOut.stdout);
    }

    @Test
    void supportsMultiplePathsAndPathSeparatorIncludingDisabledBundles() throws IOException {
        Path coreBundle = TestResources.copyFiles(
                "fixtures/compiler/ruleset/core-bundle",
                tempDir.resolve("multi").resolve("core-bundle"),
                "bundle.toml",
                "handlers/SocketGuard.java");
        Path disabledBundle = TestResources.copyFiles(
                "fixtures/compiler/ruleset/disabled-bundle",
                tempDir.resolve("multi").resolve("disabled-bundle"),
                "bundle.toml");

        String combinedPaths = coreBundle.toString() + File.pathSeparator + disabledBundle.toString();
        CliOutput result = runValidatorCli("--validate", combinedPaths);
        assertEquals(BundleValidator.EXIT_OK, result.exitCode, result.stderr);
        assertTrue(result.stdout.contains("[OK]   io.byterules.test (1.0.0) - 1 compiled rule(s)"), result.stdout);
        assertTrue(result.stdout.contains("[SKIP] io.byterules.disabled (1.0.0) - disabled"), result.stdout);
        assertTrue(result.stdout.contains("1 enabled bundle(s) (2 total), 1 compiled rule(s)"), result.stdout);
    }

    @Test
    void failsValidationOnEmptyDirectoryAndBrokenBundles() throws IOException {
        Path emptyDir = Files.createDirectories(tempDir.resolve("empty-dir"));
        CliOutput emptyResult = runValidatorCli("--validate", emptyDir.toString());
        assertEquals(BundleValidator.EXIT_VALIDATION_FAILED, emptyResult.exitCode);
        assertTrue(emptyResult.stderr.contains("No rule bundles found"), emptyResult.stderr);

        Path missingHandlerBundle = TestResources.copyFiles(
                "fixtures/compiler/ruleset/broken",
                tempDir.resolve("missing-handler"),
                "bundle.toml");
        CliOutput missingHandlerResult = runValidatorCli("--validate", missingHandlerBundle.toString());
        assertEquals(BundleValidator.EXIT_VALIDATION_FAILED, missingHandlerResult.exitCode);
        assertTrue(missingHandlerResult.stderr.contains("Validation failed"), missingHandlerResult.stderr);

        Path invalidTomlDir = Files.createDirectories(tempDir.resolve("invalid-toml"));
        Files.write(
                invalidTomlDir.resolve("bundle.toml"),
                "[bundle\nid = 'broken'".getBytes(StandardCharsets.UTF_8));
        CliOutput invalidTomlResult = runValidatorCli("--validate", invalidTomlDir.toString());
        assertEquals(BundleValidator.EXIT_VALIDATION_FAILED, invalidTomlResult.exitCode);
        assertTrue(invalidTomlResult.stderr.contains("Validation failed"), invalidTomlResult.stderr);

        Path brokenJaninoDir = Files.createDirectories(tempDir.resolve("broken-janino"));
        Files.createDirectories(brokenJaninoDir.resolve("handlers"));
        Files.write(
                brokenJaninoDir.resolve("bundle.toml"),
                ("[bundle]\nid = 'io.byterules.badjava'\nname = 'Bad Java'\nversion = '1.0.0'\n\n"
                        + "[[rules]]\nid = 'bad-java'\nclasses = ['java.lang.String']\nmethod = 'trim'\n"
                        + "handler = 'handlers/BadHandler.java'\n").getBytes(StandardCharsets.UTF_8));
        Files.write(
                brokenJaninoDir.resolve("handlers").resolve("BadHandler.java"),
                ("import io.byterules.bootstrap.AbstractRuleHandler;\n"
                        + "public final class BadHandler extends AbstractRuleHandler {\n"
                        + "    public void onEnter(io.byterules.bootstrap.InvocationContext ctx) {\n"
                        + "        this_is_not_valid_java(;\n"
                        + "    }\n"
                        + "}\n").getBytes(StandardCharsets.UTF_8));
        CliOutput brokenJaninoResult = runValidatorCli("--validate", brokenJaninoDir.toString());
        assertEquals(BundleValidator.EXIT_VALIDATION_FAILED, brokenJaninoResult.exitCode);
        assertTrue(brokenJaninoResult.stderr.contains("Validation failed"), brokenJaninoResult.stderr);

        Path brokenJexlDir = Files.createDirectories(tempDir.resolve("broken-jexl"));
        Files.write(
                brokenJexlDir.resolve("bundle.toml"),
                ("[bundle]\nid = 'io.byterules.badjexl'\nname = 'Bad JEXL'\nversion = '1.0.0'\n\n"
                        + "[[rules]]\nid = 'bad-jexl'\nclasses = ['java.lang.String']\nmethod = 'trim'\n"
                        + "expr = '1 + ('\n").getBytes(StandardCharsets.UTF_8));
        CliOutput brokenJexlResult = runValidatorCli("--validate", brokenJexlDir.toString());
        assertEquals(BundleValidator.EXIT_VALIDATION_FAILED, brokenJexlResult.exitCode);
        assertTrue(brokenJexlResult.stderr.contains("Validation failed"), brokenJexlResult.stderr);

        CliOutput invalidPathResult = runValidatorCli("--validate", "bad\u0000path");
        assertEquals(BundleValidator.EXIT_USAGE_ERROR, invalidPathResult.exitCode);
        assertTrue(invalidPathResult.stderr.contains("Invalid path argument"), invalidPathResult.stderr);
    }

    @Test
    void delegatesCleanlyThroughByteRulesCliInClasspathMode() throws IOException {
        Path coreBundle = TestResources.copyFiles(
                "fixtures/compiler/ruleset/core-bundle",
                tempDir.resolve("cli-delegate"),
                "bundle.toml",
                "handlers/SocketGuard.java");

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        int exitCode = ByteRulesCli.run(
                new String[] {"--validate", coreBundle.toString()},
                new PrintStream(outBytes, true),
                new PrintStream(errBytes, true));

        assertEquals(BundleValidator.EXIT_OK, exitCode, new String(errBytes.toByteArray(), StandardCharsets.UTF_8));
        String stdout = new String(outBytes.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(stdout.contains("Validation succeeded:"), stdout);
    }

    private static CliOutput runValidatorCli(String... args) {
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        int exitCode = BundleValidator.runCli(
                args,
                new PrintStream(outBytes, true),
                new PrintStream(errBytes, true));
        return new CliOutput(
                exitCode,
                new String(outBytes.toByteArray(), StandardCharsets.UTF_8),
                new String(errBytes.toByteArray(), StandardCharsets.UTF_8));
    }

    private static final class CliOutput {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private CliOutput(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
