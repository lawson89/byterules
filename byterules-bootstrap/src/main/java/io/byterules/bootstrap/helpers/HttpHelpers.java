package io.byterules.bootstrap.helpers;

import java.io.UnsupportedEncodingException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Zero-dependency, {@link ClassValue}-cached reflective HTTP request helpers supporting
 * servlet-style requests ({@code javax.servlet}/{@code jakarta.servlet}) and JDK
 * {@code com.sun.net.httpserver.HttpExchange}-style objects.
 */
public final class HttpHelpers {

    public static final HttpHelpers INSTANCE = new HttpHelpers();

    private static final ClassValue<RequestAdapter> ADAPTER_CACHE = new ClassValue<RequestAdapter>() {
        @Override
        protected RequestAdapter computeValue(Class<?> type) {
            return RequestAdapter.forClass(type);
        }
    };

    private HttpHelpers() {
    }

    public static String method(Object req) {
        if (req == null) {
            return "";
        }
        RequestAdapter adapter = ADAPTER_CACHE.get(req.getClass());
        Object result = invokeNoArg(adapter.methodAccessor, req);
        if (result == null) {
            return "";
        }
        return String.valueOf(result);
    }

    public static String uri(Object req) {
        if (req == null) {
            return "";
        }
        RequestAdapter adapter = ADAPTER_CACHE.get(req.getClass());
        Object result = invokeNoArg(adapter.uriAccessor, req);
        if (result == null) {
            return "";
        }
        return String.valueOf(result);
    }

    public static String header(Object req, String name) {
        if (req == null || name == null || name.isEmpty()) {
            return null;
        }
        RequestAdapter adapter = ADAPTER_CACHE.get(req.getClass());
        if (adapter.headerByNameAccessor != null) {
            Object val = invokeOneArg(adapter.headerByNameAccessor, req, name);
            if (val == null) {
                return null;
            }
            return String.valueOf(val);
        }
        if (adapter.headersMapAccessor != null) {
            Object headersObj = invokeNoArg(adapter.headersMapAccessor, req);
            return extractHeaderFromMap(headersObj, name);
        }
        return null;
    }

    public static String queryParam(Object req, String name) {
        if (req == null || name == null || name.isEmpty()) {
            return null;
        }
        RequestAdapter adapter = ADAPTER_CACHE.get(req.getClass());
        if (adapter.parameterAccessor != null) {
            Object val = invokeOneArg(adapter.parameterAccessor, req, name);
            if (val != null) {
                return String.valueOf(val);
            }
        }
        Object uriObj = invokeNoArg(adapter.uriAccessor, req);
        if (uriObj instanceof URI) {
            return extractQueryParam(((URI) uriObj).getRawQuery(), name);
        }
        if (adapter.queryStringAccessor != null) {
            Object qs = invokeNoArg(adapter.queryStringAccessor, req);
            if (qs != null) {
                return extractQueryParam(String.valueOf(qs), name);
            }
        }
        if (uriObj != null) {
            String raw = String.valueOf(uriObj);
            int q = raw.indexOf('?');
            if (q >= 0 && q < raw.length() - 1) {
                return extractQueryParam(raw.substring(q + 1), name);
            }
        }
        return null;
    }

    /**
     * Extracts the client IP address from the request.
     *
     * <p>Reads the first non-blank comma-separated entry from {@code X-Forwarded-For} when present,
     * falling back to the remote address. Note that {@code X-Forwarded-For} is client-spoofable
     * unless stripped or overwritten by a trusted reverse proxy in front of the application.
     */
    public static String clientIp(Object req) {
        if (req == null) {
            return "";
        }
        String forwarded = firstNonBlankCsvToken(header(req, "X-Forwarded-For"));
        if (forwarded != null) {
            return forwarded;
        }
        RequestAdapter adapter = ADAPTER_CACHE.get(req.getClass());
        if (adapter.remoteAddrAccessor != null) {
            Object val = invokeNoArg(adapter.remoteAddrAccessor, req);
            if (val instanceof InetSocketAddress) {
                InetSocketAddress sockAddr = (InetSocketAddress) val;
                InetAddress addr = sockAddr.getAddress();
                if (addr != null) {
                    return addr.getHostAddress();
                }
                return sockAddr.getHostString();
            }
            if (val != null) {
                return String.valueOf(val);
            }
        }
        return "";
    }

    private static String firstNonBlankCsvToken(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        int start = 0;
        int length = value.length();
        while (start <= length) {
            int comma = value.indexOf(',', start);
            int end;
            if (comma < 0) {
                end = length;
            } else {
                end = comma;
            }
            String token = value.substring(start, end).trim();
            if (!token.isEmpty()) {
                return token;
            }
            if (comma < 0) {
                break;
            }
            start = comma + 1;
        }
        return null;
    }

    private static String extractHeaderFromMap(Object headersObj, String name) {
        if (!(headersObj instanceof Map<?, ?>)) {
            return null;
        }
        Map<?, ?> map = (Map<?, ?>) headersObj;
        Object direct = map.get(name);
        if (direct == null) {
            String lowerName = name.toLowerCase(Locale.ROOT);
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null
                        && String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT).equals(lowerName)) {
                    direct = entry.getValue();
                    break;
                }
            }
        }
        if (direct == null) {
            return null;
        }
        if (direct instanceof List<?>) {
            List<?> list = (List<?>) direct;
            if (list.isEmpty() || list.get(0) == null) {
                return null;
            }
            return String.valueOf(list.get(0));
        }
        return String.valueOf(direct);
    }

    private static String extractQueryParam(String rawQuery, String targetName) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return null;
        }
        String[] pairs = rawQuery.split("&");
        for (String pair : pairs) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String rawKey;
            String rawVal;
            if (eq >= 0) {
                rawKey = pair.substring(0, eq);
                rawVal = pair.substring(eq + 1);
            } else {
                rawKey = pair;
                rawVal = "";
            }
            if (urlDecode(rawKey).equals(targetName)) {
                return urlDecode(rawVal);
            }
        }
        return null;
    }

    public static String urlDecode(String value) {
        if (value == null) {
            return "";
        }
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException ignored) {
            return value;
        }
    }

    private static Object invokeNoArg(Method method, Object target) {
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static Object invokeOneArg(Method method, Object target, String arg) {
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target, arg);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static final class RequestAdapter {
        final Method methodAccessor;
        final Method uriAccessor;
        final Method headerByNameAccessor;
        final Method headersMapAccessor;
        final Method parameterAccessor;
        final Method queryStringAccessor;
        final Method remoteAddrAccessor;

        private RequestAdapter(
                Method methodAccessor,
                Method uriAccessor,
                Method headerByNameAccessor,
                Method headersMapAccessor,
                Method parameterAccessor,
                Method queryStringAccessor,
                Method remoteAddrAccessor) {
            this.methodAccessor = methodAccessor;
            this.uriAccessor = uriAccessor;
            this.headerByNameAccessor = headerByNameAccessor;
            this.headersMapAccessor = headersMapAccessor;
            this.parameterAccessor = parameterAccessor;
            this.queryStringAccessor = queryStringAccessor;
            this.remoteAddrAccessor = remoteAddrAccessor;
        }

        static RequestAdapter forClass(Class<?> type) {
            Method methodAcc = findFirstPublicMethod(type, new String[]{"getMethod", "getRequestMethod"});
            Method uriAcc = findFirstPublicMethod(type, new String[]{"getRequestURI", "getUri"});
            Method headerNameAcc = findFirstPublicMethod(type, new String[]{"getHeader"}, String.class);
            Method headersMapAcc = findFirstPublicMethod(type, new String[]{"getRequestHeaders", "getHeaders"});
            Method paramAcc = findFirstPublicMethod(type, new String[]{"getParameter"}, String.class);
            Method queryAcc = findFirstPublicMethod(type, new String[]{"getQueryString"});
            Method remoteAcc = findFirstPublicMethod(type, new String[]{"getRemoteAddr", "getRemoteAddress"});
            return new RequestAdapter(
                    methodAcc, uriAcc, headerNameAcc, headersMapAcc, paramAcc, queryAcc, remoteAcc);
        }

        private static Method findFirstPublicMethod(Class<?> type, String[] names, Class<?>... paramTypes) {
            for (String name : names) {
                Method found = findPublicMethod(type, name, paramTypes);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }

        private static Method findPublicMethod(Class<?> type, String name, Class<?>... paramTypes) {
            if (type == null || type == Object.class) {
                return null;
            }
            if (Modifier.isPublic(type.getModifiers())) {
                try {
                    Method m = type.getMethod(name, paramTypes);
                    if (Modifier.isPublic(m.getModifiers())
                            && Modifier.isPublic(m.getDeclaringClass().getModifiers())) {
                        return m;
                    }
                } catch (NoSuchMethodException ignored) {
                    // Search interfaces and superclass
                }
            }
            for (Class<?> iface : type.getInterfaces()) {
                Method fromIface = findPublicMethod(iface, name, paramTypes);
                if (fromIface != null) {
                    return fromIface;
                }
            }
            return findPublicMethod(type.getSuperclass(), name, paramTypes);
        }
    }
}
