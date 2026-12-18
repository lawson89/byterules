package io.byterules.agent.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public final class TargetMatcherSpec {

    private final List<String> classes;
    private final String supertype;
    private final String classRegex;
    private final Pattern classRegexPattern;
    private final String method;
    private final List<String> params;

    public TargetMatcherSpec(
            List<String> classes,
            String supertype,
            String classRegex,
            Pattern classRegexPattern,
            String method) {
        this(classes, supertype, classRegex, classRegexPattern, method, null);
    }

    public TargetMatcherSpec(
            List<String> classes,
            String supertype,
            String classRegex,
            Pattern classRegexPattern,
            String method,
            List<String> params) {
        if (classes == null) {
            this.classes = Collections.emptyList();
        } else {
            this.classes = Collections.unmodifiableList(new ArrayList<>(classes));
        }
        this.supertype = normalizeNullable(supertype);
        this.classRegex = normalizeNullable(classRegex);
        this.classRegexPattern = classRegexPattern;
        if (method == null || method.trim().isEmpty()) {
            throw new IllegalArgumentException("TargetMatcherSpec method must not be blank");
        }
        this.method = method.trim();
        if (params == null) {
            this.params = null;
        } else {
            this.params = Collections.unmodifiableList(new ArrayList<>(params));
        }
        if (this.classes.isEmpty() && this.supertype == null && this.classRegexPattern == null) {
            throw new IllegalArgumentException(
                    "TargetMatcherSpec requires at least one of classes, supertype, or class_regex");
        }
    }

    private static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    public List<String> getClasses() {
        return classes;
    }

    public String getSupertype() {
        return supertype;
    }

    public String getClassRegex() {
        return classRegex;
    }

    public Pattern getClassRegexPattern() {
        return classRegexPattern;
    }

    public String getMethod() {
        return method;
    }

    public List<String> getParams() {
        return params;
    }

    public boolean hasClasses() {
        return !classes.isEmpty();
    }

    public boolean hasSupertype() {
        return supertype != null;
    }

    public boolean hasClassRegex() {
        return classRegexPattern != null;
    }

    public boolean hasParams() {
        return params != null;
    }

    public boolean isConstructor() {
        return "<init>".equals(method);
    }

    public boolean matchesParameters(List<String> actualParamTypes) {
        if (params == null) {
            return true;
        }
        if (actualParamTypes == null) {
            return false;
        }
        if (params.size() != actualParamTypes.size()) {
            return false;
        }
        for (int i = 0; i < params.size(); i++) {
            String expected = params.get(i);
            if (!"*".equals(expected) && !expected.equals(actualParamTypes.get(i))) {
                return false;
            }
        }
        return true;
    }

    public boolean matchesClassName(String className) {
        if (className == null) {
            return false;
        }
        if (classes.contains(className)) {
            return true;
        }
        if (classRegexPattern != null && classRegexPattern.matcher(className).matches()) {
            return true;
        }
        return false;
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
                && Objects.equals(classRegex, that.classRegex)
                && Objects.equals(method, that.method)
                && Objects.equals(params, that.params);
    }

    @Override
    public int hashCode() {
        return Objects.hash(classes, supertype, classRegex, method, params);
    }
}
