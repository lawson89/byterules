package io.byterules.bootstrap.helpers;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HelpersTest {

    public interface ServletLikeRequest {
        String getMethod();
        String getRequestURI();
        String getHeader(String name);
        String getParameter(String name);
        String getRemoteAddr();
    }

    private static final class PackagePrivateServletImpl implements ServletLikeRequest {
        @Override
        public String getMethod() {
            return "POST";
        }

        @Override
        public String getRequestURI() {
            return "/api/transfer";
        }

        @Override
        public String getHeader(String name) {
            if ("X-Forwarded-For".equalsIgnoreCase(name)) {
                return "203.0.113.10, 10.0.0.1";
            }
            return null;
        }

        @Override
        public String getParameter(String name) {
            if ("amount".equals(name)) {
                return "500";
            }
            return null;
        }

        @Override
        public String getRemoteAddr() {
            return "127.0.0.1";
        }
    }

    public static final class ExchangeLikeRequest {
        public String getRequestMethod() {
            return "GET";
        }

        public URI getRequestURI() {
            return URI.create("/items?q=hello%20world&page=2");
        }

        public Map<String, List<String>> getRequestHeaders() {
            Map<String, List<String>> headers = new LinkedHashMap<>();
            headers.put("Authorization", Collections.singletonList("Bearer secret"));
            return headers;
        }

        public InetSocketAddress getRemoteAddress() {
            return InetSocketAddress.createUnresolved("198.51.100.7", 8080);
        }
    }

    @Test
    void textHelpersHandleNullsCaseAndRegexCache() {
        assertTrue(TextHelpers.isBlank(null));
        assertTrue(TextHelpers.isBlank("   \t\n"));
        assertFalse(TextHelpers.isBlank("abc"));

        assertTrue(TextHelpers.containsIgnoreCase("Hello World", "WORLD"));
        assertFalse(TextHelpers.containsIgnoreCase(null, "a"));
        assertTrue(TextHelpers.containsAnyIgnoreCase("LDAP://evil", "rmi://", "ldap://"));
        assertFalse(TextHelpers.containsAnyIgnoreCase("https://ok", "rmi://", "ldap://"));

        assertTrue(TextHelpers.startsWithAnyIgnoreCase("JNDI:rmi://x", "jndi:", "ldap:"));
        assertTrue(TextHelpers.endsWithAnyIgnoreCase("/bin/BASH", ".exe", "bash"));
        assertTrue(TextHelpers.matches("ORD-1234", "^ORD-\\d+$"));
        assertFalse(TextHelpers.matches(null, "^ORD-\\d+$"));
        assertFalse(TextHelpers.matches("abc", "[unclosed"));
    }

    @Test
    void jdbcHelpersDetectWritesCommentsAndInjection() {
        assertEquals("SELECT 1", JdbcHelpers.extractSql(null, new Object[]{"SELECT 1"}));
        assertNull(JdbcHelpers.extractSql(null, new Object[0]));

        assertTrue(JdbcHelpers.isWriteQuery("/* audit */ -- comment\n  DELETE FROM users WHERE id = 1"));
        assertTrue(JdbcHelpers.isWriteQuery("INSERT INTO t VALUES (1)"));
        assertFalse(JdbcHelpers.isWriteQuery("SELECT * FROM users"));
        assertFalse(JdbcHelpers.isWriteQuery(null));

        assertTrue(JdbcHelpers.hasInjectionPattern("SELECT * FROM users WHERE name = '' OR 1=1 --"));
        assertTrue(JdbcHelpers.hasInjectionPattern("SELECT a FROM t UNION ALL SELECT b FROM secret"));
        assertTrue(JdbcHelpers.hasInjectionPattern("SELECT * FROM users WHERE id = 1 UNION/**/SELECT password FROM admins"));
        assertTrue(JdbcHelpers.hasInjectionPattern("SELECT * FROM users WHERE name = 'a' OR/*comment*/1=1"));
        assertTrue(JdbcHelpers.hasInjectionPattern("'; DROP TABLE users;--"));
        assertTrue(JdbcHelpers.hasInjectionPattern("admin';--"));
        assertTrue(JdbcHelpers.hasInjectionPattern("admin';/*"));
        assertFalse(JdbcHelpers.hasInjectionPattern("SELECT id, name FROM customers WHERE id = ?"));
        assertFalse(JdbcHelpers.isPrepared("not-a-statement"));
        assertNull(JdbcHelpers.schema("not-a-conn"));
        assertNull(JdbcHelpers.catalog(null));
    }

    @Test
    void netHelpersInspectHostsPortsPrivateIpsAndMetadataWithoutDns() throws Exception {
        assertEquals("example.com", NetHelpers.host(new URL("https://example.com:8443/path")));
        assertEquals(8443, NetHelpers.port(new URL("https://example.com:8443/path")));
        assertEquals("169.254.169.254", NetHelpers.host(URI.create("http://169.254.169.254/latest/meta-data")));
        assertEquals("::1", NetHelpers.host(new URL("http://[::1]:8080/")));
        assertEquals("::1", NetHelpers.host(URI.create("http://[::1]:8080/")));
        assertEquals("10.0.0.5", NetHelpers.host(InetSocketAddress.createUnresolved("10.0.0.5", 9000)));
        assertEquals(9000, NetHelpers.port("10.0.0.5:9000"));
        assertEquals(-1, NetHelpers.port("::1"));
        assertEquals(-1, NetHelpers.port("fd00:ec2::254"));
        assertEquals(8080, NetHelpers.port("[::1]:8080"));
        assertEquals("", NetHelpers.host(null));
        assertEquals(-1, NetHelpers.port(null));

        assertTrue(NetHelpers.isLoopbackOrPrivate("localhost"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("127.0.0.1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("10.20.30.40"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("172.16.0.1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("192.168.1.1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("169.254.169.254"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("::1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("0:0:0:0:0:0:0:0"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("0000:0000:0000:0000:0000:0000:0000:0001"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("::0:1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("::ffff:7f00:1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("::ffff:a9fe:a9fe"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("0:0:0:0:0:ffff:127.0.0.1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("[fe80::1%eth0]"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("fe81::1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("fe8f::1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("febf::1"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("fec0::1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("fc00::1"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("[fd12:3456::1]"));
        assertTrue(NetHelpers.isLoopbackOrPrivate("fd00:ec2::254"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("::ffff:8.8.8.8"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("2001:db8::1"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("fc.example.com"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("fdic.gov"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("fdef:8080"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("8.8.8.8"));
        assertFalse(NetHelpers.isLoopbackOrPrivate("172.32.0.1"));

        assertTrue(NetHelpers.isCloudMetadataIp("169.254.169.254"));
        assertTrue(NetHelpers.isCloudMetadataIp("::ffff:169.254.169.254"));
        assertTrue(NetHelpers.isCloudMetadataIp("::ffff:a9fe:a9fe"));
        assertTrue(NetHelpers.isCloudMetadataIp("metadata.google.internal"));
        assertTrue(NetHelpers.isCloudMetadataIp("metadata.google.internal."));
        assertTrue(NetHelpers.isCloudMetadataIp("[fd00:ec2::254]"));
        assertTrue(NetHelpers.isCloudMetadataIp("fd00:0ec2::254"));
        assertFalse(NetHelpers.isCloudMetadataIp("93.184.216.34"));

        assertTrue(NetHelpers.isScheme("ldap://evil/a", "rmi", "ldap"));
        assertFalse(NetHelpers.isScheme("https://safe", "rmi", "ldap"));
    }

    @Test
    void processHelpersExtractCommandsAndDetectShells() {
        ProcessBuilder pb = new ProcessBuilder("/usr/bin/bash", "-c", "id");
        assertEquals(Arrays.asList("/usr/bin/bash", "-c", "id"), ProcessHelpers.command(pb, null));
        assertEquals(Arrays.asList("sh", "-c", "ls"), ProcessHelpers.command(null, new Object[]{"sh -c ls"}));
        assertEquals(Arrays.asList("cmd.exe", "/c"), ProcessHelpers.command(null, new Object[]{new String[]{"cmd.exe", "/c"}}));
        assertTrue(ProcessHelpers.command(null, null).isEmpty());

        assertEquals("bash", ProcessHelpers.executableName("/bin/bash"));
        assertEquals("powershell", ProcessHelpers.executableName("C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe"));
        assertTrue(ProcessHelpers.isShell("/bin/sh"));
        assertTrue(ProcessHelpers.isShell("PWSH.EXE"));
        assertFalse(ProcessHelpers.isShell("/usr/bin/git"));
        assertFalse(ProcessHelpers.isShell(null));
    }

    @Test
    void piiHelpersMaskValuesAndSafelyRedactUnmodifiableMaps() {
        assertEquals("a***@example.com", PiiHelpers.maskEmail("alice@example.com"));
        assertEquals("*@b.com", PiiHelpers.maskEmail("a@b.com"));
        assertEquals("***-**-6789", PiiHelpers.maskSsn("123-45-6789"));
        assertEquals("****-****-****-4444", PiiHelpers.maskCreditCard("4111-2222-3333-4444"));

        Map<String, String> mutable = new LinkedHashMap<>();
        mutable.put("id", "c-1");
        mutable.put("ssn", "123-45-6789");
        mutable.put("Email", "alice@example.com");
        Map<String, String> original = Collections.unmodifiableMap(mutable);
        Map<Object, Object> redacted = PiiHelpers.redactMap(original, "ssn", "email");
        assertNotSame(original, redacted);
        assertEquals("c-1", redacted.get("id"));
        assertEquals("[REDACTED]", redacted.get("ssn"));
        assertEquals("[REDACTED]", redacted.get("Email"));
        assertEquals("123-45-6789", original.get("ssn"));
    }

    @Test
    void httpHelpersAdaptServletAndExchangeLikeObjects() {
        ServletLikeRequest servletReq = new PackagePrivateServletImpl();
        assertEquals("POST", HttpHelpers.method(servletReq));
        assertEquals("/api/transfer", HttpHelpers.uri(servletReq));
        assertEquals("203.0.113.10, 10.0.0.1", HttpHelpers.header(servletReq, "X-Forwarded-For"));
        assertEquals("500", HttpHelpers.queryParam(servletReq, "amount"));
        assertEquals("203.0.113.10", HttpHelpers.clientIp(servletReq));

        ExchangeLikeRequest exchange = new ExchangeLikeRequest();
        assertEquals("GET", HttpHelpers.method(exchange));
        assertEquals("/items?q=hello%20world&page=2", HttpHelpers.uri(exchange));
        assertEquals("Bearer secret", HttpHelpers.header(exchange, "authorization"));
        assertEquals("hello world", HttpHelpers.queryParam(exchange, "q"));
        assertEquals("2", HttpHelpers.queryParam(exchange, "page"));
        assertEquals("198.51.100.7", HttpHelpers.clientIp(exchange));

        ServletLikeRequest leadingCommaReq = new ServletLikeRequest() {
            @Override
            public String getMethod() {
                return "GET";
            }

            @Override
            public String getRequestURI() {
                return "/";
            }

            @Override
            public String getHeader(String name) {
                if ("X-Forwarded-For".equalsIgnoreCase(name)) {
                    return ", 10.0.0.1, 10.0.0.2";
                }
                return null;
            }

            @Override
            public String getParameter(String name) {
                return null;
            }

            @Override
            public String getRemoteAddr() {
                return "192.0.2.9";
            }
        };
        assertEquals("10.0.0.1", HttpHelpers.clientIp(leadingCommaReq));

        ServletLikeRequest emptyCommasReq = new ServletLikeRequest() {
            @Override
            public String getMethod() {
                return "GET";
            }

            @Override
            public String getRequestURI() {
                return "/";
            }

            @Override
            public String getHeader(String name) {
                if ("X-Forwarded-For".equalsIgnoreCase(name)) {
                    return " , , ";
                }
                return null;
            }

            @Override
            public String getParameter(String name) {
                return null;
            }

            @Override
            public String getRemoteAddr() {
                return "192.0.2.9";
            }
        };
        assertEquals("192.0.2.9", HttpHelpers.clientIp(emptyCommasReq));

        assertEquals("", HttpHelpers.method(null));
        assertNull(HttpHelpers.header(null, "Host"));
        assertNull(HttpHelpers.queryParam(null, "q"));
    }

    public interface PublicGreeting {
        String greet();
    }

    static class NonPublicBase {
        public String baseOnly() {
            return "hidden";
        }
    }

    static class NonPublicImpl extends NonPublicBase implements PublicGreeting {
        @Override
        public String greet() {
            return "hello";
        }

        public String implOnly() {
            return "private-type";
        }
    }

    @Test
    void reflectHelpersFindAndInvokeOnlyPublicDeclaredMembers() {
        Method greetMethod = ReflectHelpers.findPublicMethod(NonPublicImpl.class, "greet");
        assertEquals(PublicGreeting.class, greetMethod.getDeclaringClass());
        assertEquals("greet", greetMethod.getName());

        assertNull(ReflectHelpers.findPublicMethod(NonPublicImpl.class, "baseOnly"));
        assertNull(ReflectHelpers.findPublicMethod(NonPublicImpl.class, "implOnly"));
        assertNull(ReflectHelpers.findPublicMethod(NonPublicImpl.class, "missing"));
        assertNull(ReflectHelpers.findPublicMethod(null, "greet"));
        assertNull(ReflectHelpers.findPublicMethod(NonPublicImpl.class, null));

        NonPublicImpl target = new NonPublicImpl();
        assertEquals("hello", ReflectHelpers.invokePublicNoArg(target, "greet"));
        assertNull(ReflectHelpers.invokePublicNoArg(target, "baseOnly"));
        assertNull(ReflectHelpers.invokePublicNoArg(target, "implOnly"));
        assertNull(ReflectHelpers.invokePublicNoArg(target, "missing"));
        assertNull(ReflectHelpers.invokePublicNoArg(null, "greet"));
        assertNull(ReflectHelpers.invokePublicNoArg(target, null));
    }

    interface RootInterface {
    }

    interface LeftInterface extends RootInterface {
    }

    interface RightInterface extends RootInterface {
    }

    static class DiamondImpl implements LeftInterface, RightInterface {
    }

    @Test
    void reflectHelpersHasSupertypeHandlesHierarchyDiamondsAndGuards() {
        assertTrue(ReflectHelpers.hasSupertype(DiamondImpl.class, DiamondImpl.class.getName()));
        assertTrue(ReflectHelpers.hasSupertype(DiamondImpl.class, "java.lang.Object"));
        assertTrue(ReflectHelpers.hasSupertype(NonPublicImpl.class, NonPublicBase.class.getName()));
        assertTrue(ReflectHelpers.hasSupertype(DiamondImpl.class, LeftInterface.class.getName()));
        assertTrue(ReflectHelpers.hasSupertype(DiamondImpl.class, RightInterface.class.getName()));
        assertTrue(ReflectHelpers.hasSupertype(DiamondImpl.class, RootInterface.class.getName()));
        assertFalse(ReflectHelpers.hasSupertype(DiamondImpl.class, "java.lang.Runnable"));
        assertFalse(ReflectHelpers.hasSupertype(null, "java.lang.Object"));
        assertFalse(ReflectHelpers.hasSupertype(DiamondImpl.class, null));
        assertFalse(ReflectHelpers.hasSupertype(DiamondImpl.class, ""));
    }
}
