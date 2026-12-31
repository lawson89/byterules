package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ByteRulesStatusTest {

    @AfterEach
    void cleanup() {
        ByteRulesStatus.reset();
    }

    @Test
    void bundleStatusIsImmutableAndValidatesInputs() {
        List<String> mutableTags = new ArrayList<>(Arrays.asList("security", " ", null, "runtime"));
        BundleStatus status = new BundleStatus(
                "sec-core",
                "Security Core",
                "1.0.0",
                "  Core security rules  ",
                "security",
                mutableTags,
                true,
                3);

        mutableTags.add("mutated");
        assertEquals(Arrays.asList("security", "runtime"), status.getTags());
        assertThrows(UnsupportedOperationException.class, () -> status.getTags().add("extra"));
        assertEquals("Core security rules", status.getDescription());
        assertEquals("sec-core", status.getId());
        assertEquals("Security Core", status.getName());
        assertEquals("1.0.0", status.getVersion());
        assertEquals("security", status.getCategory());
        assertTrue(status.isEnabled());
        assertEquals(3, status.getRuleCount());

        BundleStatus same = new BundleStatus(
                "sec-core",
                "Security Core",
                "1.0.0",
                "Core security rules",
                "security",
                Arrays.asList("security", "runtime"),
                true,
                3);
        assertEquals(status, same);
        assertEquals(status.hashCode(), same.hashCode());

        assertThrows(IllegalArgumentException.class, () ->
                new BundleStatus(" ", "Name", "1.0.0", null, null, null, true, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new BundleStatus("id", null, "1.0.0", null, null, null, true, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new BundleStatus("id", "Name", "", null, null, null, true, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new BundleStatus("id", "Name", "1.0.0", null, null, null, true, -1));
    }

    @Test
    void agentStatusInactiveDefaultsAndImmutability() {
        AgentStatus inactive = AgentStatus.inactive();
        assertSame(AgentStatus.INACTIVE, inactive);
        assertFalse(inactive.isActive());
        assertTrue(inactive.getBundles().isEmpty());
        assertEquals(0, inactive.getActiveBundleCount());
        assertEquals(0, inactive.getActiveRuleCount());
        assertEquals(0L, inactive.getRetransformationCount());
        assertEquals(0L, inactive.getLastReloadEpochMillis());
        assertFalse(inactive.isLastReloadSuccess());
        assertNull(inactive.getLastReloadError());

        BundleStatus b1 = new BundleStatus("b1", "Bundle One", "1.0.0", null, null, null, true, 2);
        List<BundleStatus> mutableBundles = new ArrayList<>();
        mutableBundles.add(b1);

        AgentStatus active = new AgentStatus(true, mutableBundles, 1, 2, 4L, 123456L, true, null);
        mutableBundles.clear();
        assertEquals(1, active.getBundles().size());
        assertThrows(UnsupportedOperationException.class, () -> active.getBundles().add(b1));

        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.singletonList((BundleStatus) null), 1, 0, 0L, 0L, true, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), -1, 0, 0L, 0L, true, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, -1, 0L, 0L, true, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, 0, -1L, 0L, true, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, 0, 0L, -1L, true, null));
    }

    @Test
    void byteRulesStatusLifecycleUpdateAndReset() {
        assertFalse(ByteRulesStatus.isActive());
        assertEquals(AgentStatus.inactive(), ByteRulesStatus.current());

        BundleStatus b1 = new BundleStatus("b1", "Bundle One", "1.2.3", null, "audit", null, true, 5);
        AgentStatus updated = new AgentStatus(
                true,
                Collections.singletonList(b1),
                1,
                5,
                2L,
                99999L,
                true,
                null);

        ByteRulesStatus.update(updated);
        assertTrue(ByteRulesStatus.isActive());
        assertEquals(updated, ByteRulesStatus.current());

        ByteRulesStatus.update(null);
        assertFalse(ByteRulesStatus.isActive());
        assertEquals(AgentStatus.inactive(), ByteRulesStatus.current());

        ByteRulesStatus.update(updated);
        assertTrue(ByteRulesStatus.isActive());
        ByteRulesStatus.reset();
        assertFalse(ByteRulesStatus.isActive());
        assertEquals(AgentStatus.inactive(), ByteRulesStatus.current());
    }

    @Test
    void agentStatusRuntimeCountersValidationIdentityAndReloadSurvival() {
        AgentStatus inactive = AgentStatus.inactive();
        assertSame(inactive, inactive.withRuntimeCounts(0L, 0L, 0L, 0L, 0L));
        assertSame(inactive, ByteRulesStatus.current());

        AgentStatus withCounts = new AgentStatus(
                true,
                Collections.<BundleStatus>emptyList(),
                1,
                2,
                3L,
                4000L,
                true,
                null,
                10L,
                4L,
                2L,
                1L,
                3L);
        assertEquals(10L, withCounts.getEvaluatedCount());
        assertEquals(4L, withCounts.getAuditCount());
        assertEquals(2L, withCounts.getBlockedCount());
        assertEquals(1L, withCounts.getInjectedCount());
        assertEquals(3L, withCounts.getRuleErrorCount());
        assertSame(withCounts, withCounts.withRuntimeCounts(10L, 4L, 2L, 1L, 3L));

        AgentStatus sameCounts = withCounts.withRuntimeCounts(10L, 4L, 2L, 1L, 3L);
        assertEquals(withCounts, sameCounts);
        assertEquals(withCounts.hashCode(), sameCounts.hashCode());

        AgentStatus differentCounts = withCounts.withRuntimeCounts(11L, 4L, 2L, 1L, 3L);
        assertFalse(withCounts.equals(differentCounts));
        assertTrue(differentCounts.toString().contains("evaluatedCount=11"));
        assertTrue(differentCounts.toString().contains("ruleErrorCount=3"));

        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, 0, 0L, 0L, true, null, -1L, 0L, 0L, 0L, 0L));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, 0, 0L, 0L, true, null, 0L, -1L, 0L, 0L, 0L));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, 0, 0L, 0L, true, null, 0L, 0L, -1L, 0L, 0L));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, 0, 0L, 0L, true, null, 0L, 0L, 0L, -1L, 0L));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentStatus(true, Collections.<BundleStatus>emptyList(), 0, 0, 0L, 0L, true, null, 0L, 0L, 0L, 0L, -1L));

        RuntimeMetrics.recordEvaluated();
        RuntimeMetrics.recordAudited();
        RuntimeMetrics.recordBlocked();
        RuntimeMetrics.recordInjected();
        RuntimeMetrics.recordRuleError();

        AgentStatus activeV1 = new AgentStatus(true, Collections.<BundleStatus>emptyList(), 1, 1, 0L, 1L, true, null);
        ByteRulesStatus.update(activeV1);
        assertEquals(1L, ByteRulesStatus.current().getEvaluatedCount());
        assertEquals(1L, ByteRulesStatus.current().getAuditCount());
        assertEquals(1L, ByteRulesStatus.current().getBlockedCount());
        assertEquals(1L, ByteRulesStatus.current().getInjectedCount());
        assertEquals(1L, ByteRulesStatus.current().getRuleErrorCount());

        // Non-null update preserves cumulative counters across hot-reload
        AgentStatus activeV2 = new AgentStatus(true, Collections.<BundleStatus>emptyList(), 2, 4, 1L, 2L, true, null);
        ByteRulesStatus.update(activeV2);
        assertEquals(2, ByteRulesStatus.current().getActiveBundleCount());
        assertEquals(1L, ByteRulesStatus.current().getEvaluatedCount());
        assertEquals(1L, ByteRulesStatus.current().getBlockedCount());

        // resetCounters zeroes counters while keeping active status intact
        ByteRulesStatus.resetCounters();
        assertTrue(ByteRulesStatus.isActive());
        assertEquals(2, ByteRulesStatus.current().getActiveBundleCount());
        assertEquals(0L, ByteRulesStatus.current().getEvaluatedCount());
        assertEquals(0L, ByteRulesStatus.current().getAuditCount());
        assertEquals(0L, ByteRulesStatus.current().getBlockedCount());
        assertEquals(0L, ByteRulesStatus.current().getInjectedCount());
        assertEquals(0L, ByteRulesStatus.current().getRuleErrorCount());

        // update(null) resets both status and counters
        RuntimeMetrics.recordEvaluated();
        ByteRulesStatus.update(null);
        assertSame(AgentStatus.INACTIVE, ByteRulesStatus.current());
        assertEquals(0L, ByteRulesStatus.current().getEvaluatedCount());
    }
}
