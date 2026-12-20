package io.byterules.agent.audit;

import io.byterules.bootstrap.AuditEvent;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditEventJsonSerializerTest {

    private static String q(String singleQuoted) {
        return singleQuoted.replace((char) 39, '"');
    }

    @Test
    void serializesSchemaVersion1WithEscapingAndNullableFields() {
        char bs = 92;
        String specialMsg = "quote:" + '"' + " bs:" + bs + " nl:" + (char) 10
                + " cr:" + (char) 13 + " tab:" + (char) 9 + " ctrl:" + (char) 1;
        Instant ts = Instant.parse("2026-12-19T08:00:00Z");
        AuditEvent event = new AuditEvent(
                ts,
                "jvm-security",
                "block-shell",
                "BLOCK",
                "ProcessBuilder.start()",
                "alice",
                specialMsg);

        byte[] bytes = AuditEventJsonSerializer.serialize(event, Long.valueOf(4242L), "demo-app");
        String json = new String(bytes, StandardCharsets.UTF_8);

        assertFalse(json.contains(String.valueOf((char) 10)));
        assertTrue(json.contains(q("'schemaVersion':1")));
        assertTrue(json.contains(q("'pid':4242")));
        assertTrue(json.contains(q("'appName':'demo-app'")));
        assertTrue(json.contains(q("'timestamp':'2026-12-19T08:00:00Z'")));
        assertTrue(json.contains(q("'bundleId':'jvm-security'")));
        assertTrue(json.contains(q("'ruleId':'block-shell'")));
        assertTrue(json.contains(q("'qualifiedRuleId':'jvm-security:block-shell'")));
        assertTrue(json.contains(q("'action':'BLOCK'")));
        assertTrue(json.contains(q("'user':'alice'")));
        assertTrue(json.contains(q("'signature':'ProcessBuilder.start()'")));
        assertTrue(json.contains(q("'truncated':false")));
        assertTrue(json.contains(bs + "u0001"));

        AuditEvent nullableEvent = new AuditEvent(ts, null, null, null, null, null, "ok");
        String nullableJson = new String(
                AuditEventJsonSerializer.serialize(nullableEvent, null, null),
                StandardCharsets.UTF_8);
        assertTrue(nullableJson.contains(q("'pid':null")));
        assertTrue(nullableJson.contains(q("'appName':null")));
        assertTrue(nullableJson.contains(q("'bundleId':null")));
        assertTrue(nullableJson.contains(q("'ruleId':null")));
        assertTrue(nullableJson.contains(q("'qualifiedRuleId':null")));
    }

    @Test
    void enforcesByteBudgetAndPreservesSurrogatePairsOnTruncation() {
        StringBuilder sb = new StringBuilder();
        String rocket = new String(Character.toChars(0x1F680));
        for (int i = 0; i < 400; i++) {
            sb.append("A").append(rocket);
        }
        AuditEvent event = new AuditEvent(
                Instant.parse("2026-12-19T08:00:00Z"),
                "bundle",
                "rule",
                "AUDIT",
                "com.example.Service.longMethodName(java.lang.String)",
                "user@example.com",
                sb.toString());

        int maxBytes = 512;
        byte[] bytes = AuditEventJsonSerializer.serialize(event, Long.valueOf(99L), "my-service", maxBytes);
        assertTrue(bytes.length <= maxBytes, "Expected <= " + maxBytes + " bytes, got " + bytes.length);

        String json = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(json.contains(q("'truncated':true")));
        assertFalse(json.contains(String.valueOf((char) 0xFFFD)),
                "Truncated UTF-8 must not contain replacement character");
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (Character.isHighSurrogate(c)) {
                assertTrue(i + 1 < json.length() && Character.isLowSurrogate(json.charAt(i + 1)),
                        "Unpaired high surrogate at index " + i);
            } else if (Character.isLowSurrogate(c)) {
                assertTrue(i > 0 && Character.isHighSurrogate(json.charAt(i - 1)),
                        "Unpaired low surrogate at index " + i);
            }
        }
    }

    @Test
    void rejectsInvalidArguments() {
        AuditEvent event = new AuditEvent(Instant.now(), "b", "r", "AUDIT", "s", "u", "m");
        assertThrows(IllegalArgumentException.class,
                () -> AuditEventJsonSerializer.serialize(null, Long.valueOf(1L), "app"));
        assertThrows(IllegalArgumentException.class,
                () -> AuditEventJsonSerializer.serialize(event, Long.valueOf(1L), "app", 100));
        assertEquals(1, AuditEventJsonSerializer.SCHEMA_VERSION);
    }
}
