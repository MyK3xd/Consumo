package com.consumo.service;

import com.consumo.storage.AppPreferencesStore;
import com.consumo.storage.StorageConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Service-layer facade for application behavior preferences persisted in {@code settings.properties}.
 */
public final class AppSettingsService {

    private final AppPreferencesStore preferencesStore;
    private final Path defaultPdfStatementsDirectory;

    public AppSettingsService(AppPreferencesStore preferencesStore) {
        this(preferencesStore, StorageConfig.defaultPdfStatementsDirectory());
    }

    public AppSettingsService(AppPreferencesStore preferencesStore, Path defaultPdfStatementsDirectory) {
        this.preferencesStore = Objects.requireNonNull(preferencesStore, "AppPreferencesStore must not be null.");
        this.defaultPdfStatementsDirectory = Objects.requireNonNull(
                defaultPdfStatementsDirectory,
                "Default PDF statements directory must not be null."
        ).toAbsolutePath().normalize();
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
     * Returns the configured default electricity service provider name (defaults to "Meralco").
     */
    public String getDefaultElectricityProviderName() {
        return preferencesStore.getElectricityProviderName();
    }

    /**
     * Persists a new default electricity service provider name without modifying previously finalized bills.
     */
    public void setDefaultElectricityProviderName(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            throw new ValidationException("Electricity service provider name cannot be blank.");
        }
        preferencesStore.setElectricityProviderName(providerName.trim());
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

    /**
     * Returns remembered custom electricity provider bill item descriptions when the shared
     * remember preference is enabled, or an empty list when disabled.
     */
    public List<String> getRememberedElectricityProviderItemDescriptions() {
        if (!isRememberCustomProviderItemsEnabled()) {
            return List.of();
        }
        return preferencesStore.loadRememberedElectricityProviderItemDescriptions();
    }

    /**
     * Remembers custom electricity provider bill item descriptions if the preference is enabled.
     */
    public void rememberElectricityProviderItemDescriptions(Collection<String> descriptions) {
        if (!isRememberCustomProviderItemsEnabled() || descriptions == null || descriptions.isEmpty()) {
            return;
        }
        preferencesStore.addRememberedElectricityProviderItemDescriptions(descriptions);
    }

    /**
     * Returns the default PDF statements folder ({@code %USERPROFILE%\Documents\Consumo\Statements}).
     */
    public Path getDefaultPdfStatementsDirectory() {
        return defaultPdfStatementsDirectory;
    }

    /**
     * Returns the currently configured PDF statements folder (custom if set, otherwise default).
     */
    public Path getPdfStatementsDirectory() {
        return preferencesStore.loadCustomPdfStatementsDirectory().orElse(defaultPdfStatementsDirectory);
    }

    /**
     * Returns {@code true} if the user has selected a custom PDF statements save folder.
     */
    public boolean isUsingCustomPdfStatementsDirectory() {
        return preferencesStore.loadCustomPdfStatementsDirectory().isPresent();
    }

    /**
     * Persists a custom PDF statements destination directory without moving or deleting
     * any existing PDF files.
     */
    public void setPdfStatementsDirectory(Path directory) {
        if (directory == null) {
            throw new ValidationException("Please choose a valid folder for PDF statements.");
        }
        Path normalized = directory.toAbsolutePath().normalize();
        if (!Files.exists(normalized) || !Files.isDirectory(normalized)) {
            throw new ValidationException("Selected destination does not exist or is not a folder: " + normalized);
        }
        if (!Files.isWritable(normalized)) {
            throw new ValidationException("Selected folder is not writable: " + normalized);
        }
        preferencesStore.saveCustomPdfStatementsDirectory(normalized);
    }

    /**
     * Resets the PDF statements save destination to the default folder without moving or
     * deleting any previously exported PDF files.
     */
    public void resetPdfStatementsDirectoryToDefault() {
        preferencesStore.clearCustomPdfStatementsDirectory();
    }
}
