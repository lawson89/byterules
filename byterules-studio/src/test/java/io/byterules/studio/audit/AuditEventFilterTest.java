package io.byterules.studio.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditEventFilterTest {

    @Test
    void filtersByActionAppAndCaseInsensitiveSearchText() {
        ReceivedAuditEvent blockEvent = new ReceivedAuditEvent(
                1L, 1, Long.valueOf(42L), "payments", "2026-12-19T20:00:00Z",
                "sec", "sql-guard", "sec:sql-guard", "BLOCK",
                "Alice", "SqlService.query(String)", "Suspicious UNION SELECT", false, "{}");

        ReceivedAuditEvent auditEvent = new ReceivedAuditEvent(
                2L, 1, Long.valueOf(99L), "orders", "2026-12-19T20:00:01Z",
                "obs", "trace", "obs:trace", "AUDIT",
                "Bob", "OrderService.create()", "Created order", false, "{}");

        assertTrue(AuditEventFilter.empty().matches(blockEvent));
        assertTrue(AuditEventFilter.empty().matches(auditEvent));

        AuditEventFilter blockOnly = new AuditEventFilter("BLOCK", AuditEventFilter.APP_ALL, "");
        assertTrue(blockOnly.matches(blockEvent));
        assertFalse(blockOnly.matches(auditEvent));

        AuditEventFilter appFilter = new AuditEventFilter("ALL", "orders (99)", "");
        assertFalse(appFilter.matches(blockEvent));
        assertTrue(appFilter.matches(auditEvent));

        AuditEventFilter searchByMsg = new AuditEventFilter("ALL", "ALL", "union select");
        assertTrue(searchByMsg.matches(blockEvent));
        assertFalse(searchByMsg.matches(auditEvent));

        AuditEventFilter searchByPid = new AuditEventFilter("ALL", "ALL", "42");
        assertTrue(searchByPid.matches(blockEvent));
        assertFalse(searchByPid.matches(auditEvent));

        AuditEventFilter combined = new AuditEventFilter("BLOCK", "payments (42)", "sql-guard");
        assertTrue(combined.matches(blockEvent));
        assertFalse(combined.matches(auditEvent));
    }
}
