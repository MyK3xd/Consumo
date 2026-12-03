package com.consumo.ui.views;

import com.consumo.navigation.NavDestination;
import com.consumo.theme.AppTheme;
import com.consumo.theme.ThemeManager;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings page providing functional appearance controls backed by {@link ThemeManager}.
 */
public final class SettingsView extends ScrollPane {

    private final ThemeManager themeManager;
    private final Map<AppTheme, VBox> themeCards = new HashMap<>();
    private final Map<AppTheme, Label> activeBadges = new HashMap<>();

    public SettingsView(ThemeManager themeManager) {
        this.themeManager = themeManager;

        getStyleClass().add("page-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        VBox header = buildHeader();
        VBox appearanceSection = buildAppearanceSection();

        VBox pageContainer = new VBox(header, appearanceSection);
        pageContainer.getStyleClass().add("page-container");
        pageContainer.setFillWidth(true);

        setContent(pageContainer);

        themeManager.activeThemeProperty().addListener((obs, oldTheme, newTheme) -> {
            updateSelectedCard(newTheme);
        });
        updateSelectedCard(themeManager.getActiveTheme());
    }

    private VBox buildHeader() {
        Label title = new Label(NavDestination.SETTINGS.getLabel());
        title.getStyleClass().add("page-title");

        Label subtitle = new Label(NavDestination.SETTINGS.getSubtitle());
        subtitle.getStyleClass().add("page-subtitle");

        VBox header = new VBox(title, subtitle);
        header.getStyleClass().add("page-header");
        return header;
    }

    private VBox buildAppearanceSection() {
        Label sectionTitle = new Label("Appearance");
        sectionTitle.getStyleClass().add("settings-section-title");

        Label sectionDescription = new Label(
                "Choose a light preset or dark mode. Your selection applies immediately across all pages."
        );
        sectionDescription.getStyleClass().add("settings-section-description");
        sectionDescription.setWrapText(true);

        VBox sectionHeader = new VBox(4, sectionTitle, sectionDescription);

        VBox lightGroup = buildThemeGroup("LIGHT THEMES", themeManager.getThemesByMode(AppTheme.Mode.LIGHT));
        VBox darkGroup = buildThemeGroup("DARK THEME", themeManager.getThemesByMode(AppTheme.Mode.DARK));

        VBox section = new VBox(sectionHeader, lightGroup, darkGroup);
        section.getStyleClass().add("settings-section");
        return section;
    }

    private VBox buildThemeGroup(String groupHeading, List<AppTheme> themes) {
        Label groupLabel = new Label(groupHeading);
        groupLabel.getStyleClass().add("settings-group-label");

        HBox cardRow = new HBox(14);
        cardRow.setFillHeight(true);

        for (AppTheme theme : themes) {
            VBox card = createThemeCard(theme);
            HBox.setHgrow(card, Priority.ALWAYS);
            card.setMaxWidth(360);
            cardRow.getChildren().add(card);
        }

        return new VBox(10, groupLabel, cardRow);
    }

    private VBox createThemeCard(AppTheme theme) {
        Label nameLabel = new Label(theme.getDisplayName());
        nameLabel.getStyleClass().add("theme-card-name");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label activeBadge = new Label("Active");
        activeBadge.getStyleClass().add("theme-card-active-badge");
        activeBadge.setVisible(false);
        activeBadge.setManaged(false);
        activeBadges.put(theme, activeBadge);

        HBox topRow = new HBox(8, nameLabel, spacer, activeBadge);
        topRow.setAlignment(Pos.CENTER_LEFT);

        HBox swatchRow = new HBox(8);
        swatchRow.setAlignment(Pos.CENTER_LEFT);
        for (String hexColor : theme.getPreviewSwatches()) {
            Region swatch = new Region();
            swatch.getStyleClass().add("theme-swatch");
            swatch.setStyle("-fx-background-color: " + hexColor + ";");
            swatchRow.getChildren().add(swatch);
        }

        Label descriptionLabel = new Label(theme.getDescription());
        descriptionLabel.getStyleClass().add("theme-card-description");
        descriptionLabel.setWrapText(true);

        VBox card = new VBox(topRow, swatchRow, descriptionLabel);
        card.getStyleClass().add("theme-card");
        card.setFocusTraversable(true);

        card.setOnMouseClicked(event -> themeManager.setTheme(theme));
        card.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                themeManager.setTheme(theme);
                event.consume();
            }
        });

        themeCards.put(theme, card);
        return card;
    }

    private void updateSelectedCard(AppTheme activeTheme) {
        for (Map.Entry<AppTheme, VBox> entry : themeCards.entrySet()) {
            AppTheme theme = entry.getKey();
            VBox card = entry.getValue();
            Label badge = activeBadges.get(theme);
            boolean isSelected = theme.equals(activeTheme);

            if (isSelected) {
                if (!card.getStyleClass().contains("theme-card-selected")) {
                    card.getStyleClass().add("theme-card-selected");
                }
            } else {
                card.getStyleClass().remove("theme-card-selected");
            }

            if (badge != null) {
                badge.setVisible(isSelected);
                badge.setManaged(isSelected);
            }
        }
    }
}
