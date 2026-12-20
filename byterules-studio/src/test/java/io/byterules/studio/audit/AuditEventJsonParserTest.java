package io.byterules.studio.audit;

import io.byterules.agent.audit.AuditEventJsonSerializer;
import io.byterules.bootstrap.AuditEvent;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditEventJsonParserTest {

    private final AuditEventJsonParser parser = new AuditEventJsonParser();

    @Test
    void roundTripsPopulatedAndUnicodeFieldsFromAgentSerializer() {
        Instant ts = Instant.parse("2026-12-19T20:15:30.123Z");
        AuditEvent event = new AuditEvent(
                ts,
                "security-core",
                "block-shell",
                "BLOCK",
                "java.lang.Runtime.exec(String)",
                "alice@example.com",
                "Blocked shell command \"rm -rf\" \n line2 🚀");

        byte[] serialized = AuditEventJsonSerializer.serialize(event, Long.valueOf(4242L), "orders-api");
        ReceivedAuditEvent parsed = parser.parse(serialized, 0, serialized.length, 7L);

        assertEquals(7L, parsed.getSequence());
        assertEquals(1, parsed.getSchemaVersion());
        assertEquals(Long.valueOf(4242L), parsed.getPid());
        assertEquals("orders-api", parsed.getAppName());
        assertEquals("2026-12-19T20:15:30.123Z", parsed.getTimestamp());
        assertEquals("security-core", parsed.getBundleId());
        assertEquals("block-shell", parsed.getRuleId());
        assertEquals("security-core:block-shell", parsed.getQualifiedRuleId());
        assertEquals("BLOCK", parsed.getAction());
        assertEquals("alice@example.com", parsed.getUser());
        assertEquals("java.lang.Runtime.exec(String)", parsed.getSignature());
        assertEquals("Blocked shell command \"rm -rf\" \n line2 🚀", parsed.getMessage());
        assertFalse(parsed.isTruncated());

        String pretty = AuditEventJsonParser.toPrettyJson(parsed);
        ReceivedAuditEvent prettyRoundTrip = parser.parse(pretty, 7L);
        assertEquals(parsed.getAction(), prettyRoundTrip.getAction());
        assertEquals(parsed.getMessage(), prettyRoundTrip.getMessage());

        String compactLine = AuditEventJsonParser.toCompactJsonLine(parsed);
        assertFalse(compactLine.contains("\n"));
        ReceivedAuditEvent compactRoundTrip = parser.parse(compactLine, 7L);
        assertEquals(parsed.getQualifiedRuleId(), compactRoundTrip.getQualifiedRuleId());
    }

    @Test
    void roundTripsNullOptionalFieldsAndTruncatedFlag() {
        Instant ts = Instant.parse("2026-12-19T20:16:00Z");
        AuditEvent nullFieldsEvent = new AuditEvent(
                ts, null, null, "AUDIT", "com.acme.Service.call()", "bob", "ok");
        byte[] nullSerialized = AuditEventJsonSerializer.serialize(nullFieldsEvent, null, null);
        ReceivedAuditEvent parsedNulls = parser.parse(nullSerialized, 0, nullSerialized.length, 1L);

        assertNull(parsedNulls.getPid());
        assertNull(parsedNulls.getAppName());
        assertNull(parsedNulls.getBundleId());
        assertNull(parsedNulls.getRuleId());
        assertNull(parsedNulls.getQualifiedRuleId());
        assertEquals("unknown", parsedNulls.getAppDisplayLabel());
        assertEquals("-", parsedNulls.getDisplayRuleId());
        assertFalse(parsedNulls.isTruncated());

        StringBuilder longMsg = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            longMsg.append("0123456789");
        }
        AuditEvent largeEvent = new AuditEvent(
                ts,
                "bundle-a",
                "rule-b",
                "BLOCK",
                "com.acme.VeryLongClassName.veryLongMethodName(String,String,String)",
                "user",
                longMsg.toString());
        byte[] truncatedBytes = AuditEventJsonSerializer.serialize(largeEvent, Long.valueOf(99L), "app", 512);
        assertTrue(truncatedBytes.length <= 512);

        ReceivedAuditEvent parsedTruncated = parser.parse(truncatedBytes, 0, truncatedBytes.length, 2L);
        assertTrue(parsedTruncated.isTruncated());
    }

    @Test
    void rejectsMalformedNonObjectAndUnsupportedSchemaVersion() {
        assertThrows(AuditParseException.class, () -> parser.parse("{broken", 1L));
        assertThrows(AuditParseException.class, () -> parser.parse("[1,2,3]", 1L));
        assertThrows(AuditParseException.class, () -> parser.parse(
                "{\"schemaVersion\":2,\"timestamp\":\"2026-12-19T20:00:00Z\",\"action\":\"AUDIT\"}",
                1L));
        assertThrows(AuditParseException.class, () -> parser.parse(
                "{\"timestamp\":\"2026-12-19T20:00:00Z\",\"action\":\"AUDIT\"}",
                1L));
        assertThrows(AuditParseException.class, () -> parser.parse(
                "{\"schemaVersion\":1,\"timestamp\":\"2026-12-19T20:00:00Z\"}",
                1L));
        byte[] utf8 = "{}".getBytes(StandardCharsets.UTF_8);
        assertThrows(AuditParseException.class, () -> parser.parse(utf8, 0, utf8.length, 1L));
    }
}
