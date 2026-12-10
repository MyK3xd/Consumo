package com.consumo.storage;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/**
 * Persists lightweight UI preferences (such as the active theme ID) in a portable
 * UTF-8 {@code settings.properties} file alongside Consumo's data folder.
 */
public final class AppPreferencesStore {

    private static final String KEY_THEME = "theme";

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
        Properties props = loadPropertiesSafely();
        props.setProperty(KEY_THEME, themeId.trim());

        StringWriter writer = new StringWriter();
        try {
            props.store(writer, "Consumo UI Preferences");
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
