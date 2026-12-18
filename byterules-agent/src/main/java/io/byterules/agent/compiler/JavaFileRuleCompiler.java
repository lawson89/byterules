package io.byterules.agent.compiler;

import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleFiles;
import io.byterules.agent.config.RuleWhen;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleMetadata;
import org.codehaus.commons.compiler.CompileException;
import org.codehaus.janino.SimpleCompiler;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class JavaFileRuleCompiler {

    public JavaFileRuleCompiler() {
    }

    public RuleHandler compile(RuleDefinition rule, ClassLoader parentClassLoader) {
        if (rule == null) {
            throw new RuleCompilationException("RuleDefinition must not be null");
        }
        HandlerSource source = rule.getHandlerSource();
        if (source.getType() != HandlerSourceType.JAVA_FILE) {
            throw new RuleCompilationException(
                    "Rule '" + rule.getQualifiedId() + "' is not a JAVA_FILE handler: " + source.getType());
        }
        Path javaFile = source.getResolvedPath();
        if (javaFile == null) {
            throw new RuleCompilationException(
                    "Rule '" + rule.getQualifiedId() + "' has no resolved path for handler: " + source.getRawValue());
        }
        RuleMetadata metadata = new RuleMetadata(
                rule.getBundleId(),
                rule.getId(),
                rule.getAction().name(),
                rule.getMessage());
        try {
            return compileFile(javaFile, rule.getWhen(), metadata, parentClassLoader);
        } catch (RuleCompilationException e) {
            throw new RuleCompilationException(
                    "Failed to compile handler for rule '" + rule.getQualifiedId() + "': " + e.getMessage(),
                    e);
        }
    }

    public RuleHandler compileFile(Path javaFile, RuleWhen when, ClassLoader parentClassLoader) {
        return compileFile(javaFile, when, null, parentClassLoader);
    }

    public RuleHandler compileFile(
            Path javaFile,
            RuleWhen when,
            RuleMetadata metadata,
            ClassLoader parentClassLoader) {
        if (javaFile == null) {
            throw new RuleCompilationException("javaFile must not be null");
        }
        if (when == null) {
            throw new RuleCompilationException("when must not be null");
        }
        Path normalized = javaFile.toAbsolutePath().normalize();
        String sourceCode = RuleFiles.readUtf8File(normalized, "Java handler file", RuleCompilationException::new);

        ClassLoader effectiveParent = parentClassLoader;
        if (effectiveParent == null) {
            effectiveParent = JavaFileRuleCompiler.class.getClassLoader();
        }

        // Create a fresh SimpleCompiler (and disposable ByteArrayClassLoader) per compilation
        // with no static/instance retention so old handler classes can be GC'd on reload.
        SimpleCompiler compiler = new SimpleCompiler();
        compiler.setParentClassLoader(effectiveParent);
        try {
            compiler.cook(normalized.toString(), sourceCode);
        } catch (CompileException e) {
            throw new RuleCompilationException(
                    "Janino compilation failed for '" + normalized + "': " + e.getMessage(),
                    e);
        }

        ClassLoader compiledClassLoader = compiler.getClassLoader();
        Set<String> classNames = compiler.getBytecodes().keySet();
        if (classNames.isEmpty()) {
            throw new RuleCompilationException("No classes were produced when compiling '" + normalized + "'");
        }

        List<Class<? extends RuleHandler>> candidates = new ArrayList<>();
        for (String className : classNames) {
            try {
                Class<?> loaded = compiledClassLoader.loadClass(className);
                if (RuleHandler.class.isAssignableFrom(loaded)
                        && !loaded.isInterface()
                        && !Modifier.isAbstract(loaded.getModifiers())) {
                    candidates.add(loaded.asSubclass(RuleHandler.class));
                }
            } catch (ClassNotFoundException e) {
                throw new RuleCompilationException(
                        "Failed to load compiled class '" + className + "' from '" + normalized + "'",
                        e);
            }
        }

        if (candidates.isEmpty()) {
            throw new RuleCompilationException(
                    "No concrete implementation of " + RuleHandler.class.getName()
                            + " found in '" + normalized + "'");
        }

        Class<? extends RuleHandler> selected = selectHandlerClass(candidates, normalized);
        RuleHandler instance = instantiateHandler(selected, metadata, normalized);
        return new PhaseAwareRuleHandler(instance, when, metadata);
    }

    private static RuleHandler instantiateHandler(
            Class<? extends RuleHandler> selected,
            RuleMetadata metadata,
            Path normalized) {
        if (metadata != null) {
            try {
                Constructor<? extends RuleHandler> metaCtor = selected.getDeclaredConstructor(RuleMetadata.class);
                return metaCtor.newInstance(metadata);
            } catch (NoSuchMethodException ignored) {
                // Fall back to no-arg constructor
            } catch (ReflectiveOperationException e) {
                throw new RuleCompilationException(
                        "Failed to instantiate RuleHandler '" + selected.getName()
                                + "' with RuleMetadata constructor from '" + normalized + "'",
                        e);
            }
        }
        try {
            return selected.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new RuleCompilationException(
                    "Failed to instantiate RuleHandler '" + selected.getName()
                            + "' from '" + normalized + "' (ensure a public no-arg constructor exists)",
                    e);
        }
    }

    private static Class<? extends RuleHandler> selectHandlerClass(
            List<Class<? extends RuleHandler>> candidates,
            Path javaFile) {
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        String fileName = javaFile.getFileName().toString();
        String stem = fileName;
        int dotIdx = fileName.lastIndexOf('.');
        if (dotIdx > 0) {
            stem = fileName.substring(0, dotIdx);
        }
        for (Class<? extends RuleHandler> candidate : candidates) {
            if (candidate.getSimpleName().equals(stem)) {
                return candidate;
            }
        }
        for (Class<? extends RuleHandler> candidate : candidates) {
            if (!candidate.getName().contains("$")) {
                return candidate;
            }
        }
        return candidates.get(0);
    }
}
