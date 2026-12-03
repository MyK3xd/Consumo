package com.consumo.theme;

import java.util.List;
import java.util.Objects;

/**
 * Immutable descriptor for an application appearance theme.
 * Additional themes can be added by creating a CSS token stylesheet and
 * registering a new {@code AppTheme} instance in {@link ThemeManager}.
 */
public final class AppTheme {

    public enum Mode {
        LIGHT("Light"),
        DARK("Dark");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final String id;
    private final String displayName;
    private final String description;
    private final Mode mode;
    private final String stylesheetPath;
    private final List<String> previewSwatches;

    public AppTheme(
            String id,
            String displayName,
            String description,
            Mode mode,
            String stylesheetPath,
            List<String> previewSwatches) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.displayName = Objects.requireNonNull(displayName, "displayName must not be null");
        this.description = Objects.requireNonNull(description, "description must not be null");
        this.mode = Objects.requireNonNull(mode, "mode must not be null");
        this.stylesheetPath = Objects.requireNonNull(stylesheetPath, "stylesheetPath must not be null");
        this.previewSwatches = List.copyOf(Objects.requireNonNull(previewSwatches, "previewSwatches must not be null"));
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public Mode getMode() {
        return mode;
    }

    public String getStylesheetPath() {
        return stylesheetPath;
    }

    public List<String> getPreviewSwatches() {
        return previewSwatches;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AppTheme other)) {
            return false;
        }
        return id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return displayName;
    }
}
