package com.consumo.theme;

import com.consumo.storage.AppPreferencesStore;
import com.consumo.storage.StorageException;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Scene;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;

import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Centralized theme manager responsible for registering available themes,
 * tracking the active appearance, and applying CSS stylesheets to the JavaFX Scene.
 */
public final class ThemeManager {

    private static final String BASE_STYLESHEET = "/com/consumo/css/base.css";

    public static final AppTheme CLASSIC_BLUE = new AppTheme(
            "classic-blue",
            "Classic Blue",
            "Clean white surfaces paired with calm blue accents.",
            AppTheme.Mode.LIGHT,
            "/com/consumo/css/themes/classic-blue.css",
            List.of("#FFFFFF", "#DCEEFF", "#2878B8")
    );

    public static final AppTheme SLATE_AMBER = new AppTheme(
            "slate-amber",
            "Slate & Amber",
            "Off-white workspace with a slate navigation rail and warm amber highlights.",
            AppTheme.Mode.LIGHT,
            "/com/consumo/css/themes/slate-amber.css",
            List.of("#F8FAFC", "#263445", "#E5A343")
    );

    public static final AppTheme DARK_MODE = new AppTheme(
            "dark-mode",
            "Dark Mode",
            "Low-glare dark surfaces with soft blue accents for extended viewing.",
            AppTheme.Mode.DARK,
            "/com/consumo/css/themes/dark-mode.css",
            List.of("#171B22", "#293341", "#5B9BD5")
    );

    private final List<AppTheme> availableThemes = new ArrayList<>();
    private final ObjectProperty<AppTheme> activeTheme = new SimpleObjectProperty<>(CLASSIC_BLUE);
    private final AppPreferencesStore preferencesStore;

    private Scene attachedScene;
    private String currentThemeStylesheetUrl;

    public ThemeManager() {
        this(null);
    }

    public ThemeManager(AppPreferencesStore preferencesStore) {
        this.preferencesStore = preferencesStore;
        availableThemes.add(CLASSIC_BLUE);
        availableThemes.add(SLATE_AMBER);
        availableThemes.add(DARK_MODE);

        if (preferencesStore != null) {
            preferencesStore.loadThemeId()
                    .flatMap(this::findThemeById)
                    .ifPresent(activeTheme::set);
        }

        activeTheme.addListener((obs, previous, next) -> {
            if (next != null) {
                applyThemeToScene(next);
                persistThemeSafely(next);
            }
        });
    }

    /**
     * Attaches the manager to a JavaFX Scene, loading the base stylesheet
     * and the currently active theme stylesheet.
     */
    public void attachScene(Scene scene) {
        this.attachedScene = Objects.requireNonNull(scene, "scene must not be null");
        String baseUrl = resolveStylesheet(BASE_STYLESHEET);
        if (!scene.getStylesheets().contains(baseUrl)) {
            scene.getStylesheets().add(baseUrl);
        }
        applyThemeToScene(activeTheme.get());
    }

    /**
     * Registers an additional theme so the appearance system can be extended later.
     */
    public void registerTheme(AppTheme theme) {
        Objects.requireNonNull(theme, "theme must not be null");
        if (!availableThemes.contains(theme)) {
            availableThemes.add(theme);
        }
    }

    public List<AppTheme> getAvailableThemes() {
        return Collections.unmodifiableList(availableThemes);
    }

    public Optional<AppTheme> findThemeById(String themeId) {
        if (themeId == null || themeId.isBlank()) {
            return Optional.empty();
        }
        String normalized = themeId.trim();
        return availableThemes.stream()
                .filter(theme -> theme.getId().equalsIgnoreCase(normalized))
                .findFirst();
    }

    public List<AppTheme> getThemesByMode(AppTheme.Mode mode) {
        return availableThemes.stream()
                .filter(theme -> theme.getMode() == mode)
                .toList();
    }

    public AppTheme getActiveTheme() {
        return activeTheme.get();
    }

    public ReadOnlyObjectProperty<AppTheme> activeThemeProperty() {
        return activeTheme;
    }

    public void setTheme(AppTheme theme) {
        Objects.requireNonNull(theme, "theme must not be null");
        if (!availableThemes.contains(theme)) {
            throw new IllegalArgumentException("Unregistered theme: " + theme.getId());
        }
        activeTheme.set(theme);
    }

    /**
     * Applies the active theme tokens and base stylesheet to a JavaFX {@link Dialog}
     * so modals and confirmation alerts match Light and Dark themes.
     */
    public void applyToDialog(Dialog<?> dialog) {
        if (dialog == null) {
            return;
        }
        DialogPane pane = dialog.getDialogPane();
        String themeUrl = resolveStylesheet(activeTheme.get().getStylesheetPath());
        String baseUrl = resolveStylesheet(BASE_STYLESHEET);
        pane.getStylesheets().setAll(themeUrl, baseUrl);
        if (!pane.getStyleClass().contains("consumo-dialog")) {
            pane.getStyleClass().add("consumo-dialog");
        }
    }

    private void applyThemeToScene(AppTheme theme) {
        if (attachedScene == null) {
            return;
        }
        String nextUrl = resolveStylesheet(theme.getStylesheetPath());
        List<String> stylesheets = attachedScene.getStylesheets();

        if (currentThemeStylesheetUrl != null) {
            stylesheets.remove(currentThemeStylesheetUrl);
        }
        // Theme tokens load first so looked-up colors are available to base.css rules.
        stylesheets.add(0, nextUrl);
        currentThemeStylesheetUrl = nextUrl;
    }

    private void persistThemeSafely(AppTheme theme) {
        if (preferencesStore == null) {
            return;
        }
        try {
            preferencesStore.saveThemeId(theme.getId());
        } catch (StorageException ignored) {
            // Do not interrupt active UI theme switching if the preferences file cannot be written.
        }
    }

    private String resolveStylesheet(String resourcePath) {
        URL url = ThemeManager.class.getResource(resourcePath);
        if (url == null) {
            throw new IllegalStateException("Stylesheet resource not found: " + resourcePath);
        }
        return url.toExternalForm();
    }
}
