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

    public enum TargetKind {
        CLASSES,
        SUPERTYPE,
        CLASS_REGEX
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

    public Path getBundleDirectory() {
        return bundleDirectory;
    }

    public String getRuleId() {
        return ruleId;
    }

    public RuleWhen getWhen() {
        return when;
    }

    public RuleMode getMode() {
        return mode;
    }

    public RuleAction getAction() {
        return action;
    }

    public String getMessage() {
        return message;
    }

    public TargetKind getTargetKind() {
        return targetKind;
    }

    public List<String> getTargetValues() {
        return targetValues;
    }

    public List<String> getMethods() {
        return methods;
    }

    public List<String> getParams() {
        return params;
    }

    public HandlerSourceType getHandlerSourceType() {
        return handlerSourceType;
    }

    public String getHandlerClassName() {
        return handlerClassName;
    }

    public String getScriptFileName() {
        return scriptFileName;
    }

    public String getInlineExpression() {
        return inlineExpression;
    }
}
