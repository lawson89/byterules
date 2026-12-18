package io.byterules.agent;

import io.byterules.testtargets.TestTargets;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ByteRulesAgentTest {

    @AfterEach
    void cleanup() {
        ByteRulesAgent.shutdown();
        System.clearProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY);
    }

    @Test
    void parsesAgentArgsBarePathsKeyValueAndSystemProperty(@TempDir Path tempDir) {
        Path bundleA = tempDir.resolve("bundle-a").toAbsolutePath().normalize();
        Path bundleB = tempDir.resolve("bundle-b").toAbsolutePath().normalize();

        AgentConfig bare = AgentConfig.parse(bundleA.toString());
        assertEquals(Collections.singletonList(bundleA), bare.getBundlePaths());
        assertTrue(bare.isWatchEnabled());
        assertEquals(150L, bare.getDebounceMillis());

        String multiPath = bundleA + File.pathSeparator + bundleB;
        AgentConfig kv = AgentConfig.parse("bundles=" + multiPath + ",watch=false,debounceMs=250");
        assertEquals(Arrays.asList(bundleA, bundleB), kv.getBundlePaths());
        assertFalse(kv.isWatchEnabled());
        assertEquals(250L, kv.getDebounceMillis());

        System.setProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY, multiPath);
        AgentConfig fromProp = AgentConfig.parse(null);
        assertEquals(Arrays.asList(bundleA, bundleB), fromProp.getBundlePaths());

        System.clearProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY);
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse(""));
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse("unknown=1"));
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse("rules=" + bundleA));
    }

    @Test
    void agentmainInitializesGuardsDuplicatesAndShutsDown(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("attach-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        String tomlV1 = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.attach'",
                "name = 'Attach Test'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'attach-v1'",
                "classes = ['" + TestTargets.AgentAttachTarget.class.getName() + "']",
                "method = 'value'",
                "when = 'EXIT'",
                "expr = 'ctx.setReturnValue(\"attached-v1\")'"
        );
        Files.write(manifest, tomlV1.getBytes(StandardCharsets.UTF_8));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        assertEquals("original", target.value());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",watch=false", inst);
        assertTrue(ByteRulesAgent.isInitialized());
        assertEquals("attached-v1", target.value());

        // Duplicate agentmain call reloads updated rules without re-initializing
        String tomlV2 = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.attach'",
                "name = 'Attach Test'",
                "version = '1.0.1'",
                "",
                "[[rules]]",
                "id = 'attach-v2'",
                "classes = ['" + TestTargets.AgentAttachTarget.class.getName() + "']",
                "method = 'value'",
                "when = 'EXIT'",
                "expr = 'ctx.setReturnValue(\"attached-v2\")'"
        );
        Files.write(manifest, tomlV2.getBytes(StandardCharsets.UTF_8));
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",watch=false", inst);
        assertEquals("attached-v2", target.value());

        ByteRulesAgent.shutdown();
        assertFalse(ByteRulesAgent.isInitialized());
        assertEquals("original", target.value());
    }
}