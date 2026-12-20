package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Fan-out {@link AuditSink} that forwards audit events and messages to multiple ordered delegates,
 * isolating {@link RuntimeException} failures per delegate so a failing secondary sink never
 * suppresses other sinks or rule enforcement.
 */
public final class CompositeAuditSink implements AuditSink {

    private final List<AuditSink> sinks;

    public CompositeAuditSink(AuditSink... sinks) {
        this(toList(sinks));
    }

    public CompositeAuditSink(Collection<? extends AuditSink> sinks) {
        List<AuditSink> filtered = new ArrayList<>();
        if (sinks != null) {
            for (AuditSink sink : sinks) {
                if (sink != null) {
                    filtered.add(sink);
                }
            }
        }
        this.sinks = Collections.unmodifiableList(filtered);
    }

    private static Collection<? extends AuditSink> toList(AuditSink[] sinks) {
        if (sinks == null) {
            return Collections.emptyList();
        }
        return Arrays.asList(sinks);
    }

    public List<AuditSink> getSinks() {
        return sinks;
    }

    @Override
    public void audit(String message) {
        for (AuditSink sink : sinks) {
            try {
                sink.audit(message);
            } catch (RuntimeException ignored) {
                // Isolate delegate failures so other sinks and enforcement continue.
            }
        }
    }

    @Override
    public void audit(AuditEvent event) {
        if (event == null) {
            return;
        }
        for (AuditSink sink : sinks) {
            try {
                sink.audit(event);
            } catch (RuntimeException ignored) {
                // Isolate delegate failures so other sinks and enforcement continue.
            }
        }
    }
}
