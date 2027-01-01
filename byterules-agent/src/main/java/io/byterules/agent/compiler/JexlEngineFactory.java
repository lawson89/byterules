package io.byterules.agent.compiler;

import io.byterules.bootstrap.InvocationContext;
import org.apache.commons.jexl3.JexlArithmetic;
import org.apache.commons.jexl3.JexlBuilder;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.JexlException;
import org.apache.commons.jexl3.JexlOperator;
import org.apache.commons.jexl3.introspection.JexlMethod;
import org.apache.commons.jexl3.introspection.JexlPermissions;
import org.apache.commons.jexl3.introspection.JexlPropertyGet;
import org.apache.commons.jexl3.introspection.JexlPropertySet;
import org.apache.commons.jexl3.introspection.JexlUberspect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Factory for strict, sandboxed Apache Commons JEXL 3 engines configured with
 * {@link JexlPermissions#RESTRICTED} plus ByteRules bootstrap/helper packages and fluent
 * {@link InvocationContext} property resolution.
 */
public final class JexlEngineFactory {

    private static final int DEFAULT_CACHE_SIZE = 512;
    private static final String BOOTSTRAP_PERMISSION = "io.byterules.bootstrap.*";
    private static final String BOOTSTRAP_HELPERS_PERMISSION = "io.byterules.bootstrap.helpers.*";
    private static final Object[] EMPTY_ARGS = new Object[0];

    private static final Set<String> INVOCATION_CONTEXT_PROPERTIES = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList(
                    "signature",
                    "targetClass",
                    "self",
                    "args",
                    "argCount",
                    "returnValue",
                    "returnValueOverrideCount",
                    "thrown",
                    "ruleContext",
                    "rule",
                    "currentUser")));

    private static final JexlUberspect.PropertyResolver INVOCATION_CONTEXT_RESOLVER =
            new JexlUberspect.PropertyResolver() {
                @Override
                public JexlPropertyGet getPropertyGet(JexlUberspect uber, Object obj, Object identifier) {
                    if (!(obj instanceof InvocationContext) || !(identifier instanceof String)) {
                        return null;
                    }
                    String prop = (String) identifier;
                    if (!INVOCATION_CONTEXT_PROPERTIES.contains(prop)) {
                        return null;
                    }
                    JexlMethod accessor = uber.getMethod(obj, prop, EMPTY_ARGS);
                    if (accessor == null) {
                        return null;
                    }
                    return new InvocationContextPropertyGet(prop, accessor);
                }

                @Override
                public JexlPropertySet getPropertySet(
                        JexlUberspect uber, Object obj, Object identifier, Object arg) {
                    return null;
                }
            };

    private static final List<JexlUberspect.PropertyResolver> INVOCATION_CONTEXT_POJO_RESOLVERS =
            buildInvocationContextPojoResolvers();

    private static final JexlUberspect.ResolverStrategy STRATEGY =
            new JexlUberspect.ResolverStrategy() {
                @Override
                public List<JexlUberspect.PropertyResolver> apply(JexlOperator op, Object obj) {
                    List<JexlUberspect.PropertyResolver> base = JexlUberspect.JEXL_STRATEGY.apply(op, obj);
                    if (obj instanceof InvocationContext && base == JexlUberspect.POJO) {
                        return INVOCATION_CONTEXT_POJO_RESOLVERS;
                    }
                    return base;
                }
            };

    private JexlEngineFactory() {
    }

    /**
     * Creates a sandboxed {@link JexlEngine} with access limited to
     * {@code io.byterules.bootstrap.*} and {@code io.byterules.bootstrap.helpers.*}.
     *
     * @return a configured strict JEXL engine
     */
    public static JexlEngine createDefaultEngine() {
        return createEngine(Collections.<String>emptyList());
    }

    /**
     * Creates a sandboxed {@link JexlEngine} granting access to the default bootstrap packages plus
     * any additional bundle-declared {@code jexl_allow} permission specs.
     *
     * @param extraPermissions optional extra {@link JexlPermissions} allowlist entries (may be {@code null})
     * @return a configured strict JEXL engine
     */
    public static JexlEngine createEngine(List<String> extraPermissions) {
        List<String> permissionsList = new ArrayList<>();
        permissionsList.add(BOOTSTRAP_PERMISSION);
        permissionsList.add(BOOTSTRAP_HELPERS_PERMISSION);
        if (extraPermissions != null) {
            for (String extra : extraPermissions) {
                if (extra != null && !extra.trim().isEmpty()) {
                    permissionsList.add(extra.trim());
                }
            }
        }
        Collections.sort(permissionsList);
        JexlPermissions permissions = JexlPermissions.RESTRICTED.compose(
                permissionsList.toArray(new String[0]));

        return new JexlBuilder()
                .cache(DEFAULT_CACHE_SIZE)
                .arithmetic(new JexlArithmetic(false))
                .strategy(STRATEGY)
                .strict(true)
                .safe(false)
                .silent(false)
                .permissions(permissions)
                .create();
    }

    private static List<JexlUberspect.PropertyResolver> buildInvocationContextPojoResolvers() {
        List<JexlUberspect.PropertyResolver> resolvers =
                new ArrayList<JexlUberspect.PropertyResolver>(JexlUberspect.POJO.size() + 1);
        boolean inserted = false;
        for (JexlUberspect.PropertyResolver resolver : JexlUberspect.POJO) {
            resolvers.add(resolver);
            if (!inserted && resolver == JexlUberspect.JexlResolver.PROPERTY) {
                resolvers.add(INVOCATION_CONTEXT_RESOLVER);
                inserted = true;
            }
        }
        if (!inserted) {
            resolvers.add(INVOCATION_CONTEXT_RESOLVER);
        }
        return Collections.unmodifiableList(resolvers);
    }

    private static final class InvocationContextPropertyGet implements JexlPropertyGet {

        private final String propertyName;
        private final JexlMethod accessor;

        InvocationContextPropertyGet(String propertyName, JexlMethod accessor) {
            this.propertyName = propertyName;
            this.accessor = accessor;
        }

        @Override
        public Object invoke(Object target) throws Exception {
            return accessor.invoke(target, EMPTY_ARGS);
        }

        @Override
        public Object tryInvoke(Object target, Object key) throws JexlException.TryFailed {
            if (!(target instanceof InvocationContext) || !propertyName.equals(key)) {
                return JexlEngine.TRY_FAILED;
            }
            return accessor.tryInvoke(propertyName, target, EMPTY_ARGS);
        }

        @Override
        public boolean tryFailed(Object rval) {
            return rval == JexlEngine.TRY_FAILED;
        }

        @Override
        public boolean isCacheable() {
            return accessor.isCacheable();
        }
    }
}
