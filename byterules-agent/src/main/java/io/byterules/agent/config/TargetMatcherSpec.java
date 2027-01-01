package io.byterules.agent.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable target matcher specification for a rule.
 *
 * <p>Requires mutually exclusive exact {@code classes} or {@code supertype} targeting, one or more
 * method names (including {@code <init>} for constructors), and optional exact parameter type
 * descriptors (no wildcard {@code '*'}).
 */
public final class TargetMatcherSpec {

    private final List<String> classes;
    private final String supertype;
    private final List<String> methods;
    private final List<String> params;
    private final String paramsDescriptor;

    /**
     * Creates a matcher targeting a single method name with no parameter filter.
     *
     * @param classes exact class names (mutually exclusive with {@code supertype})
     * @param supertype fully qualified supertype name (mutually exclusive with {@code classes})
     * @param method method name (or {@code <init>} for constructors)
     */
    public TargetMatcherSpec(List<String> classes, String supertype, String method) {
        this(classes, supertype, Collections.singletonList(method), null);
    }

    /**
     * Creates a matcher targeting a single method name with an optional exact parameter type list.
     *
     * @param classes exact class names (mutually exclusive with {@code supertype})
     * @param supertype fully qualified supertype name (mutually exclusive with {@code classes})
     * @param method method name (or {@code <init>} for constructors)
     * @param params optional exact parameter type names
     */
    public TargetMatcherSpec(List<String> classes, String supertype, String method, List<String> params) {
        this(classes, supertype, Collections.singletonList(method), params);
    }

    /**
     * Creates a matcher targeting one or more method names with an optional exact parameter type list.
     *
     * @param classes exact class names (mutually exclusive with {@code supertype})
     * @param supertype fully qualified supertype name (mutually exclusive with {@code classes})
     * @param methods one or more method names (or {@code <init>} for constructors)
     * @param params optional exact parameter type names
     */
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

    /** Returns the unmodifiable list of exact target class names (empty when targeting a supertype). */
    public List<String> getClasses() {
        return classes;
    }

    /** Returns the target supertype name, or {@code null} when targeting exact classes. */
    public String getSupertype() {
        return supertype;
    }

    /** Returns the unmodifiable list of targeted method names. */
    public List<String> getMethods() {
        return methods;
    }

    /** Returns {@code true} if {@code methodName} is included in {@link #getMethods()}. */
    public boolean matchesMethod(String methodName) {
        return methodName != null && methods.contains(methodName);
    }

    /** Returns the exact parameter type list, or {@code null} if all overloads match. */
    public List<String> getParams() {
        return params;
    }

    /** Returns the formatted parameter descriptor {@code (type1,type2)}, or {@code null} if unrestricted. */
    public String getParamsDescriptor() {
        return paramsDescriptor;
    }

    /** Returns {@code true} if exact class names are configured. */
    public boolean hasClasses() {
        return !classes.isEmpty();
    }

    /** Returns {@code true} if a supertype target is configured. */
    public boolean hasSupertype() {
        return supertype != null;
    }

    /** Returns {@code true} if an exact parameter filter is configured. */
    public boolean hasParams() {
        return params != null;
    }

    /** Returns {@code true} if {@code <init>} is included in the targeted methods. */
    public boolean hasConstructor() {
        return methods.contains("<init>");
    }

    /** Returns {@code true} if at least one non-constructor method is targeted. */
    public boolean hasNonConstructorMethod() {
        for (String candidate : methods) {
            if (!"<init>".equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    /** Returns {@code true} if {@code descriptor} matches {@link #getParamsDescriptor()}, or if unfiltered. */
    public boolean matchesParamsDescriptor(String descriptor) {
        if (paramsDescriptor == null) {
            return true;
        }
        return paramsDescriptor.equals(descriptor);
    }

    /** Returns {@code true} if {@code className} is listed in {@link #getClasses()}. */
    public boolean matchesClassName(String className) {
        return className != null && classes.contains(className);
    }

    /** {@inheritDoc} */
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

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        return Objects.hash(classes, supertype, methods, params);
    }
}