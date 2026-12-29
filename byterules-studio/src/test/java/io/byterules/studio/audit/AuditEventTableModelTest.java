package io.byterules.studio.audit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.event.TableModelEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditEventTableModelTest {

    @Test
    void enforcesBoundedFifoEvictionPauseBufferingAndClear() {
        AuditEventTableModel model = new AuditEventTableModel(3);
        model.appendBatch(Arrays.asList(
                event(1L, "AUDIT", "appA", "r1", "msg1"),
                event(2L, "BLOCK", "appA", "r2", "msg2"),
                event(3L, "INJECT", "appB", "r3", "msg3"),
                event(4L, "AUDIT", "appB", "r4", "msg4"),
                event(5L, "BLOCK", "appC", "r5", "msg5")
        ));

        assertEquals(3, model.getTotalRetainedCount());
        assertEquals(3, model.getRowCount());
        assertEquals(3L, model.getEventAt(0).getSequence());
        assertEquals(5L, model.getEventAt(2).getSequence());

        model.setPaused(true);
        assertTrue(model.isPaused());
        model.appendBatch(Collections.singletonList(event(6L, "AUDIT", "appD", "r6", "msg6")));
        assertEquals(1, model.getPausedBufferedCount());
        assertEquals(3, model.getRowCount());

        model.setPaused(false);
        assertFalse(model.isPaused());
        assertEquals(0, model.getPausedBufferedCount());
        assertEquals(3, model.getRowCount());
        assertEquals(4L, model.getEventAt(0).getSequence());
        assertEquals(6L, model.getEventAt(2).getSequence());
        assertTrue(model.getKnownAppLabels().contains("appD (100)"));

        model.clear();
        assertEquals(0, model.getRowCount());
        assertEquals(0, model.getTotalRetainedCount());
        assertTrue(model.getKnownAppLabels().isEmpty());
    }

    @Test
    void exportsCsvWithRfc4180EscapingAndJsonl(@TempDir Path tempDir) throws Exception {
        ReceivedAuditEvent special = new ReceivedAuditEvent(
                10L,
                1,
                Long.valueOf(55L),
                "web-app",
                "2026-12-19T20:00:00Z",
                "b1",
                "r1",
                "b1:r1",
                "BLOCK",
                "alice",
                "Foo.bar(String)",
                "Value with, comma, \"quotes\"\nand newline",
                true,
                "{}");

        List<ReceivedAuditEvent> events = Collections.singletonList(special);
        String csv = AuditEventExporter.formatCsv(events);
        assertTrue(csv.startsWith("sequence,timestamp,action,"));
        assertTrue(csv.contains("\"Value with, comma, \"\"quotes\"\"\nand newline\""));
        assertTrue(csv.contains(",true\n"));

        Path csvFile = tempDir.resolve("audit.csv");
        AuditEventExporter.exportCsv(events, csvFile);
        assertEquals(csv, new String(Files.readAllBytes(csvFile), StandardCharsets.UTF_8));

        Path jsonlFile = tempDir.resolve("audit.jsonl");
        AuditEventExporter.exportJsonl(events, jsonlFile);
        String jsonl = new String(Files.readAllBytes(jsonlFile), StandardCharsets.UTF_8);
        assertTrue(jsonl.endsWith("\n"));
        ReceivedAuditEvent reparsed = new AuditEventJsonParser().parse(jsonl.trim(), 1L);
        assertEquals("BLOCK", reparsed.getAction());
        assertTrue(reparsed.isTruncated());
    }

    @Test
    void firesIncrementalDeleteAndInsertEventsOnRingBufferEviction() {
        AuditEventTableModel model = new AuditEventTableModel(3);
        model.appendBatch(Arrays.asList(
                event(1L, "AUDIT", "appA", "r1", "m1"),
                event(2L, "BLOCK", "appA", "r2", "m2"),
                event(3L, "AUDIT", "appB", "r3", "m3")
        ));

        List<TableModelEvent> events = new ArrayList<>();
        model.addTableModelListener(events::add);

        // Single eviction + single insert
        model.appendBatch(Collections.singletonList(event(4L, "AUDIT", "appB", "r4", "m4")));
        assertEquals(2, events.size());
        assertEquals(TableModelEvent.DELETE, events.get(0).getType());
        assertEquals(0, events.get(0).getFirstRow());
        assertEquals(0, events.get(0).getLastRow());
        assertEquals(TableModelEvent.INSERT, events.get(1).getType());
        assertEquals(2, events.get(1).getFirstRow());
        assertEquals(2, events.get(1).getLastRow());
        assertEquals(2L, model.getEventAt(0).getSequence());
        assertEquals(4L, model.getEventAt(2).getSequence());

        // Batch larger than capacity
        events.clear();
        model.appendBatch(Arrays.asList(
                event(5L, "AUDIT", "appC", "r5", "m5"),
                event(6L, "AUDIT", "appC", "r6", "m6"),
                event(7L, "AUDIT", "appC", "r7", "m7"),
                event(8L, "AUDIT", "appC", "r8", "m8")
        ));
        assertEquals(2, events.size());
        assertEquals(TableModelEvent.DELETE, events.get(0).getType());
        assertEquals(0, events.get(0).getFirstRow());
        assertEquals(2, events.get(0).getLastRow());
        assertEquals(TableModelEvent.INSERT, events.get(1).getType());
        assertEquals(0, events.get(1).getFirstRow());
        assertEquals(2, events.get(1).getLastRow());
        assertEquals(6L, model.getEventAt(0).getSequence());
        assertEquals(8L, model.getEventAt(2).getSequence());

        // Filtered eviction: evicted row does not match filter, only insert fires
        model.setFilter(new AuditEventFilter("BLOCK", null, null));
        events.clear();
        model.appendBatch(Collections.singletonList(event(9L, "BLOCK", "appD", "r9", "m9")));
        assertEquals(1, events.size());
        assertEquals(TableModelEvent.INSERT, events.get(0).getType());
        assertEquals(0, events.get(0).getFirstRow());
        assertEquals(0, events.get(0).getLastRow());
    }

    private static ReceivedAuditEvent event(long seq, String action, String app, String ruleId, String msg) {
        return new ReceivedAuditEvent(
                seq,
                1,
                Long.valueOf(100L),
                app,
                "2026-12-19T20:00:00Z",
                "bundle",
                ruleId,
                "bundle:" + ruleId,
                action,
                "alice",
                "Sig.method()",
                msg,
                false,
                "{}");
    }
}
