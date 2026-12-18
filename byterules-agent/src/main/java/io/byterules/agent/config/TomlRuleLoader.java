package io.byterules.agent.config;

import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlInvalidTypeException;
import org.tomlj.TomlParseError;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlPosition;
import org.tomlj.TomlTable;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class TomlRuleLoader {

    public static final String TEST_ENABLED_PROPERTY = "byterules.test.enabled";

    private static final Logger LOGGER = Logger.getLogger(TomlRuleLoader.class.getName());

    private static final Set<String> ALLOWED_RULE_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "id",
                    "enabled",
                    "classes",
                    "supertype",
                    "class_regex",
                    "method",
                    "when",
                    "mode",
                    "action",
                    "message",
                    "handler",
                    "expr",
                    "script"
            ))
    );

    public TomlRuleLoader() {
    }

    public static boolean isTestModeEnabled() {
        String value = System.getProperty(TEST_ENABLED_PROPERTY);
        if (value == null) {
            return false;
        }
        return "true".equalsIgnoreCase(value.trim());
    }

    public RuleConfig load(Path rulesFile) {
        return load(rulesFile, isTestModeEnabled());
    }

    public RuleConfig load(Path rulesFile, boolean testModeEnabled) {
        if (rulesFile == null) {
            throw new RuleConfigException("rulesFile must not be null");
        }
        Path normalizedFile = rulesFile.toAbsolutePath().normalize();
        String content = RuleFiles.readUtf8File(normalizedFile, "Rules file", RuleConfigException::new);
        Path baseDir = normalizedFile.getParent();
        return parse(content, baseDir, testModeEnabled);
    }

    public RuleConfig parse(String tomlContent, Path baseDirectory) {
        return parse(tomlContent, baseDirectory, isTestModeEnabled());
    }

    public RuleConfig parse(String tomlContent, Path baseDirectory, boolean testModeEnabled) {
        if (tomlContent == null) {
            throw new RuleConfigException("TOML content must not be null");
        }
        Path normalizedBaseDir = null;
        if (baseDirectory != null) {
            normalizedBaseDir = baseDirectory.toAbsolutePath().normalize();
        }

        TomlParseResult result = Toml.parse(tomlContent);
        if (result.hasErrors()) {
            StringBuilder sb = new StringBuilder("Failed to parse TOML rules:");
            for (TomlParseError error : result.errors()) {
                sb.append(System.lineSeparator()).append("  - ").append(error.toString());
            }
            throw new RuleConfigException(sb.toString());
        }

        if (!result.contains("rules")) {
            return new RuleConfig(normalizedBaseDir, Collections.emptyList(), testModeEnabled);
        }
        if (!result.isArray("rules")) {
            throw new RuleConfigException("Top-level 'rules' must be a TOML array of tables ([[rules]])");
        }

        TomlArray rulesArray = result.getArray("rules");
        List<RuleDefinition> parsedRules = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        for (int i = 0; i < rulesArray.size(); i++) {
            Object rawElement = rulesArray.get(i);
            if (!(rawElement instanceof TomlTable)) {
                throw new RuleConfigException(
                        "Entry at rules[" + i + "] must be a TOML table ([[rules]])");
            }
            TomlTable table = (TomlTable) rawElement;
            RuleDefinition rule = parseRuleTable(table, i, normalizedBaseDir, seenIds);
            parsedRules.add(rule);
        }

        List<RuleDefinition> activeRules = new ArrayList<>();
        for (RuleDefinition rule : parsedRules) {
            if (rule.getMode() == RuleMode.TEST && !testModeEnabled) {
                LOGGER.log(
                        Level.FINE,
                        "Skipping TEST rule '{0}' because -D{1}=true is not enabled",
                        new Object[]{rule.getId(), TEST_ENABLED_PROPERTY});
            } else {
                activeRules.add(rule);
            }
        }

        return new RuleConfig(normalizedBaseDir, activeRules, testModeEnabled);
    }

    private RuleDefinition parseRuleTable(
            TomlTable table,
            int index,
            Path baseDirectory,
            Set<String> seenIds) {
        String ruleLabel = "rules[" + index + "]";
        try {
            for (String key : table.keySet()) {
                if (!ALLOWED_RULE_KEYS.contains(key)) {
                    throw new RuleConfigException(
                            "Unknown key '" + key + "' in " + ruleLabel + formatPosition(table.inputPositionOf(key)));
                }
            }

            String id = requireNonBlankString(table, "id", ruleLabel);
            ruleLabel = "rule '" + id + "' (rules[" + index + "])";
            if (!seenIds.add(id)) {
                throw new RuleConfigException("Duplicate rule id '" + id + "' at rules[" + index + "]");
            }

            boolean enabled = true;
            if (table.contains("enabled")) {
                Boolean enabledVal = table.getBoolean("enabled");
                if (enabledVal == null) {
                    throw new RuleConfigException("Key 'enabled' must be a boolean in " + ruleLabel);
                }
                enabled = enabledVal;
            }

            TargetMatcherSpec target = parseTargetMatcher(table, ruleLabel);

            RuleWhen when = parseEnum(table, "when", RuleWhen.class, RuleWhen.ENTRY, ruleLabel);
            RuleMode mode = parseEnum(table, "mode", RuleMode.class, RuleMode.SECURITY, ruleLabel);
            RuleAction action = parseEnum(table, "action", RuleAction.class, RuleAction.LOG, ruleLabel);

            String message = null;
            if (table.contains("message")) {
                String rawMessage = table.getString("message");
                if (rawMessage == null) {
                    throw new RuleConfigException("Key 'message' must be a string in " + ruleLabel);
                }
                message = rawMessage;
            }

            HandlerSource handlerSource = parseHandlerSource(table, ruleLabel, baseDirectory);

            return new RuleDefinition(id, enabled, target, when, mode, action, message, handlerSource);
        } catch (TomlInvalidTypeException e) {
            throw new RuleConfigException(
                    "Invalid type in " + ruleLabel + ": " + e.getMessage(), e);
        }
    }

    private TargetMatcherSpec parseTargetMatcher(TomlTable table, String ruleLabel) {
        List<String> classes = new ArrayList<>();
        if (table.contains("classes")) {
            TomlArray arr = table.getArray("classes");
            if (arr == null || arr.isEmpty()) {
                throw new RuleConfigException(
                        "Key 'classes' must be a non-empty array of strings in " + ruleLabel);
            }
            for (int i = 0; i < arr.size(); i++) {
                String cls = arr.getString(i);
                if (cls == null || cls.trim().isEmpty()) {
                    throw new RuleConfigException(
                            "Element classes[" + i + "] must be a non-blank string in " + ruleLabel);
                }
                classes.add(cls.trim());
            }
        }

        String supertype = null;
        if (table.contains("supertype")) {
            supertype = requireNonBlankString(table, "supertype", ruleLabel);
        }

        String classRegex = null;
        Pattern classRegexPattern = null;
        if (table.contains("class_regex")) {
            classRegex = requireNonBlankString(table, "class_regex", ruleLabel);
            try {
                classRegexPattern = Pattern.compile(classRegex);
            } catch (PatternSyntaxException e) {
                throw new RuleConfigException(
                        "Invalid 'class_regex' pattern '" + classRegex + "' in " + ruleLabel + ": " + e.getMessage(),
                        e);
            }
        }

        if (classes.isEmpty() && supertype == null && classRegexPattern == null) {
            throw new RuleConfigException(
                    "Missing target matcher in " + ruleLabel
                            + ". Specify at least one of 'classes', 'supertype', or 'class_regex'.");
        }

        String method = requireNonBlankString(table, "method", ruleLabel);
        return new TargetMatcherSpec(classes, supertype, classRegex, classRegexPattern, method);
    }

    private HandlerSource parseHandlerSource(TomlTable table, String ruleLabel, Path baseDirectory) {
        boolean hasHandler = table.contains("handler");
        boolean hasExpr = table.contains("expr");
        boolean hasScript = table.contains("script");

        int count = 0;
        if (hasHandler) {
            count++;
        }
        if (hasExpr) {
            count++;
        }
        if (hasScript) {
            count++;
        }

        if (count == 0) {
            throw new RuleConfigException(
                    "Missing handler source in " + ruleLabel
                            + ". Specify exactly one of 'handler', 'expr', or 'script'.");
        }
        if (count > 1) {
            throw new RuleConfigException(
                    "Conflicting handler sources in " + ruleLabel
                            + ". Specify only one of 'handler', 'expr', or 'script'.");
        }

        if (hasHandler) {
            String rawHandler = requireNonBlankString(table, "handler", ruleLabel);
            Path resolved = resolvePath(rawHandler, baseDirectory);
            return HandlerSource.javaFile(rawHandler, resolved);
        }
        if (hasExpr) {
            String rawExpr = requireNonBlankString(table, "expr", ruleLabel);
            return HandlerSource.jexlExpr(rawExpr);
        }
        String rawScript = requireNonBlankString(table, "script", ruleLabel);
        Path resolved = resolvePath(rawScript, baseDirectory);
        return HandlerSource.jexlScript(rawScript, resolved);
    }

    private static Path resolvePath(String rawPath, Path baseDirectory) {
        Path path = Paths.get(rawPath);
        if (path.isAbsolute() || baseDirectory == null) {
            return path.normalize();
        }
        return baseDirectory.resolve(path).normalize();
    }

    private static String requireNonBlankString(TomlTable table, String key, String ruleLabel) {
        if (!table.contains(key)) {
            throw new RuleConfigException("Missing required key '" + key + "' in " + ruleLabel);
        }
        String value = table.getString(key);
        if (value == null || value.trim().isEmpty()) {
            throw new RuleConfigException(
                    "Key '" + key + "' must be a non-blank string in " + ruleLabel
                            + formatPosition(table.inputPositionOf(key)));
        }
        return value.trim();
    }

    private static <E extends Enum<E>> E parseEnum(
            TomlTable table,
            String key,
            Class<E> enumType,
            E defaultValue,
            String ruleLabel) {
        if (!table.contains(key)) {
            return defaultValue;
        }
        String rawValue = requireNonBlankString(table, key, ruleLabel);
        try {
            return Enum.valueOf(enumType, rawValue.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new RuleConfigException(
                    "Invalid '" + key + "' value '" + rawValue + "' in " + ruleLabel
                            + ". Expected one of " + Arrays.toString(enumType.getEnumConstants()) + ".");
        }
    }

    private static String formatPosition(TomlPosition position) {
        if (position == null) {
            return "";
        }
        return " at line " + position.line() + ", column " + position.column();
    }
}
