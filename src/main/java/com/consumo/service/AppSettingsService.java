package com.consumo.service;

import com.consumo.storage.AppPreferencesStore;

import java.util.Objects;

/**
 * Service-layer facade for application behavior preferences persisted in {@code settings.properties}.
 */
public final class AppSettingsService {

    private final AppPreferencesStore preferencesStore;

    public AppSettingsService(AppPreferencesStore preferencesStore) {
        this.preferencesStore = Objects.requireNonNull(preferencesStore, "AppPreferencesStore must not be null.");
    }

    /**
     * Returns whether previous water meter readings should be automatically populated
     * from the latest finalized billing cycle. Defaults to {@code false} (OFF).
     */
    public boolean isAutoFillPreviousReadingsEnabled() {
        return preferencesStore.isAutoFillPreviousReadingsEnabled();
    }

    /**
     * Persists the automatic previous-reading carry-forward toggle without altering any historical records.
     */
    public void setAutoFillPreviousReadingsEnabled(boolean enabled) {
        preferencesStore.setAutoFillPreviousReadingsEnabled(enabled);
    }
}
