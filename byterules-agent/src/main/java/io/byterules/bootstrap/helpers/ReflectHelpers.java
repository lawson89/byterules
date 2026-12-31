package io.byterules.bootstrap.helpers;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Shared reflective lookup helpers for resolving and invoking accessible public methods on public
 * classes and interfaces across superclass and interface hierarchies.
 */
public final class ReflectHelpers {

    private ReflectHelpers() {
    }

    public static Method findPublicMethod(Class<?> type, String name, Class<?>... paramTypes) {
        if (type == null || type == Object.class || name == null) {
            return null;
        }
        if (Modifier.isPublic(type.getModifiers())) {
            try {
                Method method = type.getMethod(name, paramTypes);
                if (Modifier.isPublic(method.getModifiers())
                        && Modifier.isPublic(method.getDeclaringClass().getModifiers())) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
                // Search interfaces and superclass.
            }
        }
        Class<?>[] interfaces = type.getInterfaces();
        for (int i = 0; i < interfaces.length; i++) {
            Method fromInterface = findPublicMethod(interfaces[i], name, paramTypes);
            if (fromInterface != null) {
                return fromInterface;
            }
        }
        return findPublicMethod(type.getSuperclass(), name, paramTypes);
    }

    public static Object invokePublicNoArg(Object target, String methodName) {
        if (target == null || methodName == null) {
            return null;
        }
        Method method = findPublicMethod(target.getClass(), methodName);
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
