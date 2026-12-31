package io.byterules.agent.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class TargetMatcherSpec {

    private final List<String> classes;
    private final String supertype;
    private final List<String> methods;
    private final List<String> params;
    private final String paramsDescriptor;

    public TargetMatcherSpec(List<String> classes, String supertype, String method) {
        this(classes, supertype, Collections.singletonList(method), null);
    }

    public TargetMatcherSpec(List<String> classes, String supertype, String method, List<String> params) {
        this(classes, supertype, Collections.singletonList(method), params);
    }

    public TargetMatcherSpec(List<String> classes, String supertype, List<String> methods, List<String> params) {
        this.classes = normalizeClasses(classes);
        this.supertype = RuleFiles.normalizeNullable(supertype);
        this.methods = normalizeMethods(methods);
        this.params = normalizeParams(params);
        if (this.params == null) {
            this.paramsDescriptor = null;
        } else {
            this.paramsDescriptor = "(" + String.join(",", this.params) + ")";
        }
        if (this.classes.isEmpty() && this.supertype == null) {
            throw new IllegalArgumentException(
                    "TargetMatcherSpec requires either classes or supertype");
        }
        if (!this.classes.isEmpty() && this.supertype != null) {
            throw new IllegalArgumentException(
                    "TargetMatcherSpec cannot specify both classes and supertype");
        }
    }

    private static List<String> normalizeClasses(List<String> rawClasses) {
        if (rawClasses == null || rawClasses.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> deduped = new LinkedHashSet<>();
        for (String raw : rawClasses) {
            if (raw == null || raw.trim().isEmpty()) {
                throw new IllegalArgumentException("TargetMatcherSpec class name must not be blank");
            }
            deduped.add(raw.trim());
        }
        return Collections.unmodifiableList(new ArrayList<>(deduped));
    }

    private static List<String> normalizeMethods(List<String> rawMethods) {
        if (rawMethods == null || rawMethods.isEmpty()) {
            throw new IllegalArgumentException("TargetMatcherSpec requires at least one non-blank method");
        }
        Set<String> deduped = new LinkedHashSet<>();
        for (String raw : rawMethods) {
            if (raw == null || raw.trim().isEmpty()) {
                throw new IllegalArgumentException("TargetMatcherSpec method must not be blank");
            }
            deduped.add(raw.trim());
        }
        return Collections.unmodifiableList(new ArrayList<>(deduped));
    }

    private static List<String> normalizeParams(List<String> rawParams) {
        if (rawParams == null) {
            return null;
        }
        List<String> normalized = new ArrayList<>(rawParams.size());
        for (String raw : rawParams) {
            if (raw == null || raw.trim().isEmpty() || "*".equals(raw.trim())) {
                throw new IllegalArgumentException(
                        "TargetMatcherSpec params entries must be exact non-blank type names (wildcard '*' is not supported)");
            }
            normalized.add(raw.trim());
        }
        return Collections.unmodifiableList(normalized);
    }

    public List<String> getClasses() {
        return classes;
    }

    public String getSupertype() {
        return supertype;
    }

    public List<String> getMethods() {
        return methods;
    }

    public boolean matchesMethod(String methodName) {
        return methodName != null && methods.contains(methodName);
    }

    public List<String> getParams() {
        return params;
    }

    public String getParamsDescriptor() {
        return paramsDescriptor;
    }

    public boolean hasClasses() {
        return !classes.isEmpty();
    }

    public boolean hasSupertype() {
        return supertype != null;
    }

    public boolean hasParams() {
        return params != null;
    }

    public boolean hasConstructor() {
        return methods.contains("<init>");
    }

    public boolean hasNonConstructorMethod() {
        for (String candidate : methods) {
            if (!"<init>".equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    public boolean matchesParamsDescriptor(String descriptor) {
        if (paramsDescriptor == null) {
            return true;
        }
        return paramsDescriptor.equals(descriptor);
    }

    public boolean matchesParameters(List<String> actualParamTypes) {
        if (params == null) {
            return true;
        }
        if (actualParamTypes == null) {
            return false;
        }
        return params.equals(actualParamTypes);
    }

    public boolean matchesClassName(String className) {
        return className != null && classes.contains(className);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TargetMatcherSpec)) {
            return false;
        }
        TargetMatcherSpec that = (TargetMatcherSpec) o;
        return Objects.equals(classes, that.classes)
                && Objects.equals(supertype, that.supertype)
                && Objects.equals(methods, that.methods)
                && Objects.equals(params, that.params);
    }

    @Override
    public int hashCode() {
        return Objects.hash(classes, supertype, methods, params);
    }
}