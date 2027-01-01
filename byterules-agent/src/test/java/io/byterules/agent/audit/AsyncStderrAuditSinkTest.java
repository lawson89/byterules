package io.byterules.agent.audit;

import io.byterules.bootstrap.AuditEvent;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsyncStderrAuditSinkTest {

    @Test
    void validatesConstructorArgumentsAndLifecycleIsIdempotent() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(out);

        assertThrows(IllegalArgumentException.class, () -> new AsyncStderrAuditSink(0, ps));
        assertThrows(IllegalArgumentException.class, () -> new AsyncStderrAuditSink(-4, ps));
        assertThrows(IllegalArgumentException.class, () -> new AsyncStderrAuditSink(8, null));

        AsyncStderrAuditSink sink = new AsyncStderrAuditSink(8, ps);
        assertFalse(sink.isRunning());
        sink.stop();
        sink.audit("ignored-while-stopped");
        sink.start();
        sink.start();
        assertTrue(sink.isRunning());
        sink.close();
        sink.close();
        assertFalse(sink.isRunning());
        assertEquals(0L, sink.getWrittenCount());
        assertEquals(0L, sink.getDroppedCount());
        assertEquals(0L, sink.getErrorCount());
    }

    @Test
    void formatsAndDeliversEventsAndStringsAndDrainsOnStop() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(out, false, "UTF-8");
        AsyncStderrAuditSink sink = new AsyncStderrAuditSink(64, ps);
        sink.start();

        AuditEvent event = new AuditEvent(
                Instant.parse("2026-12-31T12:00:00Z"),
                "core-bundle",
                "audit-rule",
                "AUDIT",
                "com.example.Service#call()",
                "alice",
                "called");
        sink.audit((String) null);
        sink.audit((AuditEvent) null);
        sink.audit("raw-message");
        sink.audit(event);
        sink.close();

        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(text.contains("raw-message"));
        assertTrue(text.contains(event.format()));
        assertEquals(2L, sink.getWrittenCount());
        assertEquals(0L, sink.getDroppedCount());
        assertEquals(0L, sink.getErrorCount());
    }

    @Test
    void dropsWithoutBlockingWhenQueueFullAndEmitsSummaryWarningOnDrain() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CountDownLatch firstWriteEntered = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        OutputStream gatedStream = new OutputStream() {
            private volatile boolean firstBlocked = true;

            @Override
            public void write(int b) throws IOException {
                write(new byte[]{(byte) b}, 0, 1);
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                if (firstBlocked) {
                    firstBlocked = false;
                    firstWriteEntered.countDown();
                    try {
                        releaseWrite.await(5L, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                out.write(b, off, len);
            }
        };

        PrintStream ps = new PrintStream(gatedStream, false, "UTF-8");
        AsyncStderrAuditSink sink = new AsyncStderrAuditSink(2, ps);
        sink.start();

        sink.audit("blocker");
        assertTrue(firstWriteEntered.await(2L, TimeUnit.SECONDS));

        // Writer thread is blocked in the first write; queue capacity is 2 so later calls must drop immediately.
        sink.audit("queued-1");
        sink.audit("queued-2");
        sink.audit("dropped-1");
        sink.audit("dropped-2");
        sink.audit("dropped-3");

        assertEquals(3L, sink.getDroppedCount());
        releaseWrite.countDown();
        sink.stop();

        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(text.contains("blocker"));
        assertTrue(text.contains("queued-1"));
        assertTrue(text.contains("queued-2"));
        assertTrue(text.contains("[ByteRules][WARN] AsyncStderrAuditSink dropped 3 audit event(s) due to full queue"));
        assertEquals(3L, sink.getWrittenCount());
        assertEquals(3L, sink.getDroppedCount());
        assertEquals(0L, sink.getErrorCount());
    }

    @Test
    void isolatesRuntimeExceptionsAndCountsErrorsWithoutStoppingWriterThread() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream flakyStream = new PrintStream(out, false, "UTF-8") {
            private boolean throwOnce = true;

            @Override
            public void print(String s) {
                if (throwOnce) {
                    throwOnce = false;
                    throw new IllegalStateException("simulated write failure");
                }
                super.print(s);
            }
        };

        AsyncStderrAuditSink sink = new AsyncStderrAuditSink(16, flakyStream);
        sink.start();
        sink.audit("first-fails");

        long deadline = System.currentTimeMillis() + 2000L;
        while (System.currentTimeMillis() < deadline && sink.getErrorCount() == 0L) {
            Thread.sleep(15L);
        }
        assertEquals(1L, sink.getErrorCount());
        assertTrue(sink.isRunning());

        sink.audit("second-succeeds");
        sink.stop();

        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(text.contains("second-succeeds"));
        assertEquals(1L, sink.getWrittenCount());
        assertEquals(1L, sink.getErrorCount());
    }
}
