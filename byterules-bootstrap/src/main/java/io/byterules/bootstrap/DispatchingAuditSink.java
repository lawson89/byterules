package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

final class DispatchingAuditSink implements AuditSink {

    static final DispatchingAuditSink INSTANCE = new DispatchingAuditSink();
    private static final AuditSink DEFAULT_SINK = System.err::println;

    private final CopyOnWriteArrayList<AuditSink> listeners = new CopyOnWriteArrayList<>();
    private volatile AuditSink primarySink = DEFAULT_SINK;

    private DispatchingAuditSink() {
    }

    void setPrimarySink(AuditSink sink) {
        if (sink == null) {
            primarySink = DEFAULT_SINK;
        } else {
            primarySink = sink;
        }
    }

    AuditSink getPrimarySink() {
        return primarySink;
    }

    boolean isDefaultPrimarySink() {
        return primarySink == DEFAULT_SINK;
    }

    void addListener(AuditSink sink) {
        if (sink != null) {
            listeners.addIfAbsent(sink);
        }
    }

    boolean removeListener(AuditSink sink) {
        if (sink == null) {
            return false;
        }
        return listeners.remove(sink);
    }

    List<AuditSink> getListeners() {
        return Collections.unmodifiableList(new ArrayList<>(listeners));
    }

    void clearListeners() {
        listeners.clear();
    }

    @Override
    public void audit(String message) {
        try {
            primarySink.audit(message);
        } catch (RuntimeException ex) {
            reportPrimaryFailure(ex, message);
        }
        for (AuditSink listener : listeners) {
            try {
                listener.audit(message);
            } catch (RuntimeException ignored) {
                // Secondary listener failures must not disrupt primary sink or rule enforcement.
            }
        }
    }

    @Override
    public void audit(AuditEvent event) {
        if (event == null) {
            return;
        }
        String action = event.getAction();
        if (RuleMetadata.ACTION_AUDIT.equals(action)) {
            RuntimeMetrics.recordAudited();
        } else if (RuleMetadata.ACTION_INJECT.equals(action)) {
            RuntimeMetrics.recordInjected();
        }
        try {
            primarySink.audit(event);
        } catch (RuntimeException ex) {
            reportPrimaryFailure(ex, event.format());
        }
        for (AuditSink listener : listeners) {
            try {
                listener.audit(event);
            } catch (RuntimeException ignored) {
                // Secondary listener failures must not disrupt primary sink or rule enforcement.
            }
        }
    }

    private static void reportPrimaryFailure(RuntimeException ex, String fallbackMessage) {
        try {
            System.err.println(
                    "[ByteRules] AuditSink failure (" + ex.getClass().getName() + "): "
                            + ex.getMessage() + " | event=" + fallbackMessage);
        } catch (RuntimeException ignored) {
            // Never let best-effort diagnostic logging escape into application code.
        }
    }
}
