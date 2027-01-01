# ByteRules Java Rule Handler Classloading Architecture

This guide explains how JVM classloading works in ByteRules—specifically for Janino-compiled `.java` bundle handlers—across standard classpath applications, Spring Boot executable fat JARs, multi-WAR Tomcat / Servlet containers, parent-first vs. child-first classloaders, plugin architectures, and hot-reloads.

> For the end-to-end startup, compilation, instrumentation, and runtime dispatch flow, see [`rule-lifecycle.md`](rule-lifecycle.md).

---

## 1. Overview & TL;DR Mental Model

JVM classloading is the single most common source of confusion when writing Java rule handlers (`handlers/*.java`) for frameworks like Spring Boot or Tomcat. Keeping three rules in mind resolves almost every surprise:

1. **Delegation:** When asked to load a class, a standard (parent-first) `ClassLoader` asks its parent first before checking its own JARs or bytecode.
2. **Upward-Only Visibility:** A child `ClassLoader` can see classes loaded by its parent, grandparent, and the Bootstrap ClassLoader. A parent `ClassLoader` can **never** look downward into a child `ClassLoader`.
3. **Class Identity is `(ClassLoader, BinaryName)`:** Two classes with the exact same package and class name (for example, `com.acme.UserPrincipal`) loaded by two different `ClassLoader` instances are **two completely distinct, incompatible `Class<?>` objects** in the JVM.

### ByteRules' 3-Tier ClassLoader Topology

```mermaid
flowchart TB
    Boot["<b>Bootstrap ClassLoader (null)</b><br/>java.base • <b>byterules-bootstrap</b><br/>(RuleDispatcher, RuleHandler, AbstractRuleHandler,<br/>InvocationContext, RuleContext, AuditEvent, ByteRulesStatus)"]
    Platform["<b>Platform ClassLoader</b><br/>java.sql • java.naming • java.xml • JDK modules"]
    App["<b>System / AppClassLoader</b><br/>Host -cp / launcher • <b>byterules-agent</b><br/>(io.byterules.shaded.* + unshaded io.byterules.bootstrap.helpers.*)"]

    BundleA["<b>BundleClassLoader A (disposable, parent-first)</b><br/>Bundle A handlers/*.java + helper classes<br/>(replaced &amp; GC-able on hot-reload)"]
    BundleB["<b>BundleClassLoader B (disposable, parent-first)</b><br/>Bundle B handlers/*.java + helper classes<br/>(isolated from Bundle A)"]

    ChildApp["<b>Child Application ClassLoaders</b><br/>Spring Boot LaunchedClassLoader (BOOT-INF/*)<br/>Tomcat ParallelWebappClassLoader (WEB-INF/*)<br/>OSGi / plugin / custom URLClassLoaders"]

    Boot --> Platform --> App
    App --> BundleA
    App --> BundleB
    App --> ChildApp

    BundleA -. "cannot import down into" .-> ChildApp
    ChildApp -. "runtime objects passed as Object<br/>via RuleDispatcher on Bootstrap" .-> Boot
```

**TL;DR:**
- **Byte Buddy instrumentation** sees every modifiable `ClassLoader` in the JVM, including Spring Boot's `LaunchedClassLoader` and Tomcat's `ParallelWebappClassLoader`s.
- **Janino `.java` handler compilation** only sees `handlerParentClassLoader` (defaulting to `AppClassLoader`) at `import` time.
- **Runtime `onEnter` / `onExit` calls** deliver the real live objects from any child `ClassLoader` as `Object` / `Class<?>` via `InvocationContext`, bridged by `byterules-bootstrap` on the Bootstrap ClassLoader.

---

## 2. How ByteRules Loads & Compiles `.java` Bundle Handlers

### 2.1 Bootstrap ClassLoader Injection (`byterules-bootstrap`)

During `premain` / `agentmain`, `ByteRulesAgent.ensureBootstrapJarInjected(Instrumentation)` (`byterules-agent/src/main/java/io/byterules/agent/ByteRulesAgent.java:118-140`):

1. Probes `Class.forName("io.byterules.bootstrap.RuleDispatcher", false, null)`. If `RuleDispatcher` is already visible on the Bootstrap ClassLoader, it returns immediately.
2. Calls `RuleFiles.extractEmbeddedBootstrapJar(ByteRulesAgent.class)` to extract `/META-INF/byterules-bootstrap.jar` to a temporary JAR marked `deleteOnExit()`.
3. Appends the JAR via `Instrumentation.appendToBootstrapClassLoaderSearch(new JarFile(...))`.

This puts `RuleDispatcher`, `RuleHandler`, `AbstractRuleHandler`, `InvocationContext`, `RuleContext`, `RuleMetadata`, `RuleRegistry`, `AuditEvent`, `AuditSink`, `RuleBlockedException`, and `ByteRulesStatus` on the Bootstrap ClassLoader.

**Why it matters:** Byte Buddy inlines advice bytecode (`MethodEntryAdvice`, `VoidMethodExitAdvice`, `NonVoidMethodExitAdvice`, `ConstructorExitAdvice`) directly into target classes—whether that target is `java.lang.ProcessBuilder` on the Bootstrap loader or a Spring `@RestController` deep inside a child loader. The instrumented target class *itself* must resolve `RuleDispatcher`. Placing `byterules-bootstrap` on the Bootstrap ClassLoader guarantees universal visibility and a **single class identity** for the entire SPI across the JVM.

**Java 9+ JPMS constraint:** On Java 9+, the Bootstrap ClassLoader only sees `java.base` (not `java.sql`, which lives in the Platform ClassLoader). That is why `byterules-bootstrap` has zero `java.sql.*` imports, while `JdbcHelpers` lives in `byterules-agent` on `AppClassLoader`.

### 2.2 System / `AppClassLoader` Shading & Unshaded Helpers (`byterules-agent`)

When attached with `-javaagent:byterules-agent.jar`, the JVM loads `byterules-agent` onto the **System (`AppClassLoader`) ClassLoader**:

- **Shaded dependencies (`byterules-agent/pom.xml:131-160`):** Third-party agent libraries are relocated under `io.byterules.shaded.*` so they never conflict with versions in the host application:
  - `net.bytebuddy` → `io.byterules.shaded.net.bytebuddy`
  - `org.codehaus.janino` / `org.codehaus.commons` → `io.byterules.shaded.org.codehaus.*`
  - `org.apache.commons.jexl3` / `org.apache.commons.logging` → `io.byterules.shaded.org.apache.commons.*`
  - `org.tomlj` / `org.antlr` → `io.byterules.shaded.org.*`
- **Unshaded helper API:** `io.byterules.bootstrap.helpers.*` (`HttpHelpers`, `JdbcHelpers`, `NetHelpers`, `PiiHelpers`, `ProcessHelpers`, `ReflectHelpers`, `TextHelpers`) stay unshaded in `byterules-agent` so both `.java` and `.jexl` rule handlers can import and invoke them cleanly.

### 2.3 Per-Bundle Disposable `BundleClassLoader` (Janino)

`DynamicRuleManager` (`byterules-agent/src/main/java/io/byterules/agent/runtime/DynamicRuleManager.java:64-97`) defaults `handlerParentClassLoader` to `DynamicRuleManager.class.getClassLoader()` (the System / `AppClassLoader`).

When compiling a bundle, `JavaFileRuleCompiler.compileAllSources(...)` (`byterules-agent/src/main/java/io/byterules/agent/compiler/JavaFileRuleCompiler.java:132-185`):

1. Resolves external types during compilation via `new ClassLoaderIClassLoader(effectiveParent)`.
2. Compiles **all active `.java` files in that bundle together in memory** so handlers within the same bundle can share sibling helper classes (such as `JdbcSqlCache`).
3. Loads the compiled bytecode into a brand-new `BundleClassLoader(classBytesByName, effectiveParent)` (`JavaFileRuleCompiler.java:381-397`).

`BundleClassLoader` uses standard **parent-first** delegation (`super(parent)` + overriding `findClass`, not `loadClass`):

1. Checks whether the class is already loaded by this `BundleClassLoader`.
2. Delegates up to `effectiveParent` (`AppClassLoader` → Platform → Bootstrap).
3. Falls back to `BundleClassLoader.findClass(name)` to define classes compiled from that bundle's `.java` sources.

**Isolation & reload lifecycle:**
- **Between bundles:** Bundle A and Bundle B each receive their own `BundleClassLoader`. They cannot accidentally link against each other's helper classes.
- **Across hot-reloads:** Every reload creates a new `BundleClassLoader`. Once `RuleDispatcher.setRegistry(...)` atomically swaps in the new `CompiledRuleSet`, the previous `BundleClassLoader` and its compiled handler classes become unreachable and eligible for garbage collection.

---

## 3. Compile-Time Handler Visibility vs. Runtime Instrumentation Visibility

The #1 source of classloading confusion is mixing up what ByteRules can *instrument* with what a `.java` handler can *`import`*.

| Mechanism | Reachable ClassLoaders | Can Target / Access | Limitations |
| --- | --- | --- | --- |
| **Byte Buddy Instrumentation** (`ByteBuddyInstrumentationEngine`) | **Every modifiable `ClassLoader` in the JVM** (`transform(..., ClassLoader, ...)` and `getAllLoadedClasses()`) | JDK classes, `AppClassLoader`, Spring Boot `LaunchedClassLoader`, Tomcat `ParallelWebappClassLoader`, plugin/custom loaders | Cannot instrument unmodifiable/ignored internal classes |
| **Janino `.java` Compile-Time `import`** (`JavaFileRuleCompiler`) | `handlerParentClassLoader` (default: `AppClassLoader`) + Platform + Bootstrap | JDK types (`java.util.*`, `java.sql.*`, `javax.naming.*`), `io.byterules.bootstrap.*`, `io.byterules.bootstrap.helpers.*`, sibling `.java` files in the same bundle, JARs on `-cp` | **Cannot** `import` classes living inside child classloaders (`BOOT-INF/lib`, `WEB-INF/lib`, plugins) |
| **Runtime `InvocationContext`** (`onEnter` / `onExit`) | Objects from **whichever `ClassLoader` invoked the target method** | `ctx.self()`, `ctx.args()`, `ctx.returnValue()`, `ctx.targetClass()` | Delivered typed as `Object` / `Class<?>` unless shared on a common parent/JDK type |

### Janino `.java` vs. JEXL 3 (`jexl_allow`) Across Child ClassLoaders

| Aspect | Janino `.java` Handler | JEXL 3 (`expr` / `.jexl`) |
| --- | --- | --- |
| **Method Resolution** | Static bytecode linking at compile time against `handlerParentClassLoader` | Dynamic runtime Uberspect inspection of `target.getClass()` |
| **Child ClassLoader Objects** | Must use JDK interfaces, `HttpHelpers` / `JdbcHelpers`, or `ReflectHelpers` | Can call domain methods directly once allowlisted via `jexl_allow = ["com.example.domain.*"]` |
| **Steady-State Overhead** | ~20 ns, zero-allocation fast path with full Java 8 control flow | Slightly higher dynamic dispatch overhead |
| **Best Fit** | Complex guards, stateful correlation (`RuleContext`), zero-dependency portable bundles | Concise policies or quick inspection of child-classloader domain objects without reflection boilerplate |

---

## 4. Framework & Container Deep Dives

### 4.1 Standard Classpath Apps (`java -cp ...`)

When an application is launched with a flat `-classpath` (including IDE launches and most unit tests), application classes and dependencies live on `AppClassLoader` right alongside `byterules-agent`:

- Both bytecode instrumentation and direct `import com.example.MyService;` inside `.java` handlers work out of the box.
- **Portability trade-off:** Even in flat `-cp` apps, directly importing application types couples the bundle to the host classpath. Avoiding app-specific imports lets the same bundle validate and dry-run in **ByteRules Studio**, offline CI, and executable fat JARs without modification.

### 4.2 Spring & Spring Boot Executable Fat JARs (`LaunchedClassLoader`)

In an **unpacked / IDE / `-cp`** Spring launch, Spring JARs sit on `AppClassLoader`. In an **executable fat JAR** (`java -jar my-spring-boot-app.jar`), they do not:

- `AppClassLoader` contains only Spring Boot's launcher classes (`JarLauncher`).
- Your application classes (`BOOT-INF/classes`) and dependencies (`BOOT-INF/lib/*.jar`: Spring Security, Spring Web, Hibernate, HikariCP, Jakarta Servlet) live inside a **child** `LaunchedClassLoader` (`org.springframework.boot.loader.launch.LaunchedClassLoader` in Spring Boot 3.2+, or `LaunchedURLClassLoader` in earlier releases).

**Consequences:**
- ByteRules matches and instruments Spring beans, `@RestController`s, `FrameworkServlet`, `SecurityContext`, and HikariCP `Statement` implementations inside `LaunchedClassLoader` seamlessly, including `supertype` rules.
- Writing `import org.springframework.security.core.Authentication;` or `import jakarta.servlet.http.HttpServletRequest;` in a `.java` handler fails Janino compilation because `AppClassLoader` cannot see downward into `LaunchedClassLoader`.

**Repository Reference Pattern: `bundles/spring-boot-4-jdbc-audit/`**

The built-in Spring Boot JDBC audit bundle works inside any executable fat JAR (and validates cleanly in ByteRules Studio) with **zero** Spring or Servlet compile-time imports:

- **`SpringSecurityPrincipalHandler.java`** reads `Authentication` via `ReflectHelpers.invokePublicNoArg(...)` instead of importing Spring Security types:

```java
Object authentication = argOrNull(ctx, 0);
Object nameObj = ReflectHelpers.invokePublicNoArg(authentication, "getName");
Object authenticatedObj = ReflectHelpers.invokePublicNoArg(authentication, "isAuthenticated");
```

- **`ServletRequestPrincipalHandler.java`** delegates HTTP extraction to `HttpHelpers` (`HttpHelpers.method(request)`, `HttpHelpers.uri(request)`, `HttpHelpers.clientIp(request)`), avoiding `import jakarta.servlet.http.HttpServletRequest;`.
- **`AuditJdbcExecutionHandler.java`** operates on standard Platform JDK types (`java.sql.Connection`) and `JdbcHelpers` (`isPrepared`, `isWriteQuery`, `hasInjectionPattern`, `schema`, `catalog`).
- **Proxies, wrappers & re-entrancy depth counters:** Spring AOP / CGLIB / JDK dynamic proxies and connection-pool wrappers (such as HikariCP delegating to the underlying JDBC driver `Statement`) can trigger a rule multiple times for a single logical call. Prefer `supertype` matching for interfaces/base classes, and track a nesting counter in `RuleContext` (see `AuditJdbcExecutionHandler.KEY_JDBC_DEPTH` and `ServletRequestPrincipalHandler.KEY_HTTP_DEPTH`) so only the outermost call (`depth == 0`) emits the audit event.

### 4.3 Multi-WAR Tomcat & Servlet Containers

In a multi-WAR servlet container, a single JVM hosts multiple independent web applications under one `-javaagent:byterules-agent.jar`:

```mermaid
flowchart TB
    Boot["<b>Bootstrap ClassLoader (null)</b><br/>java.base • <b>byterules-bootstrap</b>"]
    Platform["<b>Platform ClassLoader</b><br/>java.sql • java.naming"]
    System["<b>System / AppClassLoader</b><br/>Tomcat bootstrap • <b>byterules-agent</b>"]
    Common["<b>Common ClassLoader</b><br/>$CATALINA_BASE/lib<br/>(jakarta.servlet-api, shared JNDI drivers)"]
    Bundle["<b>BundleClassLoader</b><br/>(disposable, parent-first)"]
    WarA["<b>ParallelWebappClassLoader (webapp-a)</b><br/>WEB-INF/classes • WEB-INF/lib<br/>(com.acme.UserPrincipal #A)"]
    WarB["<b>ParallelWebappClassLoader (webapp-b)</b><br/>WEB-INF/classes • WEB-INF/lib<br/>(com.acme.UserPrincipal #B)"]

    Boot --> Platform --> System
    System --> Bundle
    System --> Common
    Common --> WarA
    Common --> WarB
```

**Cross-WAR class identity:** If both `webapp-a.war` and `webapp-b.war` package `com.acme.UserPrincipal`, the JVM treats `(WebappLoaderA, com.acme.UserPrincipal)` and `(WebappLoaderB, com.acme.UserPrincipal)` as two unrelated classes.

**How ByteRules handles multi-WAR Tomcat cleanly:**
- **Single agent protects every WAR:** Rules targeting `com.acme.PaymentService` or `supertype = "java.sql.Statement"` automatically instrument matching classes in both `webapp-a` and `webapp-b`.
- **Leak-free Tier 3 `WeakClassCache`:** When `supertype` matchers are present, `MatchingRuleRegistry` uses `WeakClassCache` (`byterules-agent/src/main/java/io/byterules/agent/compiler/WeakClassCache.java:23-95`), a lock-free cache keyed by weak `Class<?>` identity references drained via a `ReferenceQueue` (`MAX_TRACKED_CLASSES = 4096`). Each WAR's `Class<?>` resolves independently without collision, and when a WAR is undeployed or redeployed, ByteRules **does not strongly pin `WebappClassLoader`** or leak Metaspace.
- **Per-WAR scoping when policies differ:** Handlers can inspect the owning WAR at runtime using `ctx.targetClass().getClassLoader()`, the request URI/context path (via `HttpHelpers.uri(request)` or `ReflectHelpers.invokePublicNoArg(request, "getContextPath")`), or attributes placed on `RuleContext`.

### 4.4 Parent-First vs. Child-First (Parent-Last) ClassLoaders

| Model | Lookup Order | Typical Examples |
| --- | --- | --- |
| **Parent-First** | Parent → ... → Bootstrap, then self | Standard JDK `ClassLoader.loadClass`, ByteRules `BundleClassLoader`, Spring Boot `LaunchedClassLoader` |
| **Child-First (Parent-Last)** | Bootstrap/container APIs → self (`WEB-INF/*`), then parent | Tomcat `ParallelWebappClassLoader`, plugin engines, Flink/Spark user-code loaders |

**Can a child-first WAR break `byterules-bootstrap`?**
In Tomcat, `WebappClassLoaderBase` checks the Bootstrap/Platform `javaseClassLoader` *before* local `WEB-INF/classes` and `WEB-INF/lib`, protecting `java.*` and bootstrap-injected agent classes from being shadowed. Even so, host applications that call `RuleContext` or `ByteRulesStatus` directly should declare `byterules-bootstrap` with `<scope>provided</scope>` so `WEB-INF/lib` stays clean and split-SPI conflicts cannot occur.

**The duplicate-JAR `ClassCastException` trap (`-cp` + `WEB-INF/lib`):**
A classic mistake is copying an application library (e.g., `foo-1.0.jar`) onto Tomcat's system `-cp` solely so a `.java` handler can write `import com.foo.Token;`, while `webapp-a.war` bundles `foo-2.0.jar` in `WEB-INF/lib` under child-first loading:

1. `BundleClassLoader` (parent-first → `AppClassLoader`) resolves `com.foo.Token` to `(AppClassLoader, com.foo.Token)`.
2. `webapp-a` (child-first → `WebappClassLoader`) creates `ctx.argOrNull(0)` as `(WebappClassLoader, com.foo.Token)`.
3. Inside the handler, `arg instanceof com.foo.Token` returns **`false`**.
4. Casting `(com.foo.Token) arg` throws:
   ```text
   ClassCastException: com.foo.Token cannot be cast to com.foo.Token
   ```

**How to avoid it:** Never duplicate application/framework JARs onto the system `-cp` just to satisfy handler `import` statements. Cross classloader boundaries using:
- JDK / Bootstrap types (`String`, `Number`, `Map`, `List`, `Collection`, `java.sql.*`, `RuleContext`),
- Unshaded reflective helpers (`HttpHelpers`, `JdbcHelpers`, `ReflectHelpers`), or
- JEXL rules (`jexl_allow = ["com.foo.*"]`) that dispatch dynamically against the runtime object's actual `Class<?>`.

### 4.5 Plugin Architectures, OSGi, Custom ClassLoaders & JPMS

- **Thread Context ClassLoader (TCCL):** During `onEnter` / `onExit`, `Thread.currentThread().getContextClassLoader()` remains whatever the application or container configured for that thread. If a handler ever changes TCCL, it must restore the previous loader in a `finally` block.
- **`Class.forName` trap:** Calling 1-arg `Class.forName(name)` uses the caller's `BundleClassLoader` (which delegates to `AppClassLoader`). When you intentionally need to look up a class from the instrumented target's own module or plugin loader, use `Class.forName(name, false, ctx.targetClass().getClassLoader())`.
- **Java 9+ JPMS module readability:** Named modules cannot read an unnamed/bootstrap class unless a read edge exists. `ByteBuddyInstrumentationEngine.installTransformer(...)` (`byterules-agent/src/main/java/io/byterules/agent/runtime/ByteBuddyInstrumentationEngine.java:201`) calls `.assureReadEdgeTo(instrumentation, RuleDispatcher.class)` automatically before weaving advice bytecode.

---

## 5. Hot-Reload, Memory-Leak Safety & Testing Checklist

1. **Expect `BundleClassLoader` to be discarded on every reload:** Do not hold references to handler instances, handler `Class<?>` objects, or bundle-defined types outside the bundle.
2. **Never store bundle-defined classes in `RuleContext.global()`:** `RuleContext.global()` lives on the Bootstrap ClassLoader for the lifetime of the JVM. Putting an instance of a bundle-defined enum, DTO, or inner class into `RuleContext.global()` (or a static JDK collection) strongly pins `object` → `Class<?>` → `BundleClassLoader` and prevents garbage collection across hot-reloads.
3. **Follow the `JdbcSqlCache` weak-key pattern:** In `bundles/spring-boot-4-jdbc-audit/handlers/JdbcSqlCache.java:23-35`, shared state stored in `RuleContext.global()` uses strictly JDK types (`Map<Object, String>`) backed by `Collections.synchronizedMap(new WeakHashMap<Object, String>())`:
   - Values are `String` (never a bundle-defined class), so old `BundleClassLoader`s are GC-able on reload.
   - Keys (`Statement` instances) are held weakly, so Tomcat `WebappClassLoader`s and closed statements are never retained.
4. **Custom `handlerParentClassLoader` for embedded hosts and tests:** When embedding ByteRules programmatically or running integration tests against isolated application classes, use:
   - the 5-arg `DynamicRuleManager(instrumentation, compiler, bundlePaths, testModeEnabled, handlerParentClassLoader)` constructor (`DynamicRuleManager.java:82-97`), or
   - `RuleSetCompiler.compile(bundlePaths, parentClassLoader, testModeEnabled)`.
5. **Zero-dependency bundles stay portable everywhere:** Handlers that stick to JDK types, `io.byterules.bootstrap.*`, and `io.byterules.bootstrap.helpers.*` compile and dry-run cleanly in **ByteRules Studio** and offline CI pipelines where host application JARs are not present.

---

## 6. Quick Troubleshooting Table

| Symptom | Root Cause | Fix |
| --- | --- | --- |
| Janino `CompileException`: cannot resolve `org.springframework.*`, `jakarta.servlet.*`, or app class | Target class lives in a child classloader (`LaunchedClassLoader`, `ParallelWebappClassLoader`, plugin loader) invisible to `AppClassLoader` | Remove the `import`; use JDK interfaces, `HttpHelpers` / `JdbcHelpers`, `ReflectHelpers`, or a JEXL rule with `jexl_allow` |
| `ClassCastException: com.foo.Token cannot be cast to com.foo.Token` | Same class loaded by two different loaders (duplicate JAR on system `-cp` and child-first `WEB-INF/lib`, or across two WARs) | Remove the duplicate JAR from system `-cp`; interact via JDK types, `ReflectHelpers`, or JEXL |
| `NoClassDefFoundError` / `LinkageError` referencing `io.byterules.bootstrap.*` | Duplicate `byterules-bootstrap.jar` packaged inside an app/WAR bypassing bootstrap identity, or `java.sql.*` used inside `byterules-bootstrap` | Declare `byterules-bootstrap` as `<scope>provided</scope>` in host apps; keep `java.sql.*` out of `byterules-bootstrap` (use `JdbcHelpers` in `byterules-agent`) |
| `Class.forName("com.plugin.Foo")` throws `ClassNotFoundException` inside handler | 1-arg `Class.forName` searches `BundleClassLoader` → `AppClassLoader`, not the target's loader | Use `Class.forName(name, false, ctx.targetClass().getClassLoader())` |
| Metaspace grows after repeated hot-reloads or WAR redeploys | Bundle-defined class or strong target object reference stored in `RuleContext.global()` or static map | Store only JDK types in `RuleContext.global()` and wrap target-object keys in `WeakHashMap` (see `JdbcSqlCache.java`) |
