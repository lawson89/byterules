package io.byterules.studio.audit;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Exports received audit events to RFC 4180 CSV or JSON Lines (JSONL).
 */
public final class AuditEventExporter {

    private static final String CSV_HEADER =
            "sequence,timestamp,action,appName,pid,bundleId,ruleId,qualifiedRuleId,user,signature,message,truncated";

    private AuditEventExporter() {
    }

    /**
     * Writes {@code events} as UTF-8 RFC 4180 CSV to {@code outputFile}.
     *
     * @param events events to export
     * @param outputFile destination file path
     * @throws IOException if writing fails
     */
    public static void exportCsv(List<ReceivedAuditEvent> events, Path outputFile) throws IOException {
        Objects.requireNonNull(events, "events must not be null");
        Objects.requireNonNull(outputFile, "outputFile must not be null");
        try (BufferedWriter writer = Files.newBufferedWriter(outputFile, StandardCharsets.UTF_8)) {
            writer.write(formatCsv(events));
        }
    }

    /**
     * Formats {@code events} as RFC 4180 CSV with a header row.
     *
     * @param events events to format
     * @return the formatted CSV string
     */
    public static String formatCsv(List<ReceivedAuditEvent> events) {
        Objects.requireNonNull(events, "events must not be null");
        StringBuilder sb = new StringBuilder(256);
        sb.append(CSV_HEADER).append('\n');
        for (ReceivedAuditEvent event : events) {
            if (event == null) {
                continue;
            }
            sb.append(event.getSequence()).append(',');
            appendCsvField(sb, event.getTimestamp());
            sb.append(',');
            appendCsvField(sb, event.getAction());
            sb.append(',');
            appendCsvField(sb, event.getAppName());
            sb.append(',');
            if (event.getPid() != null) {
                sb.append(event.getPid().longValue());
            }
            sb.append(',');
            appendCsvField(sb, event.getBundleId());
            sb.append(',');
            appendCsvField(sb, event.getRuleId());
            sb.append(',');
            appendCsvField(sb, event.getQualifiedRuleId());
            sb.append(',');
            appendCsvField(sb, event.getUser());
            sb.append(',');
            appendCsvField(sb, event.getSignature());
            sb.append(',');
            appendCsvField(sb, event.getMessage());
            sb.append(',');
            sb.append(event.isTruncated());
            sb.append('\n');
        }
        return sb.toString();
    }

    /**
     * Writes {@code events} as UTF-8 JSON Lines (JSONL) to {@code outputFile}.
     *
     * @param events events to export
     * @param outputFile destination file path
     * @throws IOException if writing fails
     */
    public static void exportJsonl(List<ReceivedAuditEvent> events, Path outputFile) throws IOException {
        Objects.requireNonNull(events, "events must not be null");
        Objects.requireNonNull(outputFile, "outputFile must not be null");
        try (BufferedWriter writer = Files.newBufferedWriter(outputFile, StandardCharsets.UTF_8)) {
            writer.write(formatJsonl(events));
        }
    }

    /**
     * Formats {@code events} as newline-delimited compact JSON objects.
     *
     * @param events events to format
     * @return the formatted JSONL string
     */
    public static String formatJsonl(List<ReceivedAuditEvent> events) {
        Objects.requireNonNull(events, "events must not be null");
        StringBuilder sb = new StringBuilder(256);
        for (ReceivedAuditEvent event : events) {
            if (event == null) {
                continue;
            }
            sb.append(AuditEventJsonParser.toCompactJsonLine(event)).append('\n');
        }
        return sb.toString();
    }

    private static void appendCsvField(StringBuilder sb, String value) {
        if (value == null) {
            return;
        }
        boolean needsQuoting = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == ',' || ch == '"' || ch == '\r' || ch == '\n') {
                needsQuoting = true;
                break;
            }
        }
        if (!needsQuoting) {
            sb.append(value);
            return;
        }
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"') {
                sb.append('"').append('"');
            } else {
                sb.append(ch);
            }
        }
        sb.append('"');
    }
}
