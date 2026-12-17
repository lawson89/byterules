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

    public TargetMatcherSpec(
            List<String> classes,
            String supertype,
            String classRegex,
            Pattern classRegexPattern,
            String method) {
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

    public boolean hasClasses() {
        return !classes.isEmpty();
    }

    public boolean hasSupertype() {
        return supertype != null;
    }

    public boolean hasClassRegex() {
        return classRegexPattern != null;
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
                && Objects.equals(method, that.method);
    }

    @Override
    public int hashCode() {
        return Objects.hash(classes, supertype, classRegex, method);
    }
}
