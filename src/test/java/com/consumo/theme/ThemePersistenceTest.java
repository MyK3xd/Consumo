package com.consumo.theme;

import com.consumo.storage.AppPreferencesStore;
import com.consumo.storage.StorageConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThemePersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    void remembersSelectedThemeAcrossRestartsAndFallsBackCleanlyOnUnknownValue() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppPreferencesStore store = new AppPreferencesStore(config);

        // First run defaults to Classic Blue
        ThemeManager firstRun = new ThemeManager(store);
        assertEquals(ThemeManager.CLASSIC_BLUE, firstRun.getActiveTheme());

        // Switch to Dark Mode -> persisted to settings.properties
        firstRun.setTheme(ThemeManager.DARK_MODE);
        assertTrue(Files.isRegularFile(config.getSettingsFile()));

        // Simulate restart -> restores Dark Mode
        ThemeManager secondRun = new ThemeManager(new AppPreferencesStore(config));
        assertEquals(ThemeManager.DARK_MODE, secondRun.getActiveTheme());

        // Switch to Slate & Amber -> persisted and restored on next restart
        secondRun.setTheme(ThemeManager.SLATE_AMBER);
        ThemeManager thirdRun = new ThemeManager(new AppPreferencesStore(config));
        assertEquals(ThemeManager.SLATE_AMBER, thirdRun.getActiveTheme());

        // Unknown/corrupted theme ID gracefully falls back to Classic Blue
        Files.writeString(config.getSettingsFile(), "theme=nonexistent-theme\n", StandardCharsets.UTF_8);
        ThemeManager fallbackRun = new ThemeManager(new AppPreferencesStore(config));
        assertEquals(ThemeManager.CLASSIC_BLUE, fallbackRun.getActiveTheme());
    }
}
