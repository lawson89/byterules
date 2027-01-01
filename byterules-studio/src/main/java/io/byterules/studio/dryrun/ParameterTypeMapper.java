package io.byterules.studio.dryrun;

import io.byterules.agent.config.TargetMatcherSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps Java parameter type declarations from {@link TargetMatcherSpec#getParams()}
 * into {@link TypedValueSpec} rows suitable for pre-populating the Dry-Run Tester.
 */
public final class ParameterTypeMapper {

    private ParameterTypeMapper() {
    }

    /**
     * Maps a Java parameter type declaration to its closest {@link TypedValueSpec.ValueType}.
     *
     * @param javaType Java type name (e.g. {@code int}, {@code String}, {@code List<String>})
     * @return the mapped value type
     */
    public static TypedValueSpec.ValueType mapJavaType(String javaType) {
        if (javaType == null) {
            return TypedValueSpec.ValueType.STRING;
        }
        String normalized = javaType.trim();
        if (normalized.isEmpty()) {
            return TypedValueSpec.ValueType.STRING;
        }
        if (normalized.endsWith("[]") || normalized.endsWith("...")) {
            return TypedValueSpec.ValueType.JSON;
        }
        int genericIndex = normalized.indexOf('<');
        if (genericIndex >= 0) {
            normalized = normalized.substring(0, genericIndex).trim();
        }
        if ("int".equals(normalized)
                || "java.lang.Integer".equals(normalized)
                || "Integer".equals(normalized)
                || "short".equals(normalized)
                || "java.lang.Short".equals(normalized)
                || "Short".equals(normalized)
                || "byte".equals(normalized)
                || "java.lang.Byte".equals(normalized)
                || "Byte".equals(normalized)) {
            return TypedValueSpec.ValueType.INT;
        }
        if ("long".equals(normalized)
                || "java.lang.Long".equals(normalized)
                || "Long".equals(normalized)) {
            return TypedValueSpec.ValueType.LONG;
        }
        if ("double".equals(normalized)
                || "java.lang.Double".equals(normalized)
                || "Double".equals(normalized)
                || "float".equals(normalized)
                || "java.lang.Float".equals(normalized)
                || "Float".equals(normalized)) {
            return TypedValueSpec.ValueType.DOUBLE;
        }
        if ("boolean".equals(normalized)
                || "java.lang.Boolean".equals(normalized)
                || "Boolean".equals(normalized)) {
            return TypedValueSpec.ValueType.BOOLEAN;
        }
        if ("java.lang.String".equals(normalized)
                || "String".equals(normalized)
                || "java.lang.CharSequence".equals(normalized)
                || "CharSequence".equals(normalized)
                || "char".equals(normalized)
                || "java.lang.Character".equals(normalized)
                || "Character".equals(normalized)) {
            return TypedValueSpec.ValueType.STRING;
        }
        return TypedValueSpec.ValueType.JSON;
    }

    /**
     * Produces a sensible default {@link TypedValueSpec} value for the given Java parameter type.
     *
     * @param javaType Java type name
     * @return a default value specification
     */
    public static TypedValueSpec defaultSpecForJavaType(String javaType) {
        TypedValueSpec.ValueType valueType = mapJavaType(javaType);
        if (valueType == TypedValueSpec.ValueType.INT) {
            return TypedValueSpec.of(TypedValueSpec.ValueType.INT, "0");
        }
        if (valueType == TypedValueSpec.ValueType.LONG) {
            return TypedValueSpec.of(TypedValueSpec.ValueType.LONG, "0");
        }
        if (valueType == TypedValueSpec.ValueType.DOUBLE) {
            return TypedValueSpec.of(TypedValueSpec.ValueType.DOUBLE, "0.0");
        }
        if (valueType == TypedValueSpec.ValueType.BOOLEAN) {
            return TypedValueSpec.of(TypedValueSpec.ValueType.BOOLEAN, "false");
        }
        if (valueType == TypedValueSpec.ValueType.STRING) {
            return TypedValueSpec.of(TypedValueSpec.ValueType.STRING, "");
        }
        if (isArrayLikeType(javaType)) {
            return TypedValueSpec.of(TypedValueSpec.ValueType.JSON, "[]");
        }
        return TypedValueSpec.of(TypedValueSpec.ValueType.JSON, "{}");
    }

    /**
     * Suggests default argument rows matching {@link TargetMatcherSpec#getParams()}.
     *
     * @param target target matcher specification (may be {@code null})
     * @return list of default argument specifications (empty when no params filter is set)
     */
    public static List<TypedValueSpec> suggestArguments(TargetMatcherSpec target) {
        List<TypedValueSpec> specs = new ArrayList<>();
        if (target == null || !target.hasParams()) {
            return specs;
        }
        for (String paramType : target.getParams()) {
            specs.add(defaultSpecForJavaType(paramType));
        }
        return specs;
    }

    private static boolean isArrayLikeType(String javaType) {
        if (javaType == null) {
            return false;
        }
        String normalized = javaType.trim();
        if (normalized.endsWith("[]") || normalized.endsWith("...")) {
            return true;
        }
        int genericIndex = normalized.indexOf('<');
        if (genericIndex >= 0) {
            normalized = normalized.substring(0, genericIndex).trim();
        }
        return "java.util.List".equals(normalized)
                || "List".equals(normalized)
                || "java.util.ArrayList".equals(normalized)
                || "ArrayList".equals(normalized)
                || "java.util.Set".equals(normalized)
                || "Set".equals(normalized)
                || "java.util.Collection".equals(normalized)
                || "Collection".equals(normalized);
    }
}
