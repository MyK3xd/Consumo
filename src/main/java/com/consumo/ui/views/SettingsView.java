package com.consumo.ui.views;

import com.consumo.backup.BackupException;
import com.consumo.backup.BackupRecord;
import com.consumo.backup.BackupService;
import com.consumo.backup.RestoreResult;
import com.consumo.navigation.NavDestination;
import com.consumo.storage.StorageConfig;
import com.consumo.theme.AppTheme;
import com.consumo.theme.ThemeManager;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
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
import java.util.Optional;

/**
 * Settings page providing appearance controls backed by {@link ThemeManager}
 * and manual backup/restore controls backed by {@link BackupService}.
 */
public final class SettingsView extends ScrollPane {

    private final ThemeManager themeManager;
    private final StorageConfig storageConfig;
    private final BackupService backupService;
    private final Map<AppTheme, VBox> themeCards = new HashMap<>();
    private final Map<AppTheme, Label> activeBadges = new HashMap<>();

    private ComboBox<BackupRecord> backupSelector;
    private Button restoreButton;
    private Label backupStatusLabel;

    public SettingsView(ThemeManager themeManager) {
        this(themeManager, null, null);
    }

    public SettingsView(ThemeManager themeManager, StorageConfig storageConfig, BackupService backupService) {
        this.themeManager = themeManager;
        this.storageConfig = storageConfig;
        this.backupService = backupService;

        getStyleClass().add("page-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        VBox header = buildHeader();
        VBox appearanceSection = buildAppearanceSection();

        VBox pageContainer = new VBox(header, appearanceSection);
        if (backupService != null && storageConfig != null) {
            pageContainer.getChildren().add(buildDataBackupSection());
        }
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

    private VBox buildDataBackupSection() {
        Label sectionTitle = new Label("Data & Backups");
        sectionTitle.getStyleClass().add("settings-section-title");

        Label sectionDescription = new Label(
                "Create timestamped backups of your local data folder or restore from a validated snapshot. "
                        + "A safety backup of current data is always created automatically before any restoration."
        );
        sectionDescription.getStyleClass().add("settings-section-description");
        sectionDescription.setWrapText(true);

        VBox sectionHeader = new VBox(4, sectionTitle, sectionDescription);

        Label dataPathLabel = new Label("Data folder: " + storageConfig.getDataDirectory());
        dataPathLabel.getStyleClass().add("settings-path-text");
        dataPathLabel.setWrapText(true);

        Label backupPathLabel = new Label("Backups folder: " + storageConfig.getBackupDirectory());
        backupPathLabel.getStyleClass().add("settings-path-text");
        backupPathLabel.setWrapText(true);

        VBox pathBox = new VBox(4, dataPathLabel, backupPathLabel);
        pathBox.getStyleClass().add("settings-path-box");

        Button createBackupButton = new Button("Create Backup Now");
        createBackupButton.getStyleClass().add("settings-button-primary");
        createBackupButton.setOnAction(event -> handleCreateBackup());

        Button refreshButton = new Button("Refresh List");
        refreshButton.getStyleClass().add("settings-button-secondary");
        refreshButton.setOnAction(event -> refreshBackupList());

        HBox createRow = new HBox(10, createBackupButton, refreshButton);
        createRow.setAlignment(Pos.CENTER_LEFT);

        Label restoreHeading = new Label("RESTORE FROM BACKUP");
        restoreHeading.getStyleClass().add("settings-group-label");

        backupSelector = new ComboBox<>();
        backupSelector.getStyleClass().add("settings-combo");
        backupSelector.setPromptText("No backups available yet");
        backupSelector.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(backupSelector, Priority.ALWAYS);

        restoreButton = new Button("Restore Selected");
        restoreButton.getStyleClass().add("settings-button-secondary");
        restoreButton.setOnAction(event -> handleRestoreBackup());

        HBox restoreRow = new HBox(10, backupSelector, restoreButton);
        restoreRow.setAlignment(Pos.CENTER_LEFT);

        VBox restoreGroup = new VBox(8, restoreHeading, restoreRow);

        backupStatusLabel = new Label();
        backupStatusLabel.setWrapText(true);
        backupStatusLabel.setVisible(false);
        backupStatusLabel.setManaged(false);

        refreshBackupList();

        VBox section = new VBox(sectionHeader, pathBox, createRow, restoreGroup, backupStatusLabel);
        section.getStyleClass().add("settings-section");
        return section;
    }

    private void handleCreateBackup() {
        try {
            BackupRecord created = backupService.createBackup();
            refreshBackupList();
            backupSelector.getSelectionModel().select(created);
            showBackupStatus("Backup created: " + created.displayLabel(), false);
        } catch (BackupException ex) {
            showBackupStatus("Backup failed: " + ex.getMessage(), true);
        }
    }

    private void handleRestoreBackup() {
        BackupRecord selected = backupSelector.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showBackupStatus("Select a backup snapshot to restore.", true);
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Backup Restoration");
        confirm.setHeaderText("Restore data from " + selected.displayLabel() + "?");
        confirm.setContentText(
                "Consumo will validate the selected backup and automatically create a safety backup "
                        + "of your current data before restoring."
        );

        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }

        try {
            RestoreResult result = backupService.restoreBackup(selected.directory());
            refreshBackupList();
            showBackupStatus(
                    "Restored " + result.restoredFileCount() + " file(s) from " + selected.displayLabel()
                            + ". Safety backup saved to: " + result.safetyBackupDirectory().getFileName(),
                    false
            );
        } catch (BackupException ex) {
            showBackupStatus("Restore failed: " + ex.getMessage(), true);
        }
    }

    private void refreshBackupList() {
        if (backupService == null || backupSelector == null) {
            return;
        }
        try {
            List<BackupRecord> backups = backupService.listBackups();
            backupSelector.getItems().setAll(backups);
            if (!backups.isEmpty()) {
                backupSelector.getSelectionModel().selectFirst();
                restoreButton.setDisable(false);
            } else {
                restoreButton.setDisable(true);
            }
        } catch (BackupException ex) {
            restoreButton.setDisable(true);
            showBackupStatus("Unable to read backups folder: " + ex.getMessage(), true);
        }
    }

    private void showBackupStatus(String message, boolean isError) {
        backupStatusLabel.setText(message);
        backupStatusLabel.getStyleClass().removeAll("settings-status-success", "settings-status-error");
        backupStatusLabel.getStyleClass().add(isError ? "settings-status-error" : "settings-status-success");
        backupStatusLabel.setVisible(true);
        backupStatusLabel.setManaged(true);
    }
}
