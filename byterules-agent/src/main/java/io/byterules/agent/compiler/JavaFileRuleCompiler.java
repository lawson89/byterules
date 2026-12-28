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

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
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
            "package\\s+([a-zA-Z0-9_.]+)\\s*;");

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
        RuleMetadata metadata = rule.toRuleMetadata();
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
        return compileBundle(bundleBaseDirectory, javaRules, Collections.emptySet(), parentClassLoader);
    }

    public Map<String, RuleHandler> compileBundle(
            Path bundleBaseDirectory,
            List<RuleDefinition> javaRules,
            Set<Path> excludedSourceFiles,
            ClassLoader parentClassLoader) {
        if (javaRules == null || javaRules.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Path> sourceFiles = new LinkedHashSet<>();
        Map<Path, String> preloadedSources = new LinkedHashMap<>();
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
                String sourceCode = RuleFiles.readUtf8File(
                        normalized, "Java handler file", RuleCompilationException::new);
                preloadedSources.put(normalized, sourceCode);
            } catch (RuleCompilationException e) {
                throw new RuleCompilationException(
                        "Failed to compile handler for rule '" + rule.getQualifiedId() + "': " + e.getMessage(),
                        e);
            }
            sourceFiles.add(normalized);
        }
        collectBundleJavaSources(bundleBaseDirectory, sourceFiles, excludedSourceFiles);

        CompiledUnit compiledUnit;
        try {
            compiledUnit = compileAllSources(new ArrayList<>(sourceFiles), preloadedSources, parentClassLoader);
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
            RuleMetadata metadata = rule.toRuleMetadata();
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
        CompiledUnit compiledUnit = compileAllSources(
                Collections.singletonList(normalized), Collections.emptyMap(), parentClassLoader);
        return selectAndInstantiate(compiledUnit, normalized, when, metadata);
    }

    private static CompiledUnit compileAllSources(
            List<Path> sourceFiles,
            Map<Path, String> preloadedSources,
            ClassLoader parentClassLoader) {
        if (sourceFiles.isEmpty()) {
            throw new RuleCompilationException("No Java source files to compile");
        }
        ClassLoader effectiveParent = resolveParentClassLoader(parentClassLoader);
        Map<Path, String> packagesByFile = new LinkedHashMap<>();
        List<Resource> resources = new ArrayList<>(sourceFiles.size());

        for (Path path : sourceFiles) {
            Path normalized = path.toAbsolutePath().normalize();
            String sourceCode = preloadedSources.get(normalized);
            if (sourceCode == null) {
                sourceCode = RuleFiles.readUtf8File(
                        normalized, "Java handler file", RuleCompilationException::new);
            }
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
            if (sourceFiles.size() == 1) {
                Path singleFile = sourceFiles.get(0).toAbsolutePath().normalize();
                throw new RuleCompilationException(
                        "Janino compilation failed for '" + singleFile + "': " + e.getMessage(),
                        e);
            }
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

    private static void collectBundleJavaSources(
            Path bundleBaseDirectory,
            Set<Path> sourceFiles,
            Set<Path> excludedSourceFiles) {
        if (bundleBaseDirectory == null || !Files.isDirectory(bundleBaseDirectory)) {
            return;
        }
        Set<Path> normalizedExcluded = new HashSet<>();
        if (excludedSourceFiles != null) {
            for (Path excluded : excludedSourceFiles) {
                if (excluded != null) {
                    normalizedExcluded.add(excluded.toAbsolutePath().normalize());
                }
            }
        }
        final Path realBase;
        try {
            realBase = bundleBaseDirectory.toRealPath();
        } catch (IOException e) {
            throw new RuleCompilationException(
                    "Failed to resolve real path for bundle directory '" + bundleBaseDirectory + "'",
                    e);
        }
        try (Stream<Path> walk = Files.walk(bundleBaseDirectory)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .forEach(p -> {
                        Path normalized = p.toAbsolutePath().normalize();
                        if (normalizedExcluded.contains(normalized)) {
                            return;
                        }
                        try {
                            Path realCandidate = p.toRealPath();
                            if (!realCandidate.startsWith(realBase)) {
                                throw new RuleCompilationException(
                                        "Java source file '" + normalized
                                                + "' escapes bundle directory '" + bundleBaseDirectory
                                                + "' via symbolic link");
                            }
                        } catch (IOException e) {
                            throw new RuleCompilationException(
                                    "Failed to resolve real path for Java source file '" + normalized + "'",
                                    e);
                        }
                        sourceFiles.add(normalized);
                    });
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

    static String extractPackageName(String sourceCode) {
        if (sourceCode == null || sourceCode.isEmpty()) {
            return "";
        }
        int start = skipLeadingWhitespaceAndComments(sourceCode);
        Matcher matcher = PACKAGE_PATTERN.matcher(sourceCode);
        matcher.region(start, sourceCode.length());
        if (matcher.lookingAt()) {
            return matcher.group(1);
        }
        return "";
    }

    private static int skipLeadingWhitespaceAndComments(String sourceCode) {
        int len = sourceCode.length();
        int i = 0;
        if (len > 0 && sourceCode.charAt(0) == '\uFEFF') {
            i = 1;
        }
        while (i < len) {
            char ch = sourceCode.charAt(i);
            if (Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            if (ch == '/' && i + 1 < len) {
                char next = sourceCode.charAt(i + 1);
                if (next == '/') {
                    i += 2;
                    while (i < len && sourceCode.charAt(i) != '\n' && sourceCode.charAt(i) != '\r') {
                        i++;
                    }
                    continue;
                }
                if (next == '*') {
                    i += 2;
                    int end = sourceCode.indexOf("*/", i);
                    if (end < 0) {
                        return len;
                    }
                    i = end + 2;
                    continue;
                }
            }
            break;
        }
        return i;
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
        String stem = fileStem(javaFile);
        for (Class<? extends RuleHandler> candidate : candidates) {
            if (candidate.getSimpleName().equals(stem)) {
                return candidate;
            }
        }
        throw new RuleCompilationException(
                "No concrete RuleHandler matching '" + expectedBinaryName
                        + "' found in '" + javaFile.toAbsolutePath().normalize() + "'");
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
