package io.byterules.studio.authoring;

import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Request payload for appending a new rule (and optional handler/script file) to an existing bundle.
 */
public final class NewRuleRequest {

    /** Selects whether a new rule matches explicit class names or a supertype hierarchy. */
    public enum TargetKind {
        /** Match one or more exact fully qualified class names. */
        CLASSES,
        /** Match subclasses or implementations of a supertype. */
        SUPERTYPE
    }

    private final Path bundleDirectory;
    private final String ruleId;
    private final RuleWhen when;
    private final RuleMode mode;
    private final RuleAction action;
    private final String message;
    private final TargetKind targetKind;
    private final List<String> targetValues;
    private final List<String> methods;
    private final List<String> params;
    private final HandlerSourceType handlerSourceType;
    private final String handlerClassName;
    private final String scriptFileName;
    private final String inlineExpression;

    /**
     * Creates a request to append a new rule to an existing bundle.
     *
     * @param bundleDirectory existing bundle directory
     * @param ruleId rule identifier unique within the bundle
     * @param when interception phase
     * @param mode rule mode
     * @param action rule action
     * @param message optional audit/violation message
     * @param targetKind exact-class or supertype targeting mode
     * @param targetValues class names or single supertype name
     * @param methods targeted method names
     * @param params optional exact parameter type names
     * @param handlerSourceType handler implementation type
     * @param handlerClassName Java handler class name (for {@link HandlerSourceType#JAVA_FILE})
     * @param scriptFileName script filename (for {@link HandlerSourceType#JEXL_SCRIPT})
     * @param inlineExpression inline expression text (for {@link HandlerSourceType#JEXL_EXPR})
     */
    public NewRuleRequest(
            Path bundleDirectory,
            String ruleId,
            RuleWhen when,
            RuleMode mode,
            RuleAction action,
            String message,
            TargetKind targetKind,
            List<String> targetValues,
            List<String> methods,
            List<String> params,
            HandlerSourceType handlerSourceType,
            String handlerClassName,
            String scriptFileName,
            String inlineExpression) {
        this.bundleDirectory = bundleDirectory;
        this.ruleId = ruleId;
        this.when = when;
        this.mode = mode;
        this.action = action;
        this.message = message;
        this.targetKind = targetKind;
        this.targetValues = copyList(targetValues);
        this.methods = copyList(methods);
        this.params = copyList(params);
        this.handlerSourceType = handlerSourceType;
        this.handlerClassName = handlerClassName;
        this.scriptFileName = scriptFileName;
        this.inlineExpression = inlineExpression;
    }

    private static List<String> copyList(List<String> source) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(source));
    }

    /** Returns the target bundle directory. */
    public Path getBundleDirectory() {
        return bundleDirectory;
    }

    /** Returns the new rule identifier. */
    public String getRuleId() {
        return ruleId;
    }

    /** Returns the interception phase. */
    public RuleWhen getWhen() {
        return when;
    }

    /** Returns the rule mode. */
    public RuleMode getMode() {
        return mode;
    }

    /** Returns the rule action. */
    public RuleAction getAction() {
        return action;
    }

    /** Returns the optional message. */
    public String getMessage() {
        return message;
    }

    /** Returns the target matching kind. */
    public TargetKind getTargetKind() {
        return targetKind;
    }

    /** Returns the unmodifiable list of target class or supertype names. */
    public List<String> getTargetValues() {
        return targetValues;
    }

    /** Returns the unmodifiable list of targeted method names. */
    public List<String> getMethods() {
        return methods;
    }

    /** Returns the unmodifiable list of optional exact parameter type names. */
    public List<String> getParams() {
        return params;
    }

    /** Returns the handler implementation type. */
    public HandlerSourceType getHandlerSourceType() {
        return handlerSourceType;
    }

    /** Returns the Java handler class name, or {@code null}. */
    public String getHandlerClassName() {
        return handlerClassName;
    }

    /** Returns the JEXL script filename, or {@code null}. */
    public String getScriptFileName() {
        return scriptFileName;
    }

    /** Returns the inline JEXL expression text, or {@code null}. */
    public String getInlineExpression() {
        return inlineExpression;
    }
}
