package io.byterules.bootstrap.helpers;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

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

    public static boolean hasSupertype(Class<?> candidate, String supertypeName) {
        if (candidate == null || supertypeName == null || supertypeName.isEmpty()) {
            return false;
        }
        if ("java.lang.Object".equals(supertypeName)) {
            return true;
        }
        for (Class<?> c = candidate; c != null; c = c.getSuperclass()) {
            if (supertypeName.equals(c.getName())) {
                return true;
            }
        }
        Set<Class<?>> visited = null;
        Deque<Class<?>> queue = null;
        for (Class<?> c = candidate; c != null; c = c.getSuperclass()) {
            Class<?>[] interfaces = c.getInterfaces();
            for (int i = 0; i < interfaces.length; i++) {
                Class<?> iface = interfaces[i];
                if (supertypeName.equals(iface.getName())) {
                    return true;
                }
                if (visited == null) {
                    visited = new HashSet<>();
                    queue = new ArrayDeque<>();
                }
                if (visited.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        if (queue == null) {
            return false;
        }
        while (!queue.isEmpty()) {
            Class<?> iface = queue.poll();
            Class<?>[] superInterfaces = iface.getInterfaces();
            for (int i = 0; i < superInterfaces.length; i++) {
                Class<?> superIface = superInterfaces[i];
                if (supertypeName.equals(superIface.getName())) {
                    return true;
                }
                if (visited.add(superIface)) {
                    queue.add(superIface);
                }
            }
        }
        return false;
    }
}
