package io.byterules.studio.authoring;

import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Headless-testable service for scaffolding new ByteRules bundles and appending new rules safely.
 */
public final class BundleScaffolder {

    private static final Pattern VALID_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._-]*$");
    private static final Pattern VALID_JAVA_CLASS_PATTERN = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");

    private final BundleLoader bundleLoader;

    /** Creates a scaffolder backed by a default {@link BundleLoader}. */
    public BundleScaffolder() {
        this(new BundleLoader());
    }

    /**
     * Creates a scaffolder using the given {@link BundleLoader}.
     *
     * @param bundleLoader bundle loader used to inspect existing bundles
     */
    public BundleScaffolder(BundleLoader bundleLoader) {
        this.bundleLoader = Objects.requireNonNull(bundleLoader, "bundleLoader must not be null");
    }

    /**
     * Creates a new bundle directory containing {@code bundle.toml}, an optional icon, and an
     * optional starter rule.
     *
     * @param request scaffolding parameters
     * @return paths to the created bundle directory, manifest, and optional starter handler/script
     */
    public ScaffoldResult createBundle(NewBundleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("NewBundleRequest must not be null");
        }
        String bundleId = validateIdentifier(request.getBundleId(), "Bundle ID");
        Path bundleDir = resolveNewBundleDirectory(request, bundleId);

        String bundleName = nonBlankOrDefault(request.getName(), bundleId);
        String version = nonBlankOrDefault(request.getVersion(), "1.0.0");
        String description = trimToEmpty(request.getDescription());

        RuleMode defaultMode = request.getDefaultMode();
        if (defaultMode == null) {
            defaultMode = RuleMode.SECURITY;
        }
        RuleAction defaultAction = request.getDefaultAction();
        if (defaultAction == null) {
            defaultAction = RuleAction.AUDIT;
        }

        ResolvedIcon icon = resolveBundleIcon(request.getStarterIcon(), request.getCustomIconPath());
        String manifestToml = buildBundleManifestHeaderToml(
                bundleId, bundleName, version, description, icon.fileName, defaultMode, defaultAction);
        Path manifestFile = writeBundleScaffoldFiles(bundleDir, icon, manifestToml);

        Path createdStarterFile = null;
        if (request.isIncludeStarterRule()) {
            NewRuleRequest starterRule = new NewRuleRequest(
                    bundleDir,
                    "starter-audit-rule",
                    RuleWhen.ENTRY,
                    defaultMode,
                    RuleAction.AUDIT,
                    "Starter rule triggered",
                    NewRuleRequest.TargetKind.CLASSES,
                    Collections.singletonList("com.example.SampleService"),
                    Collections.singletonList("execute"),
                    Collections.<String>emptyList(),
                    HandlerSourceType.JEXL_EXPR,
                    null,
                    null,
                    "argCount >= 0");
            ScaffoldResult ruleResult = addRule(starterRule);
            createdStarterFile = ruleResult.getCreatedHandlerOrScriptFile();
        }

        bundleLoader.loadBundle(bundleDir, true);
        return new ScaffoldResult(bundleDir, manifestFile, createdStarterFile);
    }

    private static Path resolveNewBundleDirectory(NewBundleRequest request, String bundleId) {
        Path parentDir = request.getParentDirectory();
        if (parentDir == null) {
            throw new IllegalArgumentException("Parent directory is required.");
        }
        Path normalizedParent = parentDir.toAbsolutePath().normalize();
        if (!Files.exists(normalizedParent) || !Files.isDirectory(normalizedParent)) {
            throw new IllegalArgumentException("Parent directory does not exist: " + normalizedParent);
        }
        Path bundleDir = normalizedParent.resolve(bundleId).normalize();
        if (!bundleDir.startsWith(normalizedParent) || bundleDir.equals(normalizedParent)) {
            throw new IllegalArgumentException("Invalid bundle directory path for ID: " + bundleId);
        }
        if (Files.exists(bundleDir)) {
            throw new IllegalArgumentException("Bundle directory already exists: " + bundleDir);
        }
        return bundleDir;
    }

    private static ResolvedIcon resolveBundleIcon(StarterBundleIcon starterIcon, Path customIconPath) {
        if (starterIcon != null && customIconPath != null) {
            throw new IllegalArgumentException("Specify either a starter icon or a custom icon file, not both.");
        }
        if (customIconPath != null) {
            Path normalizedIcon = customIconPath.toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalizedIcon) || !Files.isReadable(normalizedIcon)) {
                throw new IllegalArgumentException("Custom icon file does not exist or is not readable: " + normalizedIcon);
            }
            Path namePath = normalizedIcon.getFileName();
            if (namePath == null || !StarterBundleIcon.isSupportedIconExtension(namePath.toString())) {
                throw new IllegalArgumentException("Custom icon must be a .svg or .png file: " + normalizedIcon);
            }
            String lowerName = namePath.toString().toLowerCase(Locale.ROOT);
            String iconFileName;
            if (lowerName.endsWith(".svg")) {
                iconFileName = "icon.svg";
            } else {
                iconFileName = "icon.png";
            }
            try {
                long iconSize = Files.size(normalizedIcon);
                if (iconSize <= 0L) {
                    throw new IllegalArgumentException("Custom icon file is empty: " + normalizedIcon);
                }
                if (iconSize > StarterBundleIcon.MAX_ICON_FILE_BYTES) {
                    throw new IllegalArgumentException("Custom icon file exceeds maximum size of 256 KB: " + normalizedIcon);
                }
                return new ResolvedIcon(iconFileName, Files.readAllBytes(normalizedIcon));
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to read custom icon file " + normalizedIcon + ": " + ex.getMessage(), ex);
            }
        }
        if (starterIcon != null) {
            return new ResolvedIcon("icon.svg", readStarterIconBytes(starterIcon));
        }
        return new ResolvedIcon(null, null);
    }

    private static String buildBundleManifestHeaderToml(
            String bundleId,
            String bundleName,
            String version,
            String description,
            String iconFileName,
            RuleMode defaultMode,
            RuleAction defaultAction) {
        StringBuilder toml = new StringBuilder();
        toml.append("[bundle]\n");
        toml.append("id = ").append(quoteTomlString(bundleId)).append("\n");
        toml.append("name = ").append(quoteTomlString(bundleName)).append("\n");
        toml.append("version = ").append(quoteTomlString(version)).append("\n");
        if (!description.isEmpty()) {
            toml.append("description = ").append(quoteTomlString(description)).append("\n");
        }
        if (iconFileName != null) {
            toml.append("icon = ").append(quoteTomlString(iconFileName)).append("\n");
        }
        toml.append("enabled = true\n");
        toml.append("default_mode = ").append(quoteTomlString(defaultMode.name())).append("\n");
        toml.append("default_action = ").append(quoteTomlString(defaultAction.name())).append("\n");
        return toml.toString();
    }

    private static Path writeBundleScaffoldFiles(Path bundleDir, ResolvedIcon icon, String manifestToml) {
        Path manifestFile = bundleDir.resolve("bundle.toml");
        Path handlersDir = bundleDir.resolve("handlers");
        Path scriptsDir = bundleDir.resolve("scripts");
        try {
            Files.createDirectories(handlersDir);
            Files.createDirectories(scriptsDir);
            if (icon.fileName != null && icon.bytes != null) {
                Files.write(bundleDir.resolve(icon.fileName), icon.bytes);
            }
            Files.write(manifestFile, manifestToml.getBytes(StandardCharsets.UTF_8));
            return manifestFile;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to create bundle files in " + bundleDir + ": " + ex.getMessage(), ex);
        }
    }

    private static byte[] readStarterIconBytes(StarterBundleIcon starterIcon) {
        try (InputStream in = starterIcon.openStream()) {
            if (in == null) {
                throw new IllegalStateException("Starter icon resource not found: " + starterIcon.getResourcePath());
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Failed to read starter icon resource " + starterIcon.getResourcePath() + ": " + ex.getMessage(),
                    ex);
        }
    }

    /**
     * Appends a new rule table to an existing bundle manifest and generates any backing Java handler
     * or JEXL script file.
     *
     * @param request new rule specification
     * @return paths to the bundle directory, updated manifest, and optional created source file
     */
    public ScaffoldResult addRule(NewRuleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("NewRuleRequest must not be null");
        }
        Path rawBundleDir = request.getBundleDirectory();
        if (rawBundleDir == null) {
            throw new IllegalArgumentException("Bundle directory is required.");
        }
        Path bundleDir = rawBundleDir.toAbsolutePath().normalize();
        Path manifestFile = bundleDir.resolve("bundle.toml");
        if (!Files.exists(manifestFile) || !Files.isRegularFile(manifestFile)) {
            throw new IllegalArgumentException("bundle.toml does not exist in: " + bundleDir);
        }

        String ruleId = validateIdentifier(request.getRuleId(), "Rule ID");
        RuleBundle existingBundle = loadExistingBundleForNewRule(bundleDir, ruleId);

        RuleWhen when = request.getWhen();
        if (when == null) {
            when = RuleWhen.ENTRY;
        }
        RuleMode mode = request.getMode();
        if (mode == null) {
            mode = existingBundle.getMetadata().getDefaultMode();
            if (mode == null) {
                mode = RuleMode.SECURITY;
            }
        }
        RuleAction action = request.getAction();
        if (action == null) {
            action = existingBundle.getMetadata().getEffectiveDefaultAction();
        }
        String message = trimToEmpty(request.getMessage());

        NewRuleRequest.TargetKind targetKind = request.getTargetKind();
        if (targetKind == null) {
            throw new IllegalArgumentException("Target matcher kind is required.");
        }
        List<String> targetValues = cleanNonBlankList(request.getTargetValues());
        if (targetValues.isEmpty()) {
            throw new IllegalArgumentException("At least one target class or supertype value is required.");
        }
        if (targetKind != NewRuleRequest.TargetKind.CLASSES && targetValues.size() > 1) {
            throw new IllegalArgumentException(targetKind.name() + " requires a single value.");
        }

        List<String> methods = cleanNonBlankList(request.getMethods());
        if (methods.isEmpty()) {
            throw new IllegalArgumentException("At least one target method name is required.");
        }
        List<String> params = validateTargetParams(request.getParams());

        PreparedRuleArtifact artifact = validateAndPrepareRuleArtifact(bundleDir, ruleId, when, action, request);
        try {
            appendRuleBlock(
                    manifestFile,
                    ruleId,
                    when,
                    mode,
                    action,
                    message,
                    targetKind,
                    targetValues,
                    methods,
                    params,
                    artifact.tomlKey,
                    artifact.tomlValue);
        } catch (RuntimeException | Error ex) {
            if (artifact.createdFile != null) {
                try {
                    Files.deleteIfExists(artifact.createdFile);
                } catch (IOException suppressed) {
                    ex.addSuppressed(suppressed);
                }
            }
            throw ex;
        }

        return new ScaffoldResult(bundleDir, manifestFile, artifact.createdFile);
    }

    private RuleBundle loadExistingBundleForNewRule(Path bundleDir, String ruleId) {
        RuleBundle existingBundle = bundleLoader.loadBundle(bundleDir, true);
        for (RuleDefinition existingRule : existingBundle.getRules()) {
            if (existingRule.getId().equalsIgnoreCase(ruleId)) {
                throw new IllegalArgumentException("Duplicate rule ID '" + ruleId + "' in bundle '"
                        + existingBundle.getMetadata().getId() + "'.");
            }
        }
        return existingBundle;
    }

    private static List<String> validateTargetParams(List<String> rawParams) {
        List<String> params = cleanNonBlankList(rawParams);
        for (String paramType : params) {
            if ("*".equals(paramType)) {
                throw new IllegalArgumentException(
                        "Wildcard '*' is not supported in params; specify exact erased Java parameter types.");
            }
        }
        return params;
    }

    private static PreparedRuleArtifact validateAndPrepareRuleArtifact(
            Path bundleDir,
            String ruleId,
            RuleWhen when,
            RuleAction action,
            NewRuleRequest request) {
        HandlerSourceType sourceType = request.getHandlerSourceType();
        if (sourceType == null) {
            throw new IllegalArgumentException("Handler source type is required.");
        }
        if (sourceType == HandlerSourceType.JAVA_FILE) {
            String className = nonBlankOrDefault(request.getHandlerClassName(), suggestHandlerClassName(ruleId));
            if (!VALID_JAVA_CLASS_PATTERN.matcher(className).matches()) {
                throw new IllegalArgumentException("Invalid Java handler class name: " + className);
            }
            Path handlersDir = bundleDir.resolve("handlers").normalize();
            Path targetJavaFile = handlersDir.resolve(className + ".java").normalize();
            if (!targetJavaFile.startsWith(handlersDir)) {
                throw new IllegalArgumentException("Invalid handler path: " + targetJavaFile);
            }
            if (Files.exists(targetJavaFile)) {
                throw new IllegalArgumentException("Handler file already exists: " + targetJavaFile);
            }
            createJavaHandlerFile(handlersDir, targetJavaFile, className, ruleId, when, action);
            return new PreparedRuleArtifact(targetJavaFile, "handler", "handlers/" + className + ".java");
        }
        if (sourceType == HandlerSourceType.JEXL_SCRIPT) {
            String scriptName = nonBlankOrDefault(request.getScriptFileName(), ruleId + ".jexl");
            if (!scriptName.endsWith(".jexl")) {
                scriptName = scriptName + ".jexl";
            }
            if (!VALID_ID_PATTERN.matcher(scriptName).matches() || scriptName.contains("..")) {
                throw new IllegalArgumentException("Invalid JEXL script file name: " + scriptName);
            }
            Path scriptsDir = bundleDir.resolve("scripts").normalize();
            Path targetScriptFile = scriptsDir.resolve(scriptName).normalize();
            if (!targetScriptFile.startsWith(scriptsDir)) {
                throw new IllegalArgumentException("Invalid script path: " + targetScriptFile);
            }
            if (Files.exists(targetScriptFile)) {
                throw new IllegalArgumentException("Script file already exists: " + targetScriptFile);
            }
            createJexlScriptFile(scriptsDir, targetScriptFile, ruleId, when, action);
            return new PreparedRuleArtifact(targetScriptFile, "script", "scripts/" + scriptName);
        }
        String expr = trimToEmpty(request.getInlineExpression());
        if (expr.isEmpty()) {
            expr = "true";
        }
        return new PreparedRuleArtifact(null, "expr", expr);
    }

    private static final class ResolvedIcon {
        private final String fileName;
        private final byte[] bytes;

        private ResolvedIcon(String fileName, byte[] bytes) {
            this.fileName = fileName;
            this.bytes = bytes;
        }
    }

    private static final class PreparedRuleArtifact {
        private final Path createdFile;
        private final String tomlKey;
        private final String tomlValue;

        private PreparedRuleArtifact(Path createdFile, String tomlKey, String tomlValue) {
            this.createdFile = createdFile;
            this.tomlKey = tomlKey;
            this.tomlValue = tomlValue;
        }
    }

    /**
     * Suggests a valid PascalCase Java handler class name ending in {@code Handler} for a rule ID.
     *
     * @param ruleId raw rule identifier (may be {@code null} or blank)
     * @return suggested class name
     */
    public static String suggestHandlerClassName(String ruleId) {
        if (ruleId == null || ruleId.trim().isEmpty()) {
            return "CustomRuleHandler";
        }
        String[] parts = ruleId.trim().split("[^a-zA-Z0-9]+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0)));
                if (part.length() > 1) {
                    sb.append(part.substring(1));
                }
            }
        }
        if (sb.length() == 0) {
            return "CustomRuleHandler";
        }
        if (!Character.isJavaIdentifierStart(sb.charAt(0))) {
            sb.insert(0, "Rule");
        }
        String candidate = sb.toString();
        if (!candidate.endsWith("Handler")) {
            candidate = candidate + "Handler";
        }
        return candidate;
    }

    /**
     * Suggests a sanitized {@code .jexl} script filename for a rule ID.
     *
     * @param ruleId raw rule identifier (may be {@code null} or blank)
     * @return suggested script filename
     */
    public static String suggestScriptFileName(String ruleId) {
        if (ruleId == null || ruleId.trim().isEmpty()) {
            return "rule.jexl";
        }
        String sanitized = ruleId.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-zA-Z0-9._-]+", "-");
        if (sanitized.isEmpty() || !Character.isLetterOrDigit(sanitized.charAt(0))) {
            return "rule.jexl";
        }
        return sanitized + ".jexl";
    }

    private static void createJavaHandlerFile(
            Path handlersDir,
            Path targetFile,
            String className,
            String ruleId,
            RuleWhen when,
            RuleAction action) {
        StringBuilder java = new StringBuilder();
        java.append("import io.byterules.bootstrap.AbstractRuleHandler;\n");
        java.append("import io.byterules.bootstrap.InvocationContext;\n");
        java.append("import java.util.Map;\n\n");
        java.append("/**\n");
        java.append(" * Rule handler for '").append(ruleId).append("' (").append(action.name()).append(").\n");
        java.append(" * Use cast-free helpers for common types, for example:\n");
        java.append(" *   Map<?, ?> payload = returnMap(ctx);\n");
        java.append(" *   String arg0 = argString(ctx, 0);\n");
        java.append(" * Explicit casts are only needed for custom types via argAs/returnValueAs.\n");
        java.append(" */\n");
        java.append("public final class ").append(className).append(" extends AbstractRuleHandler {\n\n");
        if (when == RuleWhen.ENTRY || when == RuleWhen.BOTH) {
            java.append("    @Override\n");
            java.append("    public void onEnter(InvocationContext ctx) {\n");
            if (action == RuleAction.BLOCK) {
                java.append("        // Call enforce(ctx) or enforce(ctx, \"reason\") to block execution\n");
                java.append("        audit(ctx, \"Evaluated ").append(ruleId).append(" on entry\");\n");
            } else {
                java.append("        audit(ctx, \"Evaluated ").append(ruleId).append(" on entry\");\n");
            }
            java.append("    }\n");
            if (when == RuleWhen.BOTH) {
                java.append("\n");
            }
        }
        if (when == RuleWhen.EXIT || when == RuleWhen.BOTH) {
            java.append("    @Override\n");
            java.append("    public void onExit(InvocationContext ctx) {\n");
            if (action == RuleAction.INJECT) {
                java.append("        // Example: Map<?, ?> value = returnMap(ctx);\n");
                java.append("        // ctx.setReturnValue(updatedValue);\n");
            }
            java.append("        audit(ctx, \"Evaluated ").append(ruleId).append(" on exit\");\n");
            java.append("    }\n");
        }
        java.append("}\n");

        try {
            Files.createDirectories(handlersDir);
            Files.write(targetFile, java.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write Java handler " + targetFile + ": " + ex.getMessage(), ex);
        }
    }

    private static void createJexlScriptFile(
            Path scriptsDir,
            Path targetFile,
            String ruleId,
            RuleWhen when,
            RuleAction action) {
        StringBuilder script = new StringBuilder();
        script.append("// JEXL rule script for '").append(ruleId).append("' (")
                .append(when.name()).append(" / ").append(action.name()).append(")\n");
        script.append("// Available: ctx, self, args, argCount, arg0..arg3, signature, returnValue, thrown, user, rule, ruleContext, globalContext, text, sql, http, net, proc, pii\n");
        script.append("if (argCount > 0 && arg0 != null) {\n");
        script.append("    ctx.audit('Inspected arg0 for ").append(ruleId).append("');\n");
        script.append("}\n");
        script.append("false;\n");

        try {
            Files.createDirectories(scriptsDir);
            Files.write(targetFile, script.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write JEXL script " + targetFile + ": " + ex.getMessage(), ex);
        }
    }

    private static void appendRuleBlock(
            Path manifestFile,
            String ruleId,
            RuleWhen when,
            RuleMode mode,
            RuleAction action,
            String message,
            NewRuleRequest.TargetKind targetKind,
            List<String> targetValues,
            List<String> methods,
            List<String> params,
            String handlerTomlKey,
            String handlerTomlValue) {
        try {
            String existing = new String(Files.readAllBytes(manifestFile), StandardCharsets.UTF_8);
            StringBuilder updated = new StringBuilder(existing);
            if (!existing.isEmpty() && !existing.endsWith("\n")) {
                updated.append("\n");
            }
            if (!existing.isEmpty() && !existing.endsWith("\n\n")) {
                updated.append("\n");
            }
            updated.append("[[rules]]\n");
            updated.append("id = ").append(quoteTomlString(ruleId)).append("\n");
            if (targetKind == NewRuleRequest.TargetKind.CLASSES) {
                if (targetValues.size() == 1) {
                    updated.append("class = ").append(quoteTomlString(targetValues.get(0))).append("\n");
                } else {
                    updated.append("classes = ").append(formatTomlArray(targetValues)).append("\n");
                }
            } else {
                updated.append("supertype = ").append(quoteTomlString(targetValues.get(0))).append("\n");
            }
            if (methods.size() == 1) {
                updated.append("method = ").append(quoteTomlString(methods.get(0))).append("\n");
            } else {
                updated.append("methods = ").append(formatTomlArray(methods)).append("\n");
            }
            if (!params.isEmpty()) {
                updated.append("params = ").append(formatTomlArray(params)).append("\n");
            }
            updated.append("when = ").append(quoteTomlString(when.name())).append("\n");
            updated.append("mode = ").append(quoteTomlString(mode.name())).append("\n");
            updated.append("action = ").append(quoteTomlString(action.name())).append("\n");
            if (!message.isEmpty()) {
                updated.append("message = ").append(quoteTomlString(message)).append("\n");
            }
            updated.append(handlerTomlKey).append(" = ").append(quoteTomlString(handlerTomlValue)).append("\n");

            Files.write(manifestFile, updated.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to append rule to " + manifestFile + ": " + ex.getMessage(), ex);
        }
    }

    private static String validateIdentifier(String raw, String label) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        String trimmed = raw.trim();
        if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
            throw new IllegalArgumentException(label + " must not contain path separators or '..'.");
        }
        if (!VALID_ID_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException(label + " must match [a-zA-Z0-9][a-zA-Z0-9._-]*: " + trimmed);
        }
        return trimmed;
    }

    private static List<String> cleanNonBlankList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> cleaned = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                cleaned.add(value.trim());
            }
        }
        return cleaned;
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        return value.trim();
    }

    private static String trimToEmpty(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    private static String formatTomlArray(List<String> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(quoteTomlString(items.get(i)));
        }
        sb.append("]");
        return sb.toString();
    }
    static String quoteTomlString(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\') {
                sb.append("\\\\");
            } else if (ch == '\"') {
                sb.append("\\\"");
            } else if (ch == '\b') {
                sb.append("\\b");
            } else if (ch == '\f') {
                sb.append("\\f");
            } else if (ch == '\n') {
                sb.append("\\n");
            } else if (ch == '\r') {
                sb.append("\\r");
            } else if (ch == '\t') {
                sb.append("\\t");
            } else if (ch < 0x20 || ch == 0x7F) {
                sb.append(String.format(Locale.ROOT, "\\u%04X", Integer.valueOf((int) ch)));
            } else {
                sb.append(ch);
            }
        }
        sb.append("\"");
        return sb.toString();
    }
}
