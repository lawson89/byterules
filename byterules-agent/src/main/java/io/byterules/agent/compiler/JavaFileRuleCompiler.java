package io.byterules.agent.compiler;

import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleFiles;
import io.byterules.agent.config.RuleWhen;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleMetadata;
import org.codehaus.commons.compiler.CompileException;
import org.codehaus.commons.compiler.util.resource.MapResourceCreator;
import org.codehaus.commons.compiler.util.resource.Resource;
import org.codehaus.commons.compiler.util.resource.ResourceFinder;
import org.codehaus.commons.compiler.util.resource.StringResource;
import org.codehaus.janino.ClassLoaderIClassLoader;
import org.codehaus.janino.Compiler;
import org.codehaus.janino.SimpleCompiler;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class JavaFileRuleCompiler {

    private static final Pattern PACKAGE_PATTERN = Pattern.compile(
            "(?m)^\\s*package\\s+([a-zA-Z0-9_.]+)\\s*;");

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

    public Map<String, RuleHandler> compileBundle(
            Path bundleBaseDirectory,
            List<RuleDefinition> javaRules,
            ClassLoader parentClassLoader) {
        if (javaRules == null || javaRules.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Path> sourceFiles = new LinkedHashSet<>();
        for (RuleDefinition rule : javaRules) {
            if (rule == null) {
                continue;
            }
            HandlerSource source = rule.getHandlerSource();
            if (source.getType() != HandlerSourceType.JAVA_FILE) {
                throw new RuleCompilationException(
                        "Rule '" + rule.getQualifiedId() + "' is not a JAVA_FILE handler: " + source.getType());
            }
            Path javaFile = source.getResolvedPath();
            if (javaFile == null) {
                throw new RuleCompilationException(
                        "Rule '" + rule.getQualifiedId() + "' has no resolved path for handler: "
                                + source.getRawValue());
            }
            Path normalized = javaFile.toAbsolutePath().normalize();
            try {
                RuleFiles.readUtf8File(normalized, "Java handler file", RuleCompilationException::new);
            } catch (RuleCompilationException e) {
                throw new RuleCompilationException(
                        "Failed to compile handler for rule '" + rule.getQualifiedId() + "': " + e.getMessage(),
                        e);
            }
            sourceFiles.add(normalized);
        }
        collectBundleJavaSources(bundleBaseDirectory, sourceFiles);

        CompiledUnit compiledUnit;
        try {
            compiledUnit = compileAllSources(new ArrayList<>(sourceFiles), parentClassLoader);
        } catch (RuleCompilationException e) {
            if (javaRules.size() == 1) {
                throw new RuleCompilationException(
                        "Failed to compile handler for rule '" + javaRules.get(0).getQualifiedId()
                                + "': " + e.getMessage(),
                        e);
            }
            throw e;
        }
        Map<String, RuleHandler> handlers = new LinkedHashMap<>();
        for (RuleDefinition rule : javaRules) {
            Path normalizedFile = rule.getHandlerSource().getResolvedPath().toAbsolutePath().normalize();
            RuleMetadata metadata = new RuleMetadata(
                    rule.getBundleId(),
                    rule.getId(),
                    rule.getAction().name(),
                    rule.getMessage());
            try {
                RuleHandler handler = selectAndInstantiate(
                        compiledUnit, normalizedFile, rule.getWhen(), metadata);
                handlers.put(rule.getQualifiedId(), handler);
            } catch (RuleCompilationException e) {
                throw new RuleCompilationException(
                        "Failed to compile handler for rule '" + rule.getQualifiedId() + "': " + e.getMessage(),
                        e);
            }
        }
        return Collections.unmodifiableMap(handlers);
    }

    public RuleHandler compileFiles(
            List<Path> sourceFiles,
            Path targetHandlerFile,
            RuleWhen when,
            RuleMetadata metadata,
            ClassLoader parentClassLoader) {
        if (sourceFiles == null || sourceFiles.isEmpty()) {
            throw new RuleCompilationException("sourceFiles must not be empty");
        }
        if (targetHandlerFile == null) {
            throw new RuleCompilationException("targetHandlerFile must not be null");
        }
        if (when == null) {
            throw new RuleCompilationException("when must not be null");
        }
        Set<Path> uniquePaths = new LinkedHashSet<>();
        for (Path path : sourceFiles) {
            if (path != null) {
                uniquePaths.add(path.toAbsolutePath().normalize());
            }
        }
        Path normalizedTarget = targetHandlerFile.toAbsolutePath().normalize();
        uniquePaths.add(normalizedTarget);
        CompiledUnit compiledUnit = compileAllSources(new ArrayList<>(uniquePaths), parentClassLoader);
        return selectAndInstantiate(compiledUnit, normalizedTarget, when, metadata);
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

        ClassLoader effectiveParent = resolveParentClassLoader(parentClassLoader);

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

        List<Class<? extends RuleHandler>> candidates = loadHandlerCandidates(
                compiledClassLoader, classNames, normalized);
        if (candidates.isEmpty()) {
            throw new RuleCompilationException(
                    "No concrete implementation of " + RuleHandler.class.getName()
                            + " found in '" + normalized + "'");
        }

        Class<? extends RuleHandler> selected = selectHandlerClass(candidates, normalized, null);
        RuleHandler instance = instantiateHandler(selected, metadata, normalized);
        return new PhaseAwareRuleHandler(instance, when, metadata);
    }

    private static CompiledUnit compileAllSources(List<Path> sourceFiles, ClassLoader parentClassLoader) {
        if (sourceFiles.isEmpty()) {
            throw new RuleCompilationException("No Java source files to compile");
        }
        ClassLoader effectiveParent = resolveParentClassLoader(parentClassLoader);
        Map<Path, String> packagesByFile = new LinkedHashMap<>();
        List<Resource> resources = new ArrayList<>(sourceFiles.size());

        for (Path path : sourceFiles) {
            Path normalized = path.toAbsolutePath().normalize();
            String sourceCode = RuleFiles.readUtf8File(
                    normalized, "Java handler file", RuleCompilationException::new);
            packagesByFile.put(normalized, extractPackageName(sourceCode));
            resources.add(new StringResource(normalized.toString(), sourceCode));
        }

        Map<String, byte[]> rawClassResources = new LinkedHashMap<>();
        Compiler compiler = new Compiler(
                ResourceFinder.EMPTY_RESOURCE_FINDER,
                new ClassLoaderIClassLoader(effectiveParent));
        compiler.setClassFileCreator(new MapResourceCreator(rawClassResources));

        try {
            compiler.compile(resources.toArray(new Resource[0]));
        } catch (CompileException | IOException e) {
            throw new RuleCompilationException(
                    "Janino multi-file compilation failed: " + e.getMessage(),
                    e);
        }

        if (rawClassResources.isEmpty()) {
            throw new RuleCompilationException("No classes were produced during multi-file Janino compilation");
        }

        Map<String, byte[]> classBytesByName = new LinkedHashMap<>(rawClassResources.size());
        for (Map.Entry<String, byte[]> entry : rawClassResources.entrySet()) {
            String resourceName = entry.getKey();
            if (resourceName.endsWith(".class")) {
                String className = resourceName
                        .substring(0, resourceName.length() - ".class".length())
                        .replace('/', '.');
                classBytesByName.put(className, entry.getValue());
            }
        }

        ClassLoader bundleClassLoader = new BundleClassLoader(classBytesByName, effectiveParent);
        return new CompiledUnit(bundleClassLoader, classBytesByName.keySet(), packagesByFile);
    }

    private static RuleHandler selectAndInstantiate(
            CompiledUnit unit,
            Path targetFile,
            RuleWhen when,
            RuleMetadata metadata) {
        String expectedPackage = unit.packagesByFile.get(targetFile);
        String expectedBinaryName = buildExpectedClassName(expectedPackage, targetFile);
        List<Class<? extends RuleHandler>> candidates = loadHandlerCandidates(
                unit.classLoader, unit.classNames, targetFile);
        if (candidates.isEmpty()) {
            throw new RuleCompilationException(
                    "No concrete implementation of " + RuleHandler.class.getName()
                            + " found in '" + targetFile + "'");
        }
        Class<? extends RuleHandler> selected = selectHandlerClass(candidates, targetFile, expectedBinaryName);
        RuleHandler instance = instantiateHandler(selected, metadata, targetFile);
        return new PhaseAwareRuleHandler(instance, when, metadata);
    }

    private static void collectBundleJavaSources(Path bundleBaseDirectory, Set<Path> sourceFiles) {
        if (bundleBaseDirectory == null || !Files.isDirectory(bundleBaseDirectory)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(bundleBaseDirectory)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .map(p -> p.toAbsolutePath().normalize())
                    .forEach(sourceFiles::add);
        } catch (IOException e) {
            throw new RuleCompilationException(
                    "Failed to scan Java sources under bundle directory '" + bundleBaseDirectory + "'",
                    e);
        }
    }

    private static List<Class<? extends RuleHandler>> loadHandlerCandidates(
            ClassLoader classLoader,
            Set<String> classNames,
            Path targetFile) {
        List<Class<? extends RuleHandler>> candidates = new ArrayList<>();
        for (String className : classNames) {
            try {
                Class<?> loaded = classLoader.loadClass(className);
                if (RuleHandler.class.isAssignableFrom(loaded)
                        && !loaded.isInterface()
                        && !Modifier.isAbstract(loaded.getModifiers())) {
                    candidates.add(loaded.asSubclass(RuleHandler.class));
                }
            } catch (ClassNotFoundException e) {
                throw new RuleCompilationException(
                        "Failed to load compiled class '" + className + "' from '" + targetFile + "'",
                        e);
            }
        }
        return candidates;
    }

    private static ClassLoader resolveParentClassLoader(ClassLoader parentClassLoader) {
        if (parentClassLoader != null) {
            return parentClassLoader;
        }
        return JavaFileRuleCompiler.class.getClassLoader();
    }

    private static String extractPackageName(String sourceCode) {
        Matcher matcher = PACKAGE_PATTERN.matcher(sourceCode);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }

    private static String buildExpectedClassName(String packageName, Path javaFile) {
        String stem = fileStem(javaFile);
        if (packageName == null || packageName.isEmpty()) {
            return stem;
        }
        return packageName + "." + stem;
    }

    private static String fileStem(Path javaFile) {
        String fileName = javaFile.getFileName().toString();
        int dotIdx = fileName.lastIndexOf('.');
        if (dotIdx > 0) {
            return fileName.substring(0, dotIdx);
        }
        return fileName;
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
            Path javaFile,
            String expectedBinaryName) {
        if (expectedBinaryName != null) {
            for (Class<? extends RuleHandler> candidate : candidates) {
                if (candidate.getName().equals(expectedBinaryName)) {
                    return candidate;
                }
            }
            for (Class<? extends RuleHandler> candidate : candidates) {
                if (candidate.getName().startsWith(expectedBinaryName + "$")) {
                    return candidate;
                }
            }
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        String stem = fileStem(javaFile);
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

    private static final class BundleClassLoader extends ClassLoader {
        private final Map<String, byte[]> classBytes;

        BundleClassLoader(Map<String, byte[]> classBytes, ClassLoader parent) {
            super(parent);
            this.classBytes = classBytes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classBytes.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    private static final class CompiledUnit {
        final ClassLoader classLoader;
        final Set<String> classNames;
        final Map<Path, String> packagesByFile;

        CompiledUnit(
                ClassLoader classLoader,
                Set<String> classNames,
                Map<Path, String> packagesByFile) {
            this.classLoader = classLoader;
            this.classNames = classNames;
            this.packagesByFile = packagesByFile;
        }
    }
}
