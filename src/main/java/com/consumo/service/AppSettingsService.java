package com.consumo.service;

import com.consumo.storage.AppPreferencesStore;

import java.util.Collection;
import java.util.List;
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
     * Returns whether previous water meter readings and reading date should be automatically
     * populated from the latest finalized billing cycle. Defaults to {@code false} (OFF).
     */
    public boolean isAutoFillPreviousReadingsEnabled() {
        return preferencesStore.isAutoFillPreviousReadingsEnabled();
    }

    /**
     * Persists the automatic previous-reading (and date) carry-forward toggle without altering
     * any historical records.
     */
    public void setAutoFillPreviousReadingsEnabled(boolean enabled) {
        preferencesStore.setAutoFillPreviousReadingsEnabled(enabled);
    }

    /**
     * Returns the configured default water service provider name (defaults to "Laguna Water").
     */
    public String getDefaultWaterProviderName() {
        return preferencesStore.getWaterProviderName();
    }

    /**
     * Persists a new default water service provider name without modifying previously finalized bills.
     */
    public void setDefaultWaterProviderName(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            throw new ValidationException("Water service provider name cannot be blank.");
        }
        preferencesStore.setWaterProviderName(providerName.trim());
    }

    /**
     * Returns whether custom provider bill item descriptions should be remembered for reuse.
     * Defaults to {@code true} (ON).
     */
    public boolean isRememberCustomProviderItemsEnabled() {
        return preferencesStore.isRememberCustomProviderItemsEnabled();
    }

    /**
     * Persists the "Remember Custom Provider Bill Items" preference.
     * Disabling this preference stops offering remembered descriptions without deleting historical records.
     */
    public void setRememberCustomProviderItemsEnabled(boolean enabled) {
        preferencesStore.setRememberCustomProviderItemsEnabled(enabled);
    }

    /**
     * Returns remembered custom provider bill item descriptions when the preference is enabled,
     * or an empty list when disabled. Amounts are never remembered.
     */
    public List<String> getRememberedProviderItemDescriptions() {
        if (!isRememberCustomProviderItemsEnabled()) {
            return List.of();
        }
        return preferencesStore.loadRememberedProviderItemDescriptions();
    }

    /**
     * Remembers custom provider bill item descriptions if the preference is enabled.
     */
    public void rememberProviderItemDescriptions(Collection<String> descriptions) {
        if (!isRememberCustomProviderItemsEnabled() || descriptions == null || descriptions.isEmpty()) {
            return;
        }
        preferencesStore.addRememberedProviderItemDescriptions(descriptions);
    }
}
