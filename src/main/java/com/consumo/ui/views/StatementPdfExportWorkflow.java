package com.consumo.ui.views;

import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.PdfExportResult;
import com.consumo.model.PdfOverwritePolicy;
import com.consumo.model.StatementPdfLayoutMode;
import com.consumo.model.WaterBillingCycle;
import com.consumo.service.AppSettingsService;
import com.consumo.service.PdfDestinationUnavailableException;
import com.consumo.service.PdfFileAlreadyExistsException;
import com.consumo.service.StatementPdfExportService;
import com.consumo.service.ValidationException;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import com.consumo.ui.DesktopFileOpener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Coordinates the user-facing ready-to-print PDF export flow from Billing History:
 * destination availability checks, overwrite confirmation, export execution, and
 * Open PDF / Open Folder post-export actions.
 */
final class StatementPdfExportWorkflow {

    private StatementPdfExportWorkflow() {
    }

    static void runExport(
            Window owner,
            ThemeManager themeManager,
            StatementPdfExportService exportService,
            AppSettingsService appSettingsService,
            WaterBillingCycle cycle,
            Consumer<String> onSuccessMessage,
            Consumer<String> onErrorMessage
    ) {
        if (exportService == null) {
            reportError(owner, themeManager, onErrorMessage, "PDF export service is not available.");
            return;
        }

        Path targetDirectory;
        boolean usingAlternateDirectory = false;
        Path defaultTargetFile;

        try {
            defaultTargetFile = exportService.resolveTargetFileInConfiguredDestination(cycle);
            targetDirectory = defaultTargetFile.getParent();
        } catch (PdfDestinationUnavailableException unavailable) {
            Optional<Path> alternate = promptForAlternateFolder(owner, themeManager, unavailable);
            if (alternate.isEmpty()) {
                return;
            }
            targetDirectory = alternate.get();
            usingAlternateDirectory = true;
            defaultTargetFile = targetDirectory.resolve(
                    exportService.buildDefaultFilename(cycle.billingPeriodLabel(), cycle.billId())
            );
        } catch (ValidationException | StorageException ex) {
            reportError(owner, themeManager, onErrorMessage, ex.getMessage());
            return;
        }

        PdfOverwritePolicy policy = PdfOverwritePolicy.FAIL_IF_EXISTS;
        if (Files.exists(defaultTargetFile)) {
            Optional<PdfOverwritePolicy> choice = promptOverwritePolicy(owner, themeManager, defaultTargetFile);
            if (choice.isEmpty()) {
                return;
            }
            policy = choice.get();
        }

        try {
            PdfExportResult result = usingAlternateDirectory
                    ? exportService.exportWaterBillingCycleToDirectory(cycle, targetDirectory, false, policy)
                    : exportService.exportWaterBillingCycle(cycle, policy);

            if (usingAlternateDirectory && appSettingsService != null) {
                offerSaveAlternateAsDefault(owner, themeManager, appSettingsService, targetDirectory);
            }

            if (onSuccessMessage != null) {
                onSuccessMessage.accept("PDF saved: " + result.filePath());
            }
            showSuccessDialog(owner, themeManager, result);
        } catch (PdfDestinationUnavailableException | PdfFileAlreadyExistsException | ValidationException | StorageException ex) {
            reportError(owner, themeManager, onErrorMessage, ex.getMessage());
        }
    }

    static void runElectricityExport(
            Window owner,
            ThemeManager themeManager,
            StatementPdfExportService exportService,
            AppSettingsService appSettingsService,
            ElectricityBillingCycle cycle,
            Consumer<String> onSuccessMessage,
            Consumer<String> onErrorMessage
    ) {
        if (exportService == null) {
            reportError(owner, themeManager, onErrorMessage, "PDF export service is not available.");
            return;
        }

        Path targetDirectory;
        boolean usingAlternateDirectory = false;
        Path defaultTargetFile;

        try {
            defaultTargetFile = exportService.resolveTargetFileInConfiguredDestination(cycle);
            targetDirectory = defaultTargetFile.getParent();
        } catch (PdfDestinationUnavailableException unavailable) {
            Optional<Path> alternate = promptForAlternateFolder(owner, themeManager, unavailable);
            if (alternate.isEmpty()) {
                return;
            }
            targetDirectory = alternate.get();
            usingAlternateDirectory = true;
            defaultTargetFile = targetDirectory.resolve(
                    exportService.buildDefaultFilename(cycle.billingPeriodLabel(), cycle.billId())
            );
        } catch (ValidationException | StorageException ex) {
            reportError(owner, themeManager, onErrorMessage, ex.getMessage());
            return;
        }

        PdfOverwritePolicy policy = PdfOverwritePolicy.FAIL_IF_EXISTS;
        if (Files.exists(defaultTargetFile)) {
            Optional<PdfOverwritePolicy> choice = promptOverwritePolicy(owner, themeManager, defaultTargetFile);
            if (choice.isEmpty()) {
                return;
            }
            policy = choice.get();
        }

        try {
            PdfExportResult result = usingAlternateDirectory
                    ? exportService.exportElectricityBillingCycleToDirectory(cycle, targetDirectory, false, policy)
                    : exportService.exportElectricityBillingCycle(cycle, policy);

            if (usingAlternateDirectory && appSettingsService != null) {
                offerSaveAlternateAsDefault(owner, themeManager, appSettingsService, targetDirectory);
            }

            if (onSuccessMessage != null) {
                onSuccessMessage.accept("PDF saved: " + result.filePath());
            }
            showSuccessDialog(owner, themeManager, result);
        } catch (PdfDestinationUnavailableException | PdfFileAlreadyExistsException | ValidationException | StorageException ex) {
            reportError(owner, themeManager, onErrorMessage, ex.getMessage());
        }
    }

    private static Optional<Path> promptForAlternateFolder(
            Window owner,
            ThemeManager themeManager,
            PdfDestinationUnavailableException unavailable
    ) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle("PDF Save Folder Unavailable");
        alert.setHeaderText("Configured PDF destination is currently unavailable");
        alert.setContentText(
                unavailable.getMessage()
                        + "\n\nConsumo will not silently save PDFs to another location. "
                        + "Would you like to choose another folder for this export?"
        );
        ButtonType chooseBtn = new ButtonType("Choose Another Folder...", ButtonBar.ButtonData.OK_DONE);
        alert.getButtonTypes().setAll(chooseBtn, ButtonType.CANCEL);
        themeManager.applyToDialog(alert);

        Button okNode = (Button) alert.getDialogPane().lookupButton(chooseBtn);
        if (okNode != null) {
            okNode.getStyleClass().add("settings-button-primary");
        }

        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isEmpty() || choice.get() != chooseBtn) {
            return Optional.empty();
        }

        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Choose PDF Export Folder");
        Path docs = Path.of(System.getProperty("user.home"), "Documents");
        if (Files.exists(docs) && Files.isDirectory(docs)) {
            chooser.setInitialDirectory(docs.toFile());
        } else {
            Path home = Path.of(System.getProperty("user.home"));
            if (Files.exists(home) && Files.isDirectory(home)) {
                chooser.setInitialDirectory(home.toFile());
            }
        }

        File picked = chooser.showDialog(owner);
        return picked == null ? Optional.empty() : Optional.of(picked.toPath().toAbsolutePath().normalize());
    }

    private static void offerSaveAlternateAsDefault(
            Window owner,
            ThemeManager themeManager,
            AppSettingsService appSettingsService,
            Path chosenDirectory
    ) {
        boolean save = ConsumerDialogs.showConfirmation(
                owner,
                themeManager,
                "Update Default PDF Folder",
                "Use this folder for future PDF exports?",
                "Set \"" + chosenDirectory + "\" as your saved PDF statements folder in Settings?\n"
                        + "Existing PDFs in other folders will not be moved or deleted."
        );
        if (save) {
            try {
                appSettingsService.setPdfStatementsDirectory(chosenDirectory);
            } catch (ValidationException | StorageException ignored) {
                // Export already succeeded; leave Settings unchanged if saving preference failed.
            }
        }
    }

    private static Optional<PdfOverwritePolicy> promptOverwritePolicy(
            Window owner,
            ThemeManager themeManager,
            Path existingFile
    ) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle("PDF Already Exists");
        alert.setHeaderText(existingFile.getFileName() + " already exists");
        alert.setContentText(
                "A PDF statement file with this name already exists in:\n"
                        + existingFile.getParent()
                        + "\n\nWould you like to save a new copy with a distinct filename or replace the existing file?"
        );

        ButtonType newCopyBtn = new ButtonType("Save as New Copy", ButtonBar.ButtonData.OK_DONE);
        ButtonType replaceBtn = new ButtonType("Replace Existing", ButtonBar.ButtonData.OTHER);
        alert.getButtonTypes().setAll(newCopyBtn, replaceBtn, ButtonType.CANCEL);
        themeManager.applyToDialog(alert);

        Button primary = (Button) alert.getDialogPane().lookupButton(newCopyBtn);
        if (primary != null) {
            primary.getStyleClass().add("settings-button-primary");
        }

        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) {
            return Optional.empty();
        }
        if (choice.get() == replaceBtn) {
            return Optional.of(PdfOverwritePolicy.REPLACE_EXISTING);
        }
        return Optional.of(PdfOverwritePolicy.CREATE_DISTINCT_FILENAME);
    }

    private static void showSuccessDialog(
            Window owner,
            ThemeManager themeManager,
            PdfExportResult result
    ) {
        Dialog<Void> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle("PDF Statements Generated");
        dialog.setHeaderText("Ready-to-print A4 statement PDF saved successfully");
        themeManager.applyToDialog(dialog);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        String layoutDescription = result.layoutMode() == StatementPdfLayoutMode.COMPACT_THREE_PANEL
                ? "3-Panel Compact A4 (fold into thirds)"
                : (result.usedDetailedFallback()
                        ? "Detailed Full-Page A4 (expanded automatically so long statements remain legible)"
                        : "Detailed Full-Page A4");

        Label fileLabel = new Label("File: " + result.filePath().getFileName());
        fileLabel.getStyleClass().add("details-value");
        fileLabel.setWrapText(true);

        Label folderLabel = new Label("Saved to: " + result.filePath().getParent());
        folderLabel.getStyleClass().add("settings-path-text");
        folderLabel.setWrapText(true);

        Label metaLabel = new Label(
                "Layout: " + layoutDescription
                        + "\nStatements: " + result.statementCount()
                        + "   •   Pages: " + result.pageCount() + " (A4 Portrait)"
        );
        metaLabel.getStyleClass().add("settings-path-text");
        metaLabel.setWrapText(true);

        VBox infoBox = new VBox(6, fileLabel, folderLabel, metaLabel);
        infoBox.getStyleClass().add("settings-path-box");

        Label openErrorLabel = new Label();
        openErrorLabel.getStyleClass().add("settings-status-error");
        openErrorLabel.setWrapText(true);
        openErrorLabel.setVisible(false);
        openErrorLabel.setManaged(false);

        Consumer<String> showOpenError = msg -> {
            openErrorLabel.setText(msg);
            openErrorLabel.setVisible(true);
            openErrorLabel.setManaged(true);
        };

        Button openPdfBtn = new Button("Open PDF");
        openPdfBtn.getStyleClass().add("settings-button-primary");
        openPdfBtn.setMinWidth(Region.USE_PREF_SIZE);
        openPdfBtn.setOnAction(e -> DesktopFileOpener.openFile(result.filePath(), showOpenError));

        Button openFolderBtn = new Button("Open Folder");
        openFolderBtn.getStyleClass().add("settings-button-secondary");
        openFolderBtn.setMinWidth(Region.USE_PREF_SIZE);
        openFolderBtn.setOnAction(e -> DesktopFileOpener.openDirectory(result.filePath().getParent(), showOpenError));

        HBox actionRow = new HBox(10, openPdfBtn, openFolderBtn);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(12, infoBox, actionRow, openErrorLabel);
        content.setPrefWidth(490);
        content.setPadding(new Insets(10, 4, 4, 4));
        dialog.getDialogPane().setContent(content);
        dialog.showAndWait();
    }

    private static void reportError(
            Window owner,
            ThemeManager themeManager,
            Consumer<String> onErrorMessage,
            String message
    ) {
        if (onErrorMessage != null) {
            onErrorMessage.accept(message);
        }
        Alert alert = new Alert(Alert.AlertType.ERROR);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle("PDF Export Failed");
        alert.setHeaderText("Unable to generate PDF statements");
        alert.setContentText(message);
        themeManager.applyToDialog(alert);
        alert.showAndWait();
    }
}
