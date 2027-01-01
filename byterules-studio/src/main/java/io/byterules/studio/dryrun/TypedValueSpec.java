package io.byterules.studio.dryrun;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Typed value specification for synthetic dry-run arguments, return values, and RuleContext attributes.
 */
public final class TypedValueSpec {

    /** Supported synthetic value encodings for dry-run inputs. */
    public enum ValueType {
        /** Raw text string. */
        STRING,
        /** 32-bit signed integer. */
        INT,
        /** 64-bit signed integer. */
        LONG,
        /** Double-precision floating-point number. */
        DOUBLE,
        /** Boolean value ({@code true}/{@code false}). */
        BOOLEAN,
        /** Literal {@code null} reference. */
        NULL,
        /** JSON value parsed into Java maps, lists, strings, numbers, or booleans. */
        JSON
    }

    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private final ValueType type;
    private final String rawValue;

    /**
     * Creates a typed value specification (defaulting {@code type} to {@link ValueType#STRING} and
     * {@code rawValue} to {@code ""} when {@code null}).
     *
     * @param type value type
     * @param rawValue raw textual representation
     */
    public TypedValueSpec(ValueType type, String rawValue) {
        if (type == null) {
            this.type = ValueType.STRING;
        } else {
            this.type = type;
        }
        if (rawValue == null) {
            this.rawValue = "";
        } else {
            this.rawValue = rawValue;
        }
    }

    /** Creates a {@link TypedValueSpec} with the given type and raw string value. */
    public static TypedValueSpec of(ValueType type, String rawValue) {
        return new TypedValueSpec(type, rawValue);
    }

    /** Creates a {@link ValueType#STRING} spec (or {@link ValueType#NULL} when {@code value} is {@code null}). */
    public static TypedValueSpec string(String value) {
        if (value == null) {
            return new TypedValueSpec(ValueType.NULL, "");
        }
        return new TypedValueSpec(ValueType.STRING, value);
    }

    /** Returns the declared value type. */
    public ValueType getType() {
        return type;
    }

    /** Returns the raw textual value. */
    public String getRawValue() {
        return rawValue;
    }

    /**
     * Parses {@link #getRawValue()} according to {@link #getType()}.
     *
     * @return the converted Java value (or {@code null} for {@link ValueType#NULL})
     * @throws IllegalArgumentException if the raw value cannot be parsed as the declared type
     */
    public Object parse() {
        if (type == ValueType.NULL) {
            return null;
        }
        if (type == ValueType.STRING) {
            return rawValue;
        }
        String trimmed = rawValue.trim();
        if (type == ValueType.INT) {
            return Integer.valueOf(Integer.parseInt(trimmed));
        }
        if (type == ValueType.LONG) {
            return Long.valueOf(Long.parseLong(trimmed));
        }
        if (type == ValueType.DOUBLE) {
            return Double.valueOf(Double.parseDouble(trimmed));
        }
        if (type == ValueType.BOOLEAN) {
            if ("true".equalsIgnoreCase(trimmed)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(trimmed)) {
                return Boolean.FALSE;
            }
            throw new IllegalArgumentException("Invalid boolean value: " + rawValue);
        }
        if (type == ValueType.JSON) {
            if (trimmed.isEmpty()) {
                return null;
            }
            JsonElement element = JsonParser.parseString(trimmed);
            return toJavaValue(element);
        }
        return rawValue;
    }

    private static Object toJavaValue(JsonElement element) {
        if (element == null || element instanceof JsonNull) {
            return null;
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            Map<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                map.put(entry.getKey(), toJavaValue(entry.getValue()));
            }
            return map;
        }
        if (element.isJsonArray()) {
            JsonArray arr = element.getAsJsonArray();
            List<Object> list = new ArrayList<>(arr.size());
            for (JsonElement item : arr) {
                list.add(toJavaValue(item));
            }
            return list;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                return Boolean.valueOf(primitive.getAsBoolean());
            }
            if (primitive.isString()) {
                return primitive.getAsString();
            }
            if (primitive.isNumber()) {
                String numStr = primitive.getAsString();
                if (!numStr.contains(".") && !numStr.contains("e") && !numStr.contains("E")) {
                    try {
                        return Long.valueOf(Long.parseLong(numStr));
                    } catch (NumberFormatException ignored) {
                        return new BigDecimal(numStr);
                    }
                }
                return Double.valueOf(primitive.getAsDouble());
            }
        }
        return element.toString();
    }

    /** Formats an arbitrary Java value for display in the dry-run result panel. */
    public static String formatValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Map || value instanceof List) {
            return PRETTY_GSON.toJson(value);
        }
        return String.valueOf(value);
    }
}
