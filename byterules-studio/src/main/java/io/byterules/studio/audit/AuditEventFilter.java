package io.byterules.studio.audit;

import java.util.Locale;

/**
 * Immutable filter criteria for {@link AuditEventTableModel}.
 */
public final class AuditEventFilter {

    public static final String ACTION_ALL = "ALL";
    public static final String APP_ALL = "ALL";

    private final String actionFilter;
    private final String appFilter;
    private final String searchText;
    private final String normalizedSearch;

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
            this.searchText = "";
        } else {
            this.searchText = searchText;
        }
        this.normalizedSearch = this.searchText.trim().toLowerCase(Locale.ROOT);
    }

    public static AuditEventFilter empty() {
        return new AuditEventFilter(ACTION_ALL, APP_ALL, "");
    }

    public String getActionFilter() {
        return actionFilter;
    }

    public String getAppFilter() {
        return appFilter;
    }

    public String getSearchText() {
        return searchText;
    }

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
