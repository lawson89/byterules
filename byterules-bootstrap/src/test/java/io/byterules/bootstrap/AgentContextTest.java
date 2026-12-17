package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AgentContextTest {

    @BeforeEach
    @AfterEach
    void cleanUp() {
        AgentContext.clear();
    }

    @Test
    void setGetClearAndBlankNormalization() {
        assertNull(AgentContext.get());
        assertEquals("anonymous", AgentContext.getOrDefault("anonymous"));

        AgentContext.set("alice");
        assertEquals("alice", AgentContext.get());
        assertEquals("alice", AgentContext.getOrDefault("anonymous"));

        AgentContext.set("   ");
        assertNull(AgentContext.get());

        AgentContext.set("bob");
        assertEquals("bob", AgentContext.get());

        AgentContext.set(null);
        assertNull(AgentContext.get());

        AgentContext.set("carol");
        AgentContext.clear();
        assertNull(AgentContext.get());
    }

    @Test
    void nestedWithUserScopesRestorePreviousUser() {
        assertNull(AgentContext.get());

        try (AgentContext.Scope outer = AgentContext.withUser("alice")) {
            assertEquals("alice", AgentContext.get());
            try (AgentContext.Scope inner = AgentContext.withUser("bob")) {
                assertEquals("bob", AgentContext.get());
            }
            assertEquals("alice", AgentContext.get());
        }

        assertNull(AgentContext.get());
    }

    @Test
    void threadIsolationAcrossConcurrentThreads() throws Exception {
        AgentContext.set("main-user");

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch bothSet = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<String> threadOne = executor.submit(new Callable<String>() {
                @Override
                public String call() throws Exception {
                    try (AgentContext.Scope scope = AgentContext.withUser("worker-1")) {
                        bothSet.countDown();
                        release.await(5, TimeUnit.SECONDS);
                        return AgentContext.get();
                    }
                }
            });

            Future<String> threadTwo = executor.submit(new Callable<String>() {
                @Override
                public String call() throws Exception {
                    try (AgentContext.Scope scope = AgentContext.withUser("worker-2")) {
                        bothSet.countDown();
                        release.await(5, TimeUnit.SECONDS);
                        return AgentContext.get();
                    }
                }
            });

            bothSet.await(5, TimeUnit.SECONDS);
            assertEquals("main-user", AgentContext.get());
            release.countDown();

            assertEquals("worker-1", threadOne.get(5, TimeUnit.SECONDS));
            assertEquals("worker-2", threadTwo.get(5, TimeUnit.SECONDS));
            assertEquals("main-user", AgentContext.get());
        } finally {
            executor.shutdownNow();
        }
    }
}
