package com.consumo.navigation;

/**
 * Ordered list of top-level navigation destinations in Consumo.
 */
public enum NavDestination {
    OVERVIEW("Overview", "Household utility billing workspace summary"),
    TENANTS("Consumers", "Manage household tenants and unit assignments"),
    BILL_GENERATION("Bill Generation", "Prepare and review shared water billing periods"),
    PAYMENTS("Payments", "Record and track tenant utility payments"),
    BILLING_HISTORY("Billing History", "Review archived billing periods and past statements"),
    SETTINGS("Settings", "Customize application appearance and preferences");

    private final String label;
    private final String subtitle;

    NavDestination(String label, String subtitle) {
        this.label = label;
        this.subtitle = subtitle;
    }

    public String getLabel() {
        return label;
    }

    public String getSubtitle() {
        return subtitle;
    }
}
