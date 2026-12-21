package io.byterules.studio.authoring;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesTomlJaninoAndJexlDiagnostics() throws Exception {
        Path manifest = tempDir.resolve("bundle.toml");
        Files.write(manifest, ("[bundle]\nid = 'test'\n\n[[rules]]\nid = 'expr-rule'\nexpr = '1 + '\n")
                .getBytes(StandardCharsets.UTF_8));

        List<ValidationDiagnostic> tomlSyntax = DiagnosticParser.parse(
                "Invalid TOML in bundle.toml: Unexpected end of line (line 7, col 14)", manifest);
        assertEquals(1, tomlSyntax.size());
        assertEquals(manifest, tomlSyntax.get(0).getFilePath());
        assertEquals(7, tomlSyntax.get(0).getLine());
        assertEquals(14, tomlSyntax.get(0).getColumn());

        List<ValidationDiagnostic> tomlSemantic = DiagnosticParser.parse(
                "Rule 'r1' missing method at line 12, column 3", manifest);
        assertEquals(1, tomlSemantic.size());
        assertEquals(12, tomlSemantic.get(0).getLine());
        assertEquals(3, tomlSemantic.get(0).getColumn());

        Path handlerPath = tempDir.resolve("handlers/BadHandler.java");
        List<ValidationDiagnostic> janino = DiagnosticParser.parse(
                "Janino compilation failed for '" + handlerPath + "': File '" + handlerPath
                        + "', Line 18, Column 9: ';' expected",
                manifest);
        assertEquals(1, janino.size());
        assertEquals(handlerPath.normalize(), janino.get(0).getFilePath());
        assertEquals(18, janino.get(0).getLine());
        assertEquals(9, janino.get(0).getColumn());
        assertTrue(janino.get(0).getMessage().contains("';' expected"));

        Path scriptPath = tempDir.resolve("scripts/bad.jexl");
        List<ValidationDiagnostic> jexlScript = DiagnosticParser.parse(
                "Failed to compile JEXL script '" + scriptPath + "' for rule 'test:r2': @4:7 parsing error",
                manifest);
        assertEquals(1, jexlScript.size());
        assertEquals(scriptPath.normalize(), jexlScript.get(0).getFilePath());
        assertEquals(4, jexlScript.get(0).getLine());
        assertEquals(7, jexlScript.get(0).getColumn());

        List<ValidationDiagnostic> jexlExpr = DiagnosticParser.parse(
                "Failed to compile JEXL expression for rule 'test:expr-rule': @1:5 parsing error",
                manifest);
        assertEquals(1, jexlExpr.size());
        assertEquals(manifest, jexlExpr.get(0).getFilePath());
        assertEquals(5, jexlExpr.get(0).getLine());
        assertEquals(5, jexlExpr.get(0).getColumn());
    }
}
