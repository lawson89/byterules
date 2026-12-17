package io.byterules.agent;

import io.byterules.testtargets.TestTargets;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ByteRulesAgentTest {

    @AfterEach
    void cleanup() {
        ByteRulesAgent.shutdown();
        System.clearProperty(AgentConfig.RULES_SYSTEM_PROPERTY);
    }

    @Test
    void parsesAgentArgsBarePathKeyValueAndSystemProperty(@TempDir Path tempDir) {
        Path rulesPath = tempDir.resolve("rules.toml").toAbsolutePath().normalize();

        AgentConfig bare = AgentConfig.parse(rulesPath.toString());
        assertEquals(rulesPath, bare.getRulesFile());
        assertTrue(bare.isWatchEnabled());
        assertEquals(150L, bare.getDebounceMillis());

        AgentConfig kv = AgentConfig.parse("rules=" + rulesPath + ",watch=false,debounceMs=250");
        assertEquals(rulesPath, kv.getRulesFile());
        assertFalse(kv.isWatchEnabled());
        assertEquals(250L, kv.getDebounceMillis());

        System.setProperty(AgentConfig.RULES_SYSTEM_PROPERTY, rulesPath.toString());
        AgentConfig fromProp = AgentConfig.parse(null);
        assertEquals(rulesPath, fromProp.getRulesFile());

        System.clearProperty(AgentConfig.RULES_SYSTEM_PROPERTY);
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse(""));
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse("unknown=1"));
    }

    @Test
    void agentmainInitializesGuardsDuplicatesAndShutsDown(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path rulesFile = tempDir.resolve("rules.toml");
        String tomlV1 = String.join("\n",
                "[[rules]]",
                "id = 'attach-v1'",
                "classes = ['" + TestTargets.AgentAttachTarget.class.getName() + "']",
                "method = 'value'",
                "when = 'EXIT'",
                "expr = 'ctx.setReturnValue(\"attached-v1\")'"
        );
        Files.write(rulesFile, tomlV1.getBytes(StandardCharsets.UTF_8));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        assertEquals("original", target.value());

        ByteRulesAgent.agentmain("rules=" + rulesFile + ",watch=false", inst);
        assertTrue(ByteRulesAgent.isInitialized());
        assertEquals("attached-v1", target.value());

        // Duplicate agentmain call reloads updated rules without re-initializing
        String tomlV2 = String.join("\n",
                "[[rules]]",
                "id = 'attach-v2'",
                "classes = ['" + TestTargets.AgentAttachTarget.class.getName() + "']",
                "method = 'value'",
                "when = 'EXIT'",
                "expr = 'ctx.setReturnValue(\"attached-v2\")'"
        );
        Files.write(rulesFile, tomlV2.getBytes(StandardCharsets.UTF_8));
        ByteRulesAgent.agentmain("rules=" + rulesFile + ",watch=false", inst);
        assertEquals("attached-v2", target.value());

        ByteRulesAgent.shutdown();
        assertFalse(ByteRulesAgent.isInitialized());
        assertEquals("original", target.value());
    }
}
