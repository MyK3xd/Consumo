package com.consumo.storage;

import com.consumo.model.ProviderElectricityBill;
import com.consumo.model.ProviderWaterBill;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/**
 * Persists lightweight UI and billing preferences in a portable UTF-8 {@code settings.properties}
 * file alongside Consumo's data folder.
 */
public final class AppPreferencesStore {

    private static final String KEY_THEME = "theme";
    private static final String KEY_AUTO_FILL_PREV_READINGS = "water.auto_fill_previous_readings";
    private static final String KEY_WATER_PROVIDER_NAME = "water.provider_name";
    private static final String KEY_ELECTRICITY_PROVIDER_NAME = "electricity.provider_name";
    private static final String KEY_REMEMBER_CUSTOM_PROVIDER_ITEMS = "water.remember_custom_provider_items";
    private static final String KEY_REMEMBERED_PROVIDER_ITEM_DESCRIPTIONS = "water.remembered_provider_item_descriptions";
    private static final String KEY_ELECTRICITY_REMEMBERED_PROVIDER_ITEM_DESCRIPTIONS = "electricity.remembered_provider_item_descriptions";
    private static final String KEY_PDF_STATEMENTS_DIR = "printing.pdf_statements_dir";

    private final Path settingsFile;

    public AppPreferencesStore(StorageConfig config) {
        this(Objects.requireNonNull(config, "StorageConfig must not be null.").getSettingsFile());
    }

    public AppPreferencesStore(Path settingsFile) {
        this.settingsFile = Objects.requireNonNull(settingsFile, "Settings file path must not be null.");
    }

    /**
     * Loads the saved theme ID, returning empty if no preference file exists or cannot be read.
     */
    public synchronized Optional<String> loadThemeId() {
        Properties props = loadPropertiesSafely();
        String value = props.getProperty(KEY_THEME);
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.trim());
    }

    /**
     * Atomically saves the active theme ID while preserving any other stored keys.
     */
    public synchronized void saveThemeId(String themeId) {
        if (themeId == null || themeId.isBlank()) {
            return;
        }
        saveProperty(KEY_THEME, themeId.trim());
    }

    /**
     * Returns whether automatic carry-forward of previous water meter readings and reading date is enabled.
     * Defaults to {@code false} (OFF) for new and existing installations when not explicitly saved.
     */
    public synchronized boolean isAutoFillPreviousReadingsEnabled() {
        Properties props = loadPropertiesSafely();
        String value = props.getProperty(KEY_AUTO_FILL_PREV_READINGS);
        return value != null && Boolean.parseBoolean(value.trim());
    }

    /**
     * Atomically saves the automatic previous-reading (and date) carry-forward preference.
     */
    public synchronized void setAutoFillPreviousReadingsEnabled(boolean enabled) {
        saveProperty(KEY_AUTO_FILL_PREV_READINGS, Boolean.toString(enabled));
    }

    /**
     * Returns the configured water service provider name, defaulting to {@code "Laguna Water"}.
     */
    public synchronized String getWaterProviderName() {
        Properties props = loadPropertiesSafely();
        String value = props.getProperty(KEY_WATER_PROVIDER_NAME);
        if (value == null || value.isBlank()) {
            return ProviderWaterBill.DEFAULT_PROVIDER_NAME;
        }
        return value.trim();
    }

    /**
     * Atomically saves the default water service provider name.
     */
    public synchronized void setWaterProviderName(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            throw new IllegalArgumentException("Water service provider name must not be blank.");
        }
        saveProperty(KEY_WATER_PROVIDER_NAME, providerName.trim());
    }

    /**
     * Returns the configured electricity service provider name, defaulting to {@code "Meralco"}.
     */
    public synchronized String getElectricityProviderName() {
        Properties props = loadPropertiesSafely();
        String value = props.getProperty(KEY_ELECTRICITY_PROVIDER_NAME);
        if (value == null || value.isBlank()) {
            return ProviderElectricityBill.DEFAULT_PROVIDER_NAME;
        }
        return value.trim();
    }

    /**
     * Atomically saves the default electricity service provider name.
     */
    public synchronized void setElectricityProviderName(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            throw new IllegalArgumentException("Electricity service provider name must not be blank.");
        }
        saveProperty(KEY_ELECTRICITY_PROVIDER_NAME, providerName.trim());
    }

    /**
     * Returns whether custom provider bill item descriptions should be remembered for reuse.
     * Defaults to {@code true} (ON) when not explicitly saved.
     */
    public synchronized boolean isRememberCustomProviderItemsEnabled() {
        Properties props = loadPropertiesSafely();
        String value = props.getProperty(KEY_REMEMBER_CUSTOM_PROVIDER_ITEMS);
        if (value == null || value.isBlank()) {
            return true;
        }
        return Boolean.parseBoolean(value.trim());
    }

    /**
     * Atomically saves the "Remember Custom Provider Bill Items" preference.
     */
    public synchronized void setRememberCustomProviderItemsEnabled(boolean enabled) {
        saveProperty(KEY_REMEMBER_CUSTOM_PROVIDER_ITEMS, Boolean.toString(enabled));
    }

    /**
     * Loads the persisted list of remembered custom provider bill item descriptions (descriptions only, never amounts).
     */
    public synchronized List<String> loadRememberedProviderItemDescriptions() {
        Properties props = loadPropertiesSafely();
        String raw = props.getProperty(KEY_REMEMBERED_PROVIDER_ITEM_DESCRIPTIONS);
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<List<String>> parsed = CsvCodec.parseDocument(raw);
            if (parsed.isEmpty()) {
                return List.of();
            }
            List<String> result = new ArrayList<>();
            for (String item : parsed.get(0)) {
                if (item != null && !item.isBlank()) {
                    result.add(item.trim());
                }
            }
            return List.copyOf(result);
        } catch (StorageException ex) {
            return List.of();
        }
    }

    /**
     * Merges and atomically saves unique custom provider bill item descriptions (case-insensitive dedup).
     */
    public synchronized void addRememberedProviderItemDescriptions(Collection<String> descriptions) {
        if (descriptions == null || descriptions.isEmpty()) {
            return;
        }
        Map<String, String> merged = new LinkedHashMap<>();
        for (String existing : loadRememberedProviderItemDescriptions()) {
            merged.put(existing.toLowerCase(Locale.ROOT), existing);
        }
        boolean changed = false;
        for (String candidate : descriptions) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            String trimmed = candidate.trim();
            String key = trimmed.toLowerCase(Locale.ROOT);
            String previous = merged.put(key, trimmed);
            if (!trimmed.equals(previous)) {
                changed = true;
            }
        }
        if (!changed) {
            return;
        }
        String encoded = CsvCodec.formatRow(new ArrayList<>(merged.values()));
        saveProperty(KEY_REMEMBERED_PROVIDER_ITEM_DESCRIPTIONS, encoded);
    }

    /**
     * Loads remembered custom electricity provider bill item descriptions (descriptions only, never amounts).
     */
    public synchronized List<String> loadRememberedElectricityProviderItemDescriptions() {
        return loadCsvStringListProperty(KEY_ELECTRICITY_REMEMBERED_PROVIDER_ITEM_DESCRIPTIONS);
    }

    /**
     * Merges and atomically saves unique custom electricity provider bill item descriptions.
     */
    public synchronized void addRememberedElectricityProviderItemDescriptions(Collection<String> descriptions) {
        addCsvStringListProperty(KEY_ELECTRICITY_REMEMBERED_PROVIDER_ITEM_DESCRIPTIONS, descriptions);
    }

    private List<String> loadCsvStringListProperty(String key) {
        Properties props = loadPropertiesSafely();
        String raw = props.getProperty(key);
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<List<String>> parsed = CsvCodec.parseDocument(raw);
            if (parsed.isEmpty()) {
                return List.of();
            }
            List<String> result = new ArrayList<>();
            for (String item : parsed.get(0)) {
                if (item != null && !item.isBlank()) {
                    result.add(item.trim());
                }
            }
            return List.copyOf(result);
        } catch (StorageException ex) {
            return List.of();
        }
    }

    private void addCsvStringListProperty(String key, Collection<String> descriptions) {
        if (descriptions == null || descriptions.isEmpty()) {
            return;
        }
        Map<String, String> merged = new LinkedHashMap<>();
        for (String existing : loadCsvStringListProperty(key)) {
            merged.put(existing.toLowerCase(Locale.ROOT), existing);
        }
        boolean changed = false;
        for (String candidate : descriptions) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            String trimmed = candidate.trim();
            String lower = trimmed.toLowerCase(Locale.ROOT);
            String previous = merged.put(lower, trimmed);
            if (!trimmed.equals(previous)) {
                changed = true;
            }
        }
        if (!changed) {
            return;
        }
        String encoded = CsvCodec.formatRow(new ArrayList<>(merged.values()));
        saveProperty(key, encoded);
    }

    /**
     * Loads the user-selected PDF statements save directory, or empty when using the default destination.
     */
    public synchronized Optional<Path> loadCustomPdfStatementsDirectory() {
        Properties props = loadPropertiesSafely();
        String raw = props.getProperty(KEY_PDF_STATEMENTS_DIR);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Path.of(raw.trim()).toAbsolutePath().normalize());
        } catch (InvalidPathException ex) {
            return Optional.empty();
        }
    }

    /**
     * Atomically persists a custom PDF statements destination directory.
     */
    public synchronized void saveCustomPdfStatementsDirectory(Path directory) {
        Objects.requireNonNull(directory, "PDF statements directory must not be null.");
        saveProperty(KEY_PDF_STATEMENTS_DIR, directory.toAbsolutePath().normalize().toString());
    }

    /**
     * Removes any saved custom PDF statements destination so Consumo reverts to the default folder.
     */
    public synchronized void clearCustomPdfStatementsDirectory() {
        removeProperty(KEY_PDF_STATEMENTS_DIR);
    }

    /**
     * Validates that a properties file (if present) is readable UTF-8 properties text.
     */
    public static void validateSettingsFileIfPresent(Path file) {
        if (file == null || !Files.exists(file)) {
            return;
        }
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new StorageException("Settings file is not readable: " + file);
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            Properties props = new Properties();
            props.load(new StringReader(raw));
        } catch (IOException | IllegalArgumentException ex) {
            throw new StorageException("Settings file is corrupted or unreadable: " + file, ex);
        }
    }

    private void saveProperty(String key, String value) {
        Properties props = loadPropertiesSafely();
        props.setProperty(key, value);
        writeProperties(props);
    }

    private void removeProperty(String key) {
        Properties props = loadPropertiesSafely();
        if (props.remove(key) == null && !Files.exists(settingsFile)) {
            return;
        }
        writeProperties(props);
    }

    private void writeProperties(Properties props) {
        StringWriter writer = new StringWriter();
        try {
            props.store(writer, "Consumo UI & Billing Preferences");
        } catch (IOException ex) {
            throw new StorageException("Failed to serialize preferences.", ex);
        }
        CsvFileSupport.writeAtomically(settingsFile, writer.toString());
    }

    private Properties loadPropertiesSafely() {
        Properties props = new Properties();
        if (!Files.exists(settingsFile) || !Files.isRegularFile(settingsFile)) {
            return props;
        }
        try {
            String raw = Files.readString(settingsFile, StandardCharsets.UTF_8);
            props.load(new StringReader(raw));
        } catch (IOException | IllegalArgumentException ignored) {
            // Gracefully fall back to defaults if the preferences file is unreadable or malformed.
        }
        return props;
    }
}
