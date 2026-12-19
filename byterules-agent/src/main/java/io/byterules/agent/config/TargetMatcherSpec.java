package io.byterules.agent.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.regex.Pattern;

public final class TargetMatcherSpec {

    private final List<String> classes;
    private final String supertype;
    private final String classRegex;
    private final Pattern classRegexPattern;
    private final List<String> methods;
    private final List<String> params;

    public TargetMatcherSpec(
            List<String> classes,
            String supertype,
            String classRegex,
            Pattern classRegexPattern,
            String method) {
        this(classes, supertype, classRegex, classRegexPattern, Collections.singletonList(method), null);
    }

    public TargetMatcherSpec(
            List<String> classes,
            String supertype,
            String classRegex,
            Pattern classRegexPattern,
            String method,
            List<String> params) {
        this(classes, supertype, classRegex, classRegexPattern, Collections.singletonList(method), params);
    }

    public TargetMatcherSpec(
            List<String> classes,
            String supertype,
            String classRegex,
            Pattern classRegexPattern,
            List<String> methods,
            List<String> params) {
        if (classes == null) {
            this.classes = Collections.emptyList();
        } else {
            this.classes = Collections.unmodifiableList(new ArrayList<>(classes));
        }
        this.supertype = RuleFiles.normalizeNullable(supertype);
        this.classRegex = RuleFiles.normalizeNullable(classRegex);
        this.classRegexPattern = classRegexPattern;
        this.methods = normalizeMethods(methods);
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
        return methods.get(0);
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
        return methods.size() == 1 && "<init>".equals(methods.get(0));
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
                && Objects.equals(methods, that.methods)
                && Objects.equals(params, that.params);
    }

    @Override
    public int hashCode() {
        return Objects.hash(classes, supertype, classRegex, methods, params);
    }
}
