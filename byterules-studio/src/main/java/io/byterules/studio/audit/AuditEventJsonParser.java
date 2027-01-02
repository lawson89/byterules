package io.byterules.studio.audit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.byterules.agent.audit.AuditEventJsonSerializer;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Stateless Gson-backed parser and formatter for ByteRules UDP audit JSON (schema v1) envelopes.
 */
public final class AuditEventJsonParser {

    private static final int SUPPORTED_SCHEMA_VERSION = AuditEventJsonSerializer.SCHEMA_VERSION;

    private static final Gson COMPACT_GSON = new GsonBuilder()
            .serializeNulls()
            .disableHtmlEscaping()
            .create();

    private static final Gson PRETTY_GSON = new GsonBuilder()
            .serializeNulls()
            .disableHtmlEscaping()
            .setPrettyPrinting()
            .create();

    /**
     * Parses a UTF-8 JSON envelope slice into a {@link ReceivedAuditEvent}.
     *
     * @param payload raw datagram byte array
     * @param offset starting offset within {@code payload}
     * @param length byte length of the JSON slice
     * @param sequence monotonically assigned receiver sequence number
     * @return the validated {@link ReceivedAuditEvent}
     * @throws AuditParseException if the slice is invalid or the envelope fails validation
     */
    public ReceivedAuditEvent parse(byte[] payload, int offset, int length, long sequence) {
        if (payload == null) {
            throw new AuditParseException("Audit payload must not be null");
        }
        if (offset < 0 || length < 0 || offset + length > payload.length) {
            throw new AuditParseException(
                    "Invalid payload slice: offset=" + offset + ", length=" + length + ", total=" + payload.length);
        }
        String json = new String(payload, offset, length, StandardCharsets.UTF_8);
        return parse(json, sequence);
    }

    /**
     * Parses a JSON envelope string into a {@link ReceivedAuditEvent}.
     *
     * @param json JSON envelope string
     * @param sequence monotonically assigned receiver sequence number
     * @return the validated {@link ReceivedAuditEvent}
     * @throws AuditParseException if the JSON is malformed or fails schema validation
     */
    public ReceivedAuditEvent parse(String json, long sequence) {
        if (json == null || json.trim().isEmpty()) {
            throw new AuditParseException("Audit JSON payload must not be blank");
        }

        final JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (JsonParseException | IllegalStateException ex) {
            throw new AuditParseException("Malformed audit JSON payload", ex);
        }

        if (root == null || !root.isJsonObject()) {
            throw new AuditParseException("Audit JSON root must be an object");
        }

        JsonObject obj = root.getAsJsonObject();
        int schemaVersion = readRequiredSchemaVersion(obj);
        Long pid = readOptionalLong(obj, "pid");
        String appName = readOptionalString(obj, "appName");
        String timestamp = readRequiredNonBlankString(obj, "timestamp");
        String bundleId = readOptionalString(obj, "bundleId");
        String ruleId = readOptionalString(obj, "ruleId");
        String qualifiedRuleId = readOptionalString(obj, "qualifiedRuleId");
        String action = readRequiredNonBlankString(obj, "action");
        String user = readOptionalString(obj, "user");
        String signature = readOptionalString(obj, "signature");
        String message = readOptionalString(obj, "message");
        boolean truncated = readOptionalBoolean(obj, "truncated", false);

        return new ReceivedAuditEvent(
                sequence,
                schemaVersion,
                pid,
                appName,
                timestamp,
                bundleId,
                ruleId,
                qualifiedRuleId,
                action,
                user,
                signature,
                message,
                truncated);
    }

    /** Formats {@code event} as pretty-printed JSON including {@code null} fields. */
    public static String toPrettyJson(ReceivedAuditEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        return PRETTY_GSON.toJson(new AuditEventEnvelope(event));
    }

    /** Formats {@code event} as a single-line compact JSON object including {@code null} fields. */
    public static String toCompactJsonLine(ReceivedAuditEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        return COMPACT_GSON.toJson(new AuditEventEnvelope(event));
    }

    @SuppressWarnings("unused")
    private static final class AuditEventEnvelope {
        final int schemaVersion;
        final Long pid;
        final String appName;
        final String timestamp;
        final String bundleId;
        final String ruleId;
        final String qualifiedRuleId;
        final String action;
        final String user;
        final String signature;
        final String message;
        final boolean truncated;

        AuditEventEnvelope(ReceivedAuditEvent event) {
            this.schemaVersion = event.getSchemaVersion();
            this.pid = event.getPid();
            this.appName = event.getAppName();
            this.timestamp = event.getTimestamp();
            this.bundleId = event.getBundleId();
            this.ruleId = event.getRuleId();
            this.qualifiedRuleId = event.getQualifiedRuleId();
            this.action = event.getAction();
            this.user = event.getUser();
            this.signature = event.getSignature();
            this.message = event.getMessage();
            this.truncated = event.isTruncated();
        }
    }

    private static int readRequiredSchemaVersion(JsonObject obj) {
        if (!obj.has("schemaVersion") || obj.get("schemaVersion").isJsonNull()) {
            throw new AuditParseException("Missing required field: schemaVersion");
        }
        JsonElement elem = obj.get("schemaVersion");
        if (!elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isNumber()) {
            throw new AuditParseException("Field 'schemaVersion' must be an integer");
        }
        BigDecimal bd;
        try {
            bd = elem.getAsBigDecimal();
            int version = bd.intValueExact();
            if (version != SUPPORTED_SCHEMA_VERSION) {
                throw new AuditParseException("Unsupported schemaVersion: " + version);
            }
            return version;
        } catch (ArithmeticException | NumberFormatException ex) {
            throw new AuditParseException("Field 'schemaVersion' must be an exact integer", ex);
        }
    }

    private static Long readOptionalLong(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        JsonElement elem = obj.get(key);
        if (!elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isNumber()) {
            throw new AuditParseException("Field '" + key + "' must be an integer or null");
        }
        try {
            return Long.valueOf(elem.getAsBigDecimal().longValueExact());
        } catch (ArithmeticException | NumberFormatException ex) {
            throw new AuditParseException("Field '" + key + "' must be an exact integer", ex);
        }
    }

    private static String readOptionalString(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        JsonElement elem = obj.get(key);
        if (!elem.isJsonPrimitive()) {
            throw new AuditParseException("Field '" + key + "' must be a string or null");
        }
        JsonPrimitive prim = elem.getAsJsonPrimitive();
        if (!prim.isString()) {
            throw new AuditParseException("Field '" + key + "' must be a string or null");
        }
        return prim.getAsString();
    }

    private static String readRequiredNonBlankString(JsonObject obj, String key) {
        String value = readOptionalString(obj, key);
        if (value == null || value.trim().isEmpty()) {
            throw new AuditParseException("Missing or blank required field: " + key);
        }
        return value;
    }

    private static boolean readOptionalBoolean(JsonObject obj, String key, boolean defaultValue) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return defaultValue;
        }
        JsonElement elem = obj.get(key);
        if (!elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isBoolean()) {
            throw new AuditParseException("Field '" + key + "' must be a boolean");
        }
        return elem.getAsBoolean();
    }
}
