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
 * Stateless Gson-backed parser and formatter for Phase 1 UDP audit JSON v1 envelopes.
 */
public final class AuditEventJsonParser {

    public static final int SUPPORTED_SCHEMA_VERSION = AuditEventJsonSerializer.SCHEMA_VERSION;

    private static final Gson COMPACT_GSON = new GsonBuilder()
            .serializeNulls()
            .disableHtmlEscaping()
            .create();

    private static final Gson PRETTY_GSON = new GsonBuilder()
            .serializeNulls()
            .disableHtmlEscaping()
            .setPrettyPrinting()
            .create();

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
                truncated,
                json);
    }

    public static String toPrettyJson(ReceivedAuditEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        return PRETTY_GSON.toJson(toEnvelopeObject(event));
    }

    public static String toCompactJsonLine(ReceivedAuditEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        return COMPACT_GSON.toJson(toEnvelopeObject(event));
    }

    private static JsonObject toEnvelopeObject(ReceivedAuditEvent event) {
        JsonObject obj = new JsonObject();
        obj.addProperty("schemaVersion", event.getSchemaVersion());
        if (event.getPid() == null) {
            obj.add("pid", com.google.gson.JsonNull.INSTANCE);
        } else {
            obj.addProperty("pid", event.getPid());
        }
        addNullableString(obj, "appName", event.getAppName());
        addNullableString(obj, "timestamp", event.getTimestamp());
        addNullableString(obj, "bundleId", event.getBundleId());
        addNullableString(obj, "ruleId", event.getRuleId());
        addNullableString(obj, "qualifiedRuleId", event.getQualifiedRuleId());
        addNullableString(obj, "action", event.getAction());
        addNullableString(obj, "user", event.getUser());
        addNullableString(obj, "signature", event.getSignature());
        addNullableString(obj, "message", event.getMessage());
        obj.addProperty("truncated", event.isTruncated());
        return obj;
    }

    private static void addNullableString(JsonObject obj, String key, String value) {
        if (value == null) {
            obj.add(key, com.google.gson.JsonNull.INSTANCE);
        } else {
            obj.addProperty(key, value);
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
