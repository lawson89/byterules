package io.byterules.studio.authoring;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses TOML, Janino, and JEXL error messages into structured click-to-jump ValidationDiagnostics.
 */
public final class DiagnosticParser {

    // Tuweni TOML syntax error: "... (line 12, col 5)"
    private static final Pattern TUWENI_TOML_POS_PATTERN = Pattern.compile("\\(line\\s+(\\d+),\\s*col\\s+(\\d+)\\)");
    // BundleLoader semantic error: "... at line 12, column 5"
    private static final Pattern LOADER_TOML_POS_PATTERN = Pattern.compile("at\\s+line\\s+(\\d+),\\s*column\\s+(\\d+)");
    // Janino error: "File 'path/to/Handler.java', Line 14, Column 9: ..."
    private static final Pattern JANINO_FILE_POS_PATTERN = Pattern.compile(
            "File\\s+'([^']+)',\\s*Line\\s+(\\d+),\\s*Column\\s+(\\d+):?\\s*(.*)");
    // Janino single-file prefix: "Janino compilation failed for 'path/to/Handler.java': ..."
    private static final Pattern JANINO_SINGLE_FILE_PATTERN = Pattern.compile(
            "Janino compilation failed for '([^']+)':\\s*(.*)");
    // JEXL script error: "Failed to compile JEXL script 'path/to/script.jexl' for rule '...': ... @3:12 ..."
    private static final Pattern JEXL_SCRIPT_PATTERN = Pattern.compile(
            "Failed to compile JEXL script '([^']+)'(?:\\s+for rule '([^']+)')?:\\s*(.*)");
    // JEXL expression error: "Failed to compile JEXL expression for rule 'bundle:rule': ... @1:8 ..."
    private static final Pattern JEXL_EXPR_PATTERN = Pattern.compile(
            "Failed to compile JEXL expression for rule '([^']+)':\\s*(.*)");
    // JEXL position marker: "@line:column"
    private static final Pattern JEXL_AT_POS_PATTERN = Pattern.compile("@(\\d+):(\\d+)");

    private DiagnosticParser() {
    }

    public static List<ValidationDiagnostic> parseThrowable(Throwable error, Path defaultManifestPath) {
        if (error == null) {
            return Collections.emptyList();
        }
        StringBuilder combined = new StringBuilder();
        Throwable cursor = error;
        int depth = 0;
        while (cursor != null && depth < 8) {
            String msg = cursor.getMessage();
            if (msg != null && !msg.trim().isEmpty()) {
                if (combined.length() > 0 && combined.indexOf(msg) < 0) {
                    combined.append("\n").append(msg);
                } else if (combined.length() == 0) {
                    combined.append(msg);
                }
            }
            cursor = cursor.getCause();
            depth++;
        }
        return parse(combined.toString(), defaultManifestPath);
    }

    public static List<ValidationDiagnostic> parse(String errorMessage, Path defaultManifestPath) {
        if (errorMessage == null || errorMessage.trim().isEmpty()) {
            return Collections.emptyList();
        }

        List<ValidationDiagnostic> diagnostics = new ArrayList<>();
        String[] lines = errorMessage.split("\r?\n");

        // 1. Check for Janino File '...', Line N, Column M (can appear on any line, even multiple)
        Path fallbackJaninoFile = null;
        for (String line : lines) {
            Matcher singleMatcher = JANINO_SINGLE_FILE_PATTERN.matcher(line);
            if (singleMatcher.find()) {
                fallbackJaninoFile = resolvePath(singleMatcher.group(1), defaultManifestPath);
            }
            Matcher janinoMatcher = JANINO_FILE_POS_PATTERN.matcher(line);
            if (janinoMatcher.find()) {
                Path file = resolvePath(janinoMatcher.group(1), defaultManifestPath);
                int lineNum = parsePositiveInt(janinoMatcher.group(2), 1);
                int colNum = parsePositiveInt(janinoMatcher.group(3), 1);
                String detail = janinoMatcher.group(4).trim();
                if (detail.isEmpty()) {
                    detail = line.trim();
                }
                diagnostics.add(new ValidationDiagnostic(
                        ValidationDiagnostic.Severity.ERROR, file, lineNum, colNum, detail));
            }
        }
        if (!diagnostics.isEmpty()) {
            return diagnostics;
        }
        if (fallbackJaninoFile != null) {
            diagnostics.add(new ValidationDiagnostic(
                    ValidationDiagnostic.Severity.ERROR, fallbackJaninoFile, 1, 1, errorMessage.trim()));
            return diagnostics;
        }

        // 2. Check for JEXL script error
        Matcher jexlScriptMatcher = JEXL_SCRIPT_PATTERN.matcher(errorMessage);
        if (jexlScriptMatcher.find()) {
            Path scriptPath = resolvePath(jexlScriptMatcher.group(1), defaultManifestPath);
            String detail = jexlScriptMatcher.group(3).trim();
            int[] pos = extractJexlPosition(errorMessage);
            diagnostics.add(new ValidationDiagnostic(
                    ValidationDiagnostic.Severity.ERROR, scriptPath, pos[0], pos[1], detail));
            return diagnostics;
        }

        // 3. Check for JEXL expression error (lives in bundle.toml)
        Matcher jexlExprMatcher = JEXL_EXPR_PATTERN.matcher(errorMessage);
        if (jexlExprMatcher.find()) {
            String qualifiedRuleId = jexlExprMatcher.group(1);
            String detail = jexlExprMatcher.group(2).trim();
            int[] pos = extractJexlPosition(errorMessage);
            int manifestLine = findRuleLineInManifest(defaultManifestPath, qualifiedRuleId);
            if (manifestLine < 1) {
                manifestLine = pos[0];
            }
            diagnostics.add(new ValidationDiagnostic(
                    ValidationDiagnostic.Severity.ERROR,
                    defaultManifestPath,
                    manifestLine,
                    pos[1],
                    "Rule '" + qualifiedRuleId + "' JEXL expression error: " + detail));
            return diagnostics;
        }

        // 4. Check for multi-line Tuweni TOML syntax errors (line X, col Y)
        for (String line : lines) {
            Matcher tuweniMatcher = TUWENI_TOML_POS_PATTERN.matcher(line);
            if (tuweniMatcher.find()) {
                int lineNum = parsePositiveInt(tuweniMatcher.group(1), 1);
                int colNum = parsePositiveInt(tuweniMatcher.group(2), 1);
                diagnostics.add(new ValidationDiagnostic(
                        ValidationDiagnostic.Severity.ERROR, defaultManifestPath, lineNum, colNum, line.trim()));
            }
        }
        if (!diagnostics.isEmpty()) {
            return diagnostics;
        }

        // 5. Check for BundleLoader semantic position: "at line X, column Y"
        Matcher loaderMatcher = LOADER_TOML_POS_PATTERN.matcher(errorMessage);
        if (loaderMatcher.find()) {
            int lineNum = parsePositiveInt(loaderMatcher.group(1), 1);
            int colNum = parsePositiveInt(loaderMatcher.group(2), 1);
            diagnostics.add(new ValidationDiagnostic(
                    ValidationDiagnostic.Severity.ERROR, defaultManifestPath, lineNum, colNum, errorMessage.trim()));
            return diagnostics;
        }

        // 6. Fallback: always emit at least one diagnostic for non-blank errors
        diagnostics.add(new ValidationDiagnostic(
                ValidationDiagnostic.Severity.ERROR, defaultManifestPath, 1, 1, errorMessage.trim()));
        return diagnostics;
    }

    private static int[] extractJexlPosition(String text) {
        Matcher m = JEXL_AT_POS_PATTERN.matcher(text);
        if (m.find()) {
            return new int[] { parsePositiveInt(m.group(1), 1), parsePositiveInt(m.group(2), 1) };
        }
        return new int[] { 1, 1 };
    }

    private static int findRuleLineInManifest(Path manifestPath, String qualifiedRuleId) {
        if (manifestPath == null || !Files.isRegularFile(manifestPath) || qualifiedRuleId == null) {
            return 1;
        }
        String ruleId = qualifiedRuleId;
        int colonIdx = qualifiedRuleId.indexOf(':');
        if (colonIdx >= 0 && colonIdx + 1 < qualifiedRuleId.length()) {
            ruleId = qualifiedRuleId.substring(colonIdx + 1);
        }
        try {
            List<String> lines = Files.readAllLines(manifestPath, StandardCharsets.UTF_8);
            Pattern idPattern = Pattern.compile("^\\s*id\\s*=\\s*[\"']" + Pattern.quote(ruleId) + "[\"']");
            for (int i = 0; i < lines.size(); i++) {
                if (idPattern.matcher(lines.get(i)).find()) {
                    return i + 1;
                }
            }
        } catch (IOException ignored) {
            return 1;
        }
        return 1;
    }

    private static Path resolvePath(String rawPath, Path defaultManifestPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            return defaultManifestPath;
        }
        Path parsed = Paths.get(rawPath.trim());
        if (!parsed.isAbsolute() && defaultManifestPath != null && defaultManifestPath.getParent() != null) {
            return defaultManifestPath.getParent().resolve(parsed).normalize();
        }
        return parsed.normalize();
    }

    private static int parsePositiveInt(String raw, int fallback) {
        try {
            int parsed = Integer.parseInt(raw);
            if (parsed < 1) {
                return fallback;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
