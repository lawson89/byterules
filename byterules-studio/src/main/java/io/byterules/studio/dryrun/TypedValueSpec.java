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

    public enum ValueType {
        STRING,
        INT,
        LONG,
        DOUBLE,
        BOOLEAN,
        NULL,
        JSON
    }

    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private final ValueType type;
    private final String rawValue;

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

    public static TypedValueSpec of(ValueType type, String rawValue) {
        return new TypedValueSpec(type, rawValue);
    }

    public static TypedValueSpec string(String value) {
        if (value == null) {
            return new TypedValueSpec(ValueType.NULL, "");
        }
        return new TypedValueSpec(ValueType.STRING, value);
    }

    public ValueType getType() {
        return type;
    }

    public String getRawValue() {
        return rawValue;
    }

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
