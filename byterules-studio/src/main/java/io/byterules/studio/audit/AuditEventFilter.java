package io.byterules.studio.audit;

import java.util.Locale;

/**
 * Immutable filter criteria for {@link AuditEventTableModel}.
 */
public final class AuditEventFilter {

    /** Sentinel action filter value matching all actions. */
    public static final String ACTION_ALL = "ALL";

    /** Sentinel application filter value matching all emitting apps. */
    public static final String APP_ALL = "ALL";

    private final String actionFilter;
    private final String appFilter;
    private final String normalizedSearch;

    /**
     * Creates a filter matching the given action, app display label, and case-insensitive substring.
     *
     * @param actionFilter action to match, or blank/{@value #ACTION_ALL} for all actions
     * @param appFilter app display label to match, or blank/{@value #APP_ALL} for all apps
     * @param searchText optional case-insensitive substring matched across event fields
     */
    public AuditEventFilter(String actionFilter, String appFilter, String searchText) {
        if (actionFilter == null || actionFilter.trim().isEmpty()) {
            this.actionFilter = ACTION_ALL;
        } else {
            this.actionFilter = actionFilter.trim();
        }
        if (appFilter == null || appFilter.trim().isEmpty()) {
            this.appFilter = APP_ALL;
        } else {
            this.appFilter = appFilter.trim();
        }
        if (searchText == null) {
            this.normalizedSearch = "";
        } else {
            this.normalizedSearch = searchText.trim().toLowerCase(Locale.ROOT);
        }
    }

    /** Returns a pass-all filter matching every non-null event. */
    public static AuditEventFilter empty() {
        return new AuditEventFilter(ACTION_ALL, APP_ALL, "");
    }

    /**
     * Tests whether {@code event} satisfies all active filter criteria.
     *
     * @param event event to test (may be {@code null})
     * @return {@code true} if the event matches
     */
    public boolean matches(ReceivedAuditEvent event) {
        if (event == null) {
            return false;
        }
        if (!ACTION_ALL.equalsIgnoreCase(actionFilter)) {
            if (event.getAction() == null || !actionFilter.equalsIgnoreCase(event.getAction())) {
                return false;
            }
        }
        if (!APP_ALL.equals(appFilter)) {
            if (!appFilter.equals(event.getAppDisplayLabel())) {
                return false;
            }
        }
        if (!normalizedSearch.isEmpty()) {
            return containsNormalized(event.getQualifiedRuleId())
                    || containsNormalized(event.getBundleId())
                    || containsNormalized(event.getRuleId())
                    || containsNormalized(event.getUser())
                    || containsNormalized(event.getSignature())
                    || containsNormalized(event.getMessage())
                    || containsNormalized(event.getAppName())
                    || (event.getPid() != null && containsNormalized(String.valueOf(event.getPid())));
        }
        return true;
    }

    private boolean containsNormalized(String value) {
        if (value == null) {
            return false;
        }
        return value.toLowerCase(Locale.ROOT).contains(normalizedSearch);
    }
}
