package io.byterules.agent.config;

import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlInvalidTypeException;
import org.tomlj.TomlParseError;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlPosition;
import org.tomlj.TomlTable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Parses and validates {@code bundle.toml} manifests into immutable {@link RuleBundle}
 * instances, enforcing path-containment and manifest schema rules.
 */
public final class BundleLoader {

    /** Standard manifest filename discovered inside bundle directories. */
    public static final String MANIFEST_FILE_NAME = "bundle.toml";

    /** System property that enables loading {@link RuleMode#TEST} rules when set to {@code true}. */
    public static final String TEST_ENABLED_PROPERTY = "byterules.test.enabled";

    private static final Logger LOGGER = Logger.getLogger(BundleLoader.class.getName());

    private static final Set<String> ALLOWED_TOP_LEVEL_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("bundle", "rules"))
    );

    private static final Set<String> ALLOWED_BUNDLE_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "id",
                    "name",
                    "version",
                    "description",
                    "category",
                    "tags",
                    "author",
                    "date",
                    "license",
                    "url",
                    "repository",
                    "icon",
                    "enabled",
                    "default_mode",
                    "default_action",
                    "jexl_allow"
            ))
    );

    private static final Set<String> ALLOWED_RULE_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "id",
                    "enabled",
                    "class",
                    "classes",
                    "supertype",
                    "method",
                    "methods",
                    "params",
                    "when",
                    "mode",
                    "action",
                    "message",
                    "handler",
                    "expr",
                    "script"
            ))
    );

    /** Creates a new {@link BundleLoader}. */
    public BundleLoader() {
    }

    /** Returns {@code true} if the {@value #TEST_ENABLED_PROPERTY} system property is {@code true}. */
    public static boolean isTestModeEnabled() {
        String value = System.getProperty(TEST_ENABLED_PROPERTY);
        if (value == null) {
            return false;
        }
        return "true".equalsIgnoreCase(value.trim());
    }

    /**
     * Loads and validates a single bundle from either a bundle directory (containing
     * {@value #MANIFEST_FILE_NAME}) or an explicit manifest file path.
     *
     * @param bundleDirOrManifest path to a bundle directory or manifest file
     * @param testModeEnabled whether rules with {@link RuleMode#TEST} should be activated
     * @return the parsed {@link RuleBundle}
     * @throws RuleConfigException if the path is missing, invalid, or fails manifest validation
     */
    public RuleBundle loadBundle(Path bundleDirOrManifest, boolean testModeEnabled) {
        if (bundleDirOrManifest == null) {
            throw new RuleConfigException("bundleDirOrManifest must not be null");
        }
        Path normalized = bundleDirOrManifest.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            throw new RuleConfigException("Bundle path does not exist: " + normalized);
        }

        Path manifestFile;
        Path baseDirectory;
        if (Files.isDirectory(normalized)) {
            manifestFile = normalized.resolve(MANIFEST_FILE_NAME).normalize();
            baseDirectory = normalized;
        } else if (Files.isRegularFile(normalized)) {
            manifestFile = normalized;
            baseDirectory = normalized.getParent();
        } else {
            throw new RuleConfigException("Bundle path is neither a file nor a directory: " + normalized);
        }

        String content = RuleFiles.readUtf8File(manifestFile, "Bundle manifest", RuleConfigException::new);
        return parseBundle(content, baseDirectory, manifestFile, testModeEnabled);
    }

    /**
     * Parses raw TOML manifest content relative to an optional base directory.
     *
     * @param tomlContent the TOML manifest text
     * @param baseDirectory base directory used for relative handler/script/icon resolution (may be {@code null})
     * @param testModeEnabled whether rules with {@link RuleMode#TEST} should be activated
     * @return the parsed {@link RuleBundle}
     * @throws RuleConfigException if the manifest fails validation
     */
    public RuleBundle parseBundle(String tomlContent, Path baseDirectory, boolean testModeEnabled) {
        Path normalizedBaseDir = null;
        Path manifestFile = null;
        if (baseDirectory != null) {
            normalizedBaseDir = baseDirectory.toAbsolutePath().normalize();
            manifestFile = normalizedBaseDir.resolve(MANIFEST_FILE_NAME);
        }
        return parseBundle(tomlContent, normalizedBaseDir, manifestFile, testModeEnabled);
    }

    /**
     * Loads one or more bundle manifests, directories, or parent directories containing child bundle
     * subdirectories, rejecting duplicate bundle IDs.
     *
     * @param paths bundle files, bundle directories, or parent directories to scan
     * @param testModeEnabled whether rules with {@link RuleMode#TEST} should be activated
     * @return an unmodifiable list of loaded {@link RuleBundle} instances
     * @throws RuleConfigException if any path fails to load or duplicate bundle IDs are encountered
     */
    public List<RuleBundle> loadBundles(List<Path> paths, boolean testModeEnabled) {
        if (paths == null || paths.isEmpty()) {
            throw new RuleConfigException("At least one bundle path must be specified");
        }

        List<RuleBundle> loadedBundles = new ArrayList<>();
        Set<String> seenBundleIds = new HashSet<>();

        for (Path rawPath : paths) {
            if (rawPath == null) {
                throw new RuleConfigException("Bundle path must not be null");
            }
            Path normalized = rawPath.toAbsolutePath().normalize();
            if (!Files.exists(normalized)) {
                throw new RuleConfigException("Bundle path does not exist: " + normalized);
            }

            if (Files.isRegularFile(normalized)) {
                RuleBundle bundle = loadBundle(normalized, testModeEnabled);
                addUniqueBundle(bundle, loadedBundles, seenBundleIds);
            } else if (Files.isDirectory(normalized)) {
                Path directManifest = normalized.resolve(MANIFEST_FILE_NAME);
                if (Files.isRegularFile(directManifest)) {
                    RuleBundle bundle = loadBundle(normalized, testModeEnabled);
                    addUniqueBundle(bundle, loadedBundles, seenBundleIds);
                } else {
                    List<Path> childBundleDirs = discoverChildBundleDirectories(normalized);
                    for (Path childDir : childBundleDirs) {
                        RuleBundle bundle = loadBundle(childDir, testModeEnabled);
                        addUniqueBundle(bundle, loadedBundles, seenBundleIds);
                    }
                }
            } else {
                throw new RuleConfigException("Bundle path is neither a file nor a directory: " + normalized);
            }
        }

        return Collections.unmodifiableList(new ArrayList<>(loadedBundles));
    }

    private static void addUniqueBundle(
            RuleBundle bundle,
            List<RuleBundle> loadedBundles,
            Set<String> seenBundleIds) {
        String bundleId = bundle.getMetadata().getId();
        if (!seenBundleIds.add(bundleId)) {
            throw new RuleConfigException("Duplicate bundle id '" + bundleId + "'");
        }
        loadedBundles.add(bundle);
    }

    /**
     * Lists immediate child directories of {@code parentDir} that contain a
     * {@value #MANIFEST_FILE_NAME} file, sorted by directory name.
     *
     * @param parentDir parent directory to scan
     * @return sorted list of discovered bundle directories
     * @throws RuleConfigException if scanning {@code parentDir} fails
     */
    public static List<Path> discoverChildBundleDirectories(Path parentDir) {
        List<Path> childBundles = new ArrayList<>();
        try (Stream<Path> entries = Files.list(parentDir)) {
            entries.filter(Files::isDirectory)
                    .filter(dir -> Files.isRegularFile(dir.resolve(MANIFEST_FILE_NAME)))
                    .sorted(Comparator.comparing(dir -> dir.getFileName().toString()))
                    .forEach(childBundles::add);
        } catch (IOException e) {
            throw new RuleConfigException("Failed to scan bundle directory: " + parentDir, e);
        }
        return childBundles;
    }

    private RuleBundle parseBundle(
            String tomlContent,
            Path baseDirectory,
            Path manifestFile,
            boolean testModeEnabled) {
        if (tomlContent == null) {
            throw new RuleConfigException("TOML content must not be null");
        }
        Path normalizedBaseDir = null;
        if (baseDirectory != null) {
            normalizedBaseDir = baseDirectory.toAbsolutePath().normalize();
        }

        TomlParseResult result = Toml.parse(tomlContent);
        if (result.hasErrors()) {
            StringBuilder sb = new StringBuilder("Failed to parse bundle TOML:");
            for (TomlParseError error : result.errors()) {
                sb.append(System.lineSeparator()).append("  - ").append(error.toString());
            }
            throw new RuleConfigException(sb.toString());
        }

        for (String topKey : result.keySet()) {
            if (!ALLOWED_TOP_LEVEL_KEYS.contains(topKey)) {
                throw new RuleConfigException(
                        "Unknown top-level key '" + topKey + "'" + formatPosition(result.inputPositionOf(topKey)));
            }
        }

        if (!result.contains("bundle") || !result.isTable("bundle")) {
            throw new RuleConfigException("Missing required [bundle] table in bundle manifest");
        }

        TomlTable bundleTable = result.getTable("bundle");
        BundleMetadata metadata = parseBundleMetadata(bundleTable, normalizedBaseDir);

        List<RuleDefinition> activeRules = new ArrayList<>();
        List<RuleDefinition> skippedRules = new ArrayList<>();
        if (result.contains("rules")) {
            if (!result.isArray("rules")) {
                throw new RuleConfigException("Top-level 'rules' must be a TOML array of tables ([[rules]])");
            }
            TomlArray rulesArray = result.getArray("rules");
            Set<String> seenRuleIds = new HashSet<>();
            for (int i = 0; i < rulesArray.size(); i++) {
                Object rawElement = rulesArray.get(i);
                if (!(rawElement instanceof TomlTable)) {
                    throw new RuleConfigException(
                            "Entry at rules[" + i + "] must be a TOML table ([[rules]])");
                }
                TomlTable table = (TomlTable) rawElement;
                RuleDefinition rule = parseRuleTable(table, i, normalizedBaseDir, metadata, seenRuleIds);
                if (rule.getMode() == RuleMode.TEST && !testModeEnabled) {
                    skippedRules.add(rule);
                    LOGGER.log(
                            Level.FINE,
                            "Skipping TEST rule '{0}' because -D{1}=true is not enabled",
                            new Object[]{rule.getQualifiedId(), TEST_ENABLED_PROPERTY});
                } else {
                    activeRules.add(rule);
                }
            }
        }

        return new RuleBundle(normalizedBaseDir, manifestFile, metadata, activeRules, skippedRules);
    }

    private BundleMetadata parseBundleMetadata(TomlTable table, Path baseDirectory) {
        String label = "[bundle]";
        try {
            for (String key : table.keySet()) {
                if (!ALLOWED_BUNDLE_KEYS.contains(key)) {
                    throw new RuleConfigException(
                            "Unknown key '" + key + "' in " + label + formatPosition(table.inputPositionOf(key)));
                }
            }

            String id = requireNonBlankString(table, "id", label);
            String name = requireNonBlankString(table, "name", label);
            String version = requireNonBlankString(table, "version", label);

            String description = optionalString(table, "description", label);
            String category = optionalString(table, "category", label);
            List<String> tags = parseStringArray(table, "tags", label);
            String author = optionalString(table, "author", label);
            String date = parseDate(table, "date", label);
            String license = optionalString(table, "license", label);
            String url = optionalString(table, "url", label);
            String repository = optionalString(table, "repository", label);

            String icon = null;
            Path iconPath = null;
            if (table.contains("icon")) {
                icon = requireNonBlankString(table, "icon", label);
                iconPath = validateAndResolveIconPath(icon, baseDirectory, table.inputPositionOf("icon"));
            }

            boolean enabled = true;
            if (table.contains("enabled")) {
                Boolean enabledVal = table.getBoolean("enabled");
                if (enabledVal == null) {
                    throw new RuleConfigException("Key 'enabled' must be a boolean in " + label);
                }
                enabled = enabledVal;
            }

            RuleMode defaultMode = parseEnum(table, "default_mode", RuleMode.class, RuleMode.SECURITY, label);
            RuleAction defaultAction = null;
            if (table.contains("default_action")) {
                defaultAction = parseEnum(table, "default_action", RuleAction.class, null, label);
            }
            List<String> jexlAllow = parseStringArray(table, "jexl_allow", label);
            for (String allow : jexlAllow) {
                if ("*".equals(allow)) {
                    throw new RuleConfigException(
                            "Wildcard '*' is not allowed in 'jexl_allow' in " + label
                                    + "; specify package patterns like 'com.example.domain.*'");
                }
            }

            return new BundleMetadata(
                    id,
                    name,
                    version,
                    description,
                    category,
                    tags,
                    author,
                    date,
                    license,
                    url,
                    repository,
                    icon,
                    iconPath,
                    enabled,
                    defaultMode,
                    defaultAction,
                    jexlAllow);
        } catch (TomlInvalidTypeException e) {
            throw new RuleConfigException("Invalid type in " + label + ": " + e.getMessage(), e);
        }
    }

    private static Path validateAndResolveIconPath(String rawIcon, Path baseDirectory, TomlPosition position) {
        Path relPath = RuleFiles.validateRelativePath(
                rawIcon, "icon", "[bundle]" + formatPosition(position), baseDirectory);
        String lower = rawIcon.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".svg") && !lower.endsWith(".png")) {
            throw new RuleConfigException(
                    "Key 'icon' must reference a .svg or .png file in [bundle]" + formatPosition(position));
        }
        if (baseDirectory != null) {
            Path resolved = baseDirectory.resolve(relPath).normalize();
            if (!Files.isRegularFile(resolved)) {
                throw new RuleConfigException(
                        "Bundle icon file does not exist: " + resolved + formatPosition(position));
            }
            return resolved;
        }
        return relPath;
    }

    private RuleDefinition parseRuleTable(
            TomlTable table,
            int index,
            Path baseDirectory,
            BundleMetadata metadata,
            Set<String> seenRuleIds) {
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
            if (!seenRuleIds.add(id)) {
                throw new RuleConfigException(
                        "Duplicate rule id '" + id + "' in bundle '" + metadata.getId() + "' at rules[" + index + "]");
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
            RuleMode mode = parseEnum(table, "mode", RuleMode.class, metadata.getDefaultMode(), ruleLabel);
            RuleAction action = parseEnum(
                    table,
                    "action",
                    RuleAction.class,
                    metadata.getEffectiveDefaultAction(),
                    ruleLabel);

            String message = optionalString(table, "message", ruleLabel);
            HandlerSource handlerSource = parseHandlerSource(table, ruleLabel, baseDirectory);

            return new RuleDefinition(
                    metadata.getId(),
                    id,
                    enabled,
                    target,
                    when,
                    mode,
                    action,
                    message,
                    handlerSource);
        } catch (TomlInvalidTypeException e) {
            throw new RuleConfigException("Invalid type in " + ruleLabel + ": " + e.getMessage(), e);
        }
    }

    private TargetMatcherSpec parseTargetMatcher(TomlTable table, String ruleLabel) {
        boolean hasClass = table.contains("class");
        boolean hasClasses = table.contains("classes");
        boolean hasSupertype = table.contains("supertype");
        int targetCount = 0;
        if (hasClass) {
            targetCount++;
        }
        if (hasClasses) {
            targetCount++;
        }
        if (hasSupertype) {
            targetCount++;
        }
        if (targetCount == 0) {
            throw new RuleConfigException(
                    "Missing target matcher in " + ruleLabel
                            + ". Specify exactly one of 'class', 'classes', or 'supertype'.");
        }
        if (targetCount > 1) {
            throw new RuleConfigException(
                    "Keys 'class', 'classes', and 'supertype' are mutually exclusive in " + ruleLabel);
        }

        List<String> classes = new ArrayList<>();
        if (hasClass) {
            classes.add(requireNonBlankString(table, "class", ruleLabel));
        } else if (hasClasses) {
            classes.addAll(parseStringArray(table, "classes", ruleLabel));
            if (classes.isEmpty()) {
                throw new RuleConfigException(
                        "Key 'classes' must be a non-empty array of strings in " + ruleLabel);
            }
        }

        String supertype = null;
        if (hasSupertype) {
            supertype = requireNonBlankString(table, "supertype", ruleLabel);
        }

        boolean hasMethod = table.contains("method");
        boolean hasMethods = table.contains("methods");
        if (hasMethod && hasMethods) {
            throw new RuleConfigException(
                    "Keys 'method' and 'methods' are mutually exclusive in " + ruleLabel);
        }
        if (!hasMethod && !hasMethods) {
            throw new RuleConfigException(
                    "Missing 'method' or 'methods' in " + ruleLabel);
        }
        List<String> methods;
        if (hasMethod) {
            methods = Collections.singletonList(requireNonBlankString(table, "method", ruleLabel));
        } else {
            methods = parseStringArray(table, "methods", ruleLabel);
            if (methods.isEmpty()) {
                throw new RuleConfigException(
                        "Key 'methods' must be a non-empty array of strings in " + ruleLabel);
            }
        }

        List<String> params = null;
        if (table.contains("params")) {
            params = parseStringArray(table, "params", ruleLabel);
            for (String paramType : params) {
                if ("*".equals(paramType)) {
                    throw new RuleConfigException(
                            "Wildcard '*' is not supported in 'params' in " + ruleLabel
                                    + "; specify exact erased Java parameter types.");
                }
            }
        }
        return new TargetMatcherSpec(classes, supertype, methods, params);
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
            Path resolved = RuleFiles.resolveContainedPath(
                    rawHandler, "handler", ruleLabel + formatPosition(table.inputPositionOf("handler")), baseDirectory);
            return HandlerSource.javaFile(rawHandler, resolved);
        }
        if (hasExpr) {
            String rawExpr = requireNonBlankString(table, "expr", ruleLabel);
            return HandlerSource.jexlExpr(rawExpr);
        }
        String rawScript = requireNonBlankString(table, "script", ruleLabel);
        Path resolved = RuleFiles.resolveContainedPath(
                rawScript, "script", ruleLabel + formatPosition(table.inputPositionOf("script")), baseDirectory);
        return HandlerSource.jexlScript(rawScript, resolved);
    }

    private static String optionalString(TomlTable table, String key, String label) {
        if (!table.contains(key)) {
            return null;
        }
        String value = table.getString(key);
        if (value == null) {
            throw new RuleConfigException("Key '" + key + "' must be a string in " + label);
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    private static List<String> parseStringArray(TomlTable table, String key, String label) {
        if (!table.contains(key)) {
            return Collections.emptyList();
        }
        Object raw = table.get(key);
        if (!(raw instanceof TomlArray)) {
            throw new RuleConfigException("Key '" + key + "' must be an array of strings in " + label);
        }
        TomlArray arr = (TomlArray) raw;
        List<String> values = new ArrayList<>(arr.size());
        for (int i = 0; i < arr.size(); i++) {
            Object elem = arr.get(i);
            if (!(elem instanceof String) || ((String) elem).trim().isEmpty()) {
                throw new RuleConfigException(
                        "Element " + key + "[" + i + "] must be a non-blank string in " + label);
            }
            values.add(((String) elem).trim());
        }
        return values;
    }

    private static String parseDate(TomlTable table, String key, String label) {
        if (!table.contains(key)) {
            return null;
        }
        Object raw = table.get(key);
        if (raw instanceof LocalDate) {
            return raw.toString();
        }
        if (raw instanceof String) {
            String trimmed = ((String) raw).trim();
            if (trimmed.isEmpty()) {
                throw new RuleConfigException(
                        "Key '" + key + "' must not be blank in " + label
                                + formatPosition(table.inputPositionOf(key)));
            }
            return trimmed;
        }
        throw new RuleConfigException(
                "Key '" + key + "' must be an ISO-8601 date or string in " + label
                        + formatPosition(table.inputPositionOf(key)));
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