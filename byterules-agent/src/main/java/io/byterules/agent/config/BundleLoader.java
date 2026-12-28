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
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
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
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;

public final class BundleLoader {

    public static final String MANIFEST_FILE_NAME = "bundle.toml";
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
                    "class_regex",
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

    public BundleLoader() {
    }

    public static boolean isTestModeEnabled() {
        String value = System.getProperty(TEST_ENABLED_PROPERTY);
        if (value == null) {
            return false;
        }
        return "true".equalsIgnoreCase(value.trim());
    }

    public RuleBundle loadBundle(Path bundleDirOrManifest) {
        return loadBundle(bundleDirOrManifest, isTestModeEnabled());
    }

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

    public RuleBundle parseBundle(String tomlContent, Path baseDirectory) {
        return parseBundle(tomlContent, baseDirectory, isTestModeEnabled());
    }

    public RuleBundle parseBundle(String tomlContent, Path baseDirectory, boolean testModeEnabled) {
        Path normalizedBaseDir = null;
        Path manifestFile = null;
        if (baseDirectory != null) {
            normalizedBaseDir = baseDirectory.toAbsolutePath().normalize();
            manifestFile = normalizedBaseDir.resolve(MANIFEST_FILE_NAME);
        }
        return parseBundle(tomlContent, normalizedBaseDir, manifestFile, testModeEnabled);
    }

    public BundleSet loadBundles(List<Path> paths) {
        return loadBundles(paths, isTestModeEnabled());
    }

    public BundleSet loadBundles(List<Path> paths, boolean testModeEnabled) {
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

        return new BundleSet(loadedBundles, testModeEnabled);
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

    private static List<Path> discoverChildBundleDirectories(Path parentDir) {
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
        Path relPath = validateRelativePath(rawIcon, "icon", "[bundle]", baseDirectory, position);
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
        if (hasClass && hasClasses) {
            throw new RuleConfigException(
                    "Keys 'class' and 'classes' are mutually exclusive in " + ruleLabel);
        }
        List<String> classes = new ArrayList<>();
        if (hasClass) {
            classes.add(requireNonBlankString(table, "class", ruleLabel));
        } else if (hasClasses) {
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
                            + ". Specify at least one of 'class', 'classes', 'supertype', or 'class_regex'.");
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
            Object rawParams = table.get("params");
            if (!(rawParams instanceof TomlArray)) {
                throw new RuleConfigException(
                        "Key 'params' must be an array of strings in " + ruleLabel);
            }
            TomlArray arr = (TomlArray) rawParams;
            params = new ArrayList<>();
            for (int i = 0; i < arr.size(); i++) {
                Object elem = arr.get(i);
                if (!(elem instanceof String) || ((String) elem).trim().isEmpty()) {
                    throw new RuleConfigException(
                            "Element params[" + i + "] must be a non-blank string in " + ruleLabel);
                }
                params.add(((String) elem).trim());
            }
        }
        return new TargetMatcherSpec(classes, supertype, classRegex, classRegexPattern, methods, params);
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
            Path resolved = resolveContainedPath(
                    rawHandler, "handler", ruleLabel, baseDirectory, table.inputPositionOf("handler"));
            return HandlerSource.javaFile(rawHandler, resolved);
        }
        if (hasExpr) {
            String rawExpr = requireNonBlankString(table, "expr", ruleLabel);
            return HandlerSource.jexlExpr(rawExpr);
        }
        String rawScript = requireNonBlankString(table, "script", ruleLabel);
        Path resolved = resolveContainedPath(
                rawScript, "script", ruleLabel, baseDirectory, table.inputPositionOf("script"));
        return HandlerSource.jexlScript(rawScript, resolved);
    }

    private static Path validateRelativePath(
            String rawPath,
            String key,
            String label,
            Path baseDirectory,
            TomlPosition position) {
        final Path path;
        try {
            path = Paths.get(rawPath);
        } catch (InvalidPathException e) {
            throw new RuleConfigException(
                    "Key '" + key + "' is not a valid path in " + label + formatPosition(position), e);
        }
        if (path.isAbsolute()) {
            throw new RuleConfigException(
                    "Key '" + key + "' must be a relative path within the bundle directory in "
                            + label + formatPosition(position));
        }
        Path normalized = path.normalize();
        if (normalized.startsWith("..")) {
            throw new RuleConfigException(
                    "Key '" + key + "' must not escape the bundle directory via '..' in "
                            + label + formatPosition(position));
        }
        if (baseDirectory != null) {
            Path resolved = baseDirectory.resolve(normalized).normalize();
            if (!resolved.startsWith(baseDirectory)) {
                throw new RuleConfigException(
                        "Key '" + key + "' escapes bundle directory '" + baseDirectory + "' in "
                                + label + formatPosition(position));
            }
            if (Files.exists(baseDirectory)) {
                verifyRealPathContainment(baseDirectory, resolved, key, label, position);
            }
        }
        return normalized;
    }

    private static void verifyRealPathContainment(
            Path baseDirectory,
            Path resolved,
            String key,
            String label,
            TomlPosition position) {
        try {
            Path realBase = baseDirectory.toRealPath();
            if (Files.exists(resolved)) {
                Path realResolved = resolved.toRealPath();
                if (!realResolved.startsWith(realBase)) {
                    throw new RuleConfigException(
                            "Key '" + key + "' escapes bundle directory '" + baseDirectory
                                    + "' via symbolic link in " + label + formatPosition(position));
                }
            } else if (Files.isSymbolicLink(resolved)) {
                Path parentReal = resolveNearestExistingAncestorRealPath(
                        baseDirectory, resolved.getParent(), realBase, key, label, position);
                Path linkTarget = Files.readSymbolicLink(resolved);
                Path targetCandidate;
                if (linkTarget.isAbsolute()) {
                    targetCandidate = linkTarget.normalize();
                } else {
                    targetCandidate = parentReal.resolve(linkTarget).normalize();
                }
                if (!targetCandidate.startsWith(realBase)) {
                    throw new RuleConfigException(
                            "Key '" + key + "' escapes bundle directory '" + baseDirectory
                                    + "' via symbolic link in " + label + formatPosition(position));
                }
            } else {
                resolveNearestExistingAncestorRealPath(
                        baseDirectory, resolved.getParent(), realBase, key, label, position);
            }
        } catch (IOException e) {
            throw new RuleConfigException(
                    "Failed to verify real path containment for key '" + key + "' in "
                            + label + formatPosition(position),
                    e);
        }
    }

    private static Path resolveNearestExistingAncestorRealPath(
            Path baseDirectory,
            Path startAncestor,
            Path realBase,
            String key,
            String label,
            TomlPosition position) throws IOException {
        Path ancestor = startAncestor;
        while (ancestor != null && ancestor.startsWith(baseDirectory)) {
            if (Files.exists(ancestor)) {
                Path realAncestor = ancestor.toRealPath();
                if (!realAncestor.startsWith(realBase)) {
                    throw new RuleConfigException(
                            "Key '" + key + "' escapes bundle directory '" + baseDirectory
                                    + "' via symbolic link in " + label + formatPosition(position));
                }
                return realAncestor;
            }
            if (ancestor.equals(baseDirectory)) {
                break;
            }
            ancestor = ancestor.getParent();
        }
        return realBase;
    }

    private static Path resolveContainedPath(
            String rawPath,
            String key,
            String label,
            Path baseDirectory,
            TomlPosition position) {
        Path normalized = validateRelativePath(rawPath, key, label, baseDirectory, position);
        if (baseDirectory == null) {
            return normalized;
        }
        return baseDirectory.resolve(normalized).normalize();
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
        TomlArray arr = table.getArray(key);
        if (arr == null) {
            throw new RuleConfigException("Key '" + key + "' must be an array of strings in " + label);
        }
        List<String> values = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            String item = arr.getString(i);
            if (item == null || item.trim().isEmpty()) {
                throw new RuleConfigException(
                        "Element " + key + "[" + i + "] must be a non-blank string in " + label);
            }
            values.add(item.trim());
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