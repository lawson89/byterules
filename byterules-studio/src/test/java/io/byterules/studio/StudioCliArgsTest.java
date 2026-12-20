package io.byterules.studio;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioCliArgsTest {

    @Test
    void parsesBundlesPortAndHelpCleanly() {
        StudioCliArgs parsed = StudioCliArgs.parse(new String[]{
                "--bundles", "bundles-a,bundles-b",
                "--bundles=bundles-c",
                "--port", "45000"
        });
        assertNull(parsed.getErrorMessage());
        assertFalse(parsed.isHelpRequested());
        assertTrue(parsed.isPortExplicit());
        assertEquals(45000, parsed.getUdpPort());
        assertEquals(
                Arrays.asList(Paths.get("bundles-a"), Paths.get("bundles-b"), Paths.get("bundles-c")),
                parsed.getBundlePaths());

        StudioCliArgs help = StudioCliArgs.parse(new String[]{"--help"});
        assertTrue(help.isHelpRequested());
        assertNull(help.getErrorMessage());

        StudioCliArgs badPort = StudioCliArgs.parse(new String[]{"--port=70000"});
        assertNotNull(badPort.getErrorMessage());

        StudioCliArgs missingBundles = StudioCliArgs.parse(new String[]{"--bundles"});
        assertNotNull(missingBundles.getErrorMessage());

        StudioCliArgs unknown = StudioCliArgs.parse(new String[]{"--bogus"});
        assertNotNull(unknown.getErrorMessage());
    }
}
