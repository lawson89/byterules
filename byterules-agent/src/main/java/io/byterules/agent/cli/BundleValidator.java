package io.byterules.agent.cli;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.BundleSet;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleConfigException;
import io.byterules.agent.config.RuleFiles;
import java.io.File;
import java.io.PrintStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public final class BundleValidator {

    public static final int EXIT_OK = 0;
    public static final int EXIT_VALIDATION_FAILED = 1;
    public static final int EXIT_USAGE_ERROR = 2;

    private final BundleLoader bundleLoader;
    private final RuleSetCompiler ruleSetCompiler;

    public BundleValidator() {
        this(new BundleLoader(), new RuleSetCompiler());
    }

    public BundleValidator(BundleLoader bundleLoader, RuleSetCompiler ruleSetCompiler) {
        this.bundleLoader = Objects.requireNonNull(bundleLoader, "bundleLoader must not be null");
        this.ruleSetCompiler = Objects.requireNonNull(ruleSetCompiler, "ruleSetCompiler must not be null");
    }

    public ValidationResult validate(List<Path> bundlePaths, boolean testModeEnabled) {
        List<Path> normalizedPaths = RuleFiles.normalizeBundlePaths(bundlePaths);
        BundleSet bundleSet = bundleLoader.loadBundles(normalizedPaths, testModeEnabled);
        if (bundleSet.isEmpty()) {
            throw new RuleConfigException(
                    "No rule bundles found in the specified path(s): " + normalizedPaths);
        }

        CompiledRuleSet compiledRuleSet = ruleSetCompiler.compile(bundleSet, null, testModeEnabled);

        Map<String, Integer> compiledCountsByBundle = new LinkedHashMap<>();
        for (CompiledRule compiledRule : compiledRuleSet.getCompiledRules()) {
            String bundleId = compiledRule.getBundleMetadata().getId();
            Integer existing = compiledCountsByBundle.get(bundleId);
            if (existing == null) {
                compiledCountsByBundle.put(bundleId, 1);
            } else {
                compiledCountsByBundle.put(bundleId, existing + 1);
            }
        }

        List<ValidatedBundle> validatedBundles = new ArrayList<>();
        int enabledBundleCount = 0;
        for (RuleBundle bundle : bundleSet.getBundles()) {
            BundleMetadata metadata = bundle.getMetadata();
            boolean enabled = metadata.isEnabled();
            int ruleCount = 0;
            if (enabled) {
                enabledBundleCount++;
                Integer count = compiledCountsByBundle.get(metadata.getId());
                if (count != null) {
                    ruleCount = count;
                }
            }
            validatedBundles.add(new ValidatedBundle(
                    metadata.getId(),
                    metadata.getVersion(),
                    enabled,
                    ruleCount));
        }

        return new ValidationResult(
                validatedBundles,
                enabledBundleCount,
                compiledRuleSet.size(),
                testModeEnabled);
    }

    public static int runCli(String[] args, PrintStream out, PrintStream err) {
        Objects.requireNonNull(out, "out must not be null");
        Objects.requireNonNull(err, "err must not be null");

        if (args == null || args.length == 0) {
            err.println("Error: Missing required option --validate.");
            printUsage(err);
            return EXIT_USAGE_ERROR;
        }

        boolean validateRequested = false;
        boolean testModeFlag = false;
        List<String> rawPathTokens = new ArrayList<>();

        for (String arg : args) {
            if (arg == null) {
                continue;
            }
            if ("--help".equals(arg) || "-h".equals(arg)) {
                printUsage(out);
                return EXIT_OK;
            }
            if ("--validate".equals(arg)) {
                validateRequested = true;
                continue;
            }
            if ("--test-mode".equals(arg)) {
                testModeFlag = true;
                continue;
            }
            if (arg.startsWith("-")) {
                err.println("Error: Unknown option: " + arg);
                printUsage(err);
                return EXIT_USAGE_ERROR;
            }
            String[] splitParts = arg.split(Pattern.quote(File.pathSeparator));
            for (String part : splitParts) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    rawPathTokens.add(trimmed);
                }
            }
        }

        if (!validateRequested) {
            err.println("Error: Missing required option --validate.");
            printUsage(err);
            return EXIT_USAGE_ERROR;
        }

        if (rawPathTokens.isEmpty()) {
            err.println("Error: --validate requires at least one bundle or directory path.");
            printUsage(err);
            return EXIT_USAGE_ERROR;
        }

        List<Path> bundlePaths = new ArrayList<>(rawPathTokens.size());
        try {
            for (String token : rawPathTokens) {
                bundlePaths.add(Paths.get(token));
            }
        } catch (InvalidPathException ex) {
            err.println("Error: Invalid path argument: " + ex.getMessage());
            printUsage(err);
            return EXIT_USAGE_ERROR;
        }

        boolean effectiveTestMode = testModeFlag || BundleLoader.isTestModeEnabled();
        try {
            ValidationResult result = new BundleValidator().validate(bundlePaths, effectiveTestMode);
            for (ValidatedBundle bundle : result.getBundles()) {
                if (bundle.isEnabled()) {
                    out.println(
                            "[OK]   "
                                    + bundle.getBundleId()
                                    + " ("
                                    + bundle.getVersion()
                                    + ") - "
                                    + bundle.getCompiledRuleCount()
                                    + " compiled rule(s)");
                } else {
                    out.println(
                            "[SKIP] "
                                    + bundle.getBundleId()
                                    + " ("
                                    + bundle.getVersion()
                                    + ") - disabled");
                }
            }
            String modeLabel;
            if (result.isTestModeEnabled()) {
                modeLabel = "test-mode=on";
            } else {
                modeLabel = "test-mode=off";
            }
            out.println(
                    "Validation succeeded: "
                            + result.getEnabledBundleCount()
                            + " enabled bundle(s) ("
                            + result.getBundles().size()
                            + " total), "
                            + result.getTotalCompiledRules()
                            + " compiled rule(s) ["
                            + modeLabel
                            + "].");
            return EXIT_OK;
        } catch (RuntimeException ex) {
            err.println("Validation failed: " + ex.getMessage());
            Throwable cause = ex.getCause();
            if (cause != null && cause.getMessage() != null && !cause.getMessage().equals(ex.getMessage())) {
                err.println("Caused by: " + cause.getClass().getSimpleName() + ": " + cause.getMessage());
            }
            return EXIT_VALIDATION_FAILED;
        }
    }

    private static void printUsage(PrintStream stream) {
        stream.println("Usage: java -jar byterules-agent.jar --validate <path1> [path2 ...] [--test-mode]");
        stream.println("Options:");
        stream.println("  --validate <paths>  Validate bundle.toml manifests and compile Java/JEXL rules.");
        stream.println("                      Accepts multiple path arguments or " + File.pathSeparator + "-separated paths.");
        stream.println("  --test-mode         Include TEST-mode rules (also enabled via -Dbyterules.test.enabled=true).");
        stream.println("  -h, --help          Show this help message and exit.");
    }

    public static final class ValidationResult {

        private final List<ValidatedBundle> bundles;
        private final int enabledBundleCount;
        private final int totalCompiledRules;
        private final boolean testModeEnabled;

        public ValidationResult(
                List<ValidatedBundle> bundles,
                int enabledBundleCount,
                int totalCompiledRules,
                boolean testModeEnabled) {
            this.bundles = Collections.unmodifiableList(new ArrayList<>(bundles));
            this.enabledBundleCount = enabledBundleCount;
            this.totalCompiledRules = totalCompiledRules;
            this.testModeEnabled = testModeEnabled;
        }

        public List<ValidatedBundle> getBundles() {
            return bundles;
        }

        public int getEnabledBundleCount() {
            return enabledBundleCount;
        }

        public int getTotalCompiledRules() {
            return totalCompiledRules;
        }

        public boolean isTestModeEnabled() {
            return testModeEnabled;
        }
    }

    public static final class ValidatedBundle {

        private final String bundleId;
        private final String version;
        private final boolean enabled;
        private final int compiledRuleCount;

        public ValidatedBundle(
                String bundleId,
                String version,
                boolean enabled,
                int compiledRuleCount) {
            this.bundleId = bundleId;
            this.version = version;
            this.enabled = enabled;
            this.compiledRuleCount = compiledRuleCount;
        }

        public String getBundleId() {
            return bundleId;
        }

        public String getVersion() {
            return version;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public int getCompiledRuleCount() {
            return compiledRuleCount;
        }
    }
}
