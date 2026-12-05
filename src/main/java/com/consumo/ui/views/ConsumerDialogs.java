package com.consumo.ui.views;

import com.consumo.model.Consumer;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityType;
import com.consumo.service.ConsumerService;
import com.consumo.service.UtilityAssignmentService;
import com.consumo.service.ValidationException;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Modal dialogs for registering, editing, viewing details of, and managing utilities for consumers.
 * All persistence and business rules are delegated to {@link ConsumerService} and {@link UtilityAssignmentService}.
 */
final class ConsumerDialogs {

    private ConsumerDialogs() {
    }

    static Optional<Consumer> showAddConsumerDialog(
            Window owner,
            ThemeManager themeManager,
            ConsumerService consumerService
    ) {
        Dialog<Consumer> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Add Consumer");
        dialog.setHeaderText("Register a new household consumer");
        themeManager.applyToDialog(dialog);

        ButtonType saveButtonType = new ButtonType("Register Consumer", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveButtonType, ButtonType.CANCEL);

        TextField nameField = new TextField();
        nameField.setPromptText("e.g., Santos Household");
        nameField.getStyleClass().add("form-input");

        TextField phoneField = new TextField();
        phoneField.setPromptText("Optional");
        phoneField.getStyleClass().add("form-input");

        TextField emailField = new TextField();
        emailField.setPromptText("Optional");
        emailField.getStyleClass().add("form-input");

        CheckBox waterCheck = new CheckBox("Water");
        CheckBox electricityCheck = new CheckBox("Electricity");
        CheckBox roomCheck = new CheckBox("Room");
        waterCheck.getStyleClass().add("form-checkbox");
        electricityCheck.getStyleClass().add("form-checkbox");
        roomCheck.getStyleClass().add("form-checkbox");

        HBox utilitiesRow = new HBox(18, waterCheck, electricityCheck, roomCheck);
        utilitiesRow.setAlignment(Pos.CENTER_LEFT);
        utilitiesRow.setPadding(new Insets(4, 0, 2, 0));

        Label helperNote = new Label("Consumer ID is assigned automatically. Select at least one utility.");
        helperNote.getStyleClass().add("form-helper");
        helperNote.setWrapText(true);

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("settings-status-error");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        GridPane grid = buildFormGrid();
        grid.add(formLabel("Consumer Name *"), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(formLabel("Phone Number"), 0, 1);
        grid.add(phoneField, 1, 1);
        grid.add(formLabel("Email Address"), 0, 2);
        grid.add(emailField, 1, 2);
        grid.add(formLabel("Utilities Used *"), 0, 3);
        grid.add(utilitiesRow, 1, 3);

        VBox content = new VBox(12, grid, helperNote, errorLabel);
        content.setPrefWidth(460);
        content.setPadding(new Insets(10, 4, 4, 4));
        dialog.getDialogPane().setContent(content);

        final Consumer[] createdHolder = new Consumer[1];
        Button saveButton = (Button) dialog.getDialogPane().lookupButton(saveButtonType);
        saveButton.getStyleClass().add("settings-button-primary");
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            List<UtilityType> selected = new ArrayList<>();
            if (waterCheck.isSelected()) {
                selected.add(UtilityType.WATER);
            }
            if (electricityCheck.isSelected()) {
                selected.add(UtilityType.ELECTRICITY);
            }
            if (roomCheck.isSelected()) {
                selected.add(UtilityType.ROOM);
            }

            try {
                createdHolder[0] = consumerService.registerConsumer(
                        nameField.getText(),
                        phoneField.getText(),
                        emailField.getText(),
                        selected
                );
            } catch (ValidationException | StorageException ex) {
                errorLabel.setText(ex.getMessage());
                errorLabel.setVisible(true);
                errorLabel.setManaged(true);
                event.consume();
            }
        });

        dialog.setResultConverter(buttonType -> buttonType == saveButtonType ? createdHolder[0] : null);
        return dialog.showAndWait();
    }

    static Optional<Consumer> showEditConsumerDialog(
            Window owner,
            ThemeManager themeManager,
            ConsumerService consumerService,
            Consumer consumer
    ) {
        Dialog<Consumer> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Edit Consumer");
        dialog.setHeaderText("Update contact information for " + consumer.id());
        themeManager.applyToDialog(dialog);

        ButtonType saveButtonType = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveButtonType, ButtonType.CANCEL);

        Label metaSummary = new Label(
                "ID: " + consumer.id()
                        + "   •   Status: " + formatStatus(consumer)
                        + "   •   Created: " + consumer.createdDate()
        );
        metaSummary.getStyleClass().add("settings-path-text");

        VBox metaBox = new VBox(metaSummary);
        metaBox.getStyleClass().add("settings-path-box");

        TextField nameField = new TextField(consumer.name());
        nameField.getStyleClass().add("form-input");

        TextField phoneField = new TextField(consumer.phoneNumber());
        phoneField.setPromptText("Optional");
        phoneField.getStyleClass().add("form-input");

        TextField emailField = new TextField(consumer.emailAddress());
        emailField.setPromptText("Optional");
        emailField.getStyleClass().add("form-input");

        Label helperNote = new Label("Editing contact information does not modify utility assignment history.");
        helperNote.getStyleClass().add("form-helper");
        helperNote.setWrapText(true);

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("settings-status-error");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        GridPane grid = buildFormGrid();
        grid.add(formLabel("Consumer Name *"), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(formLabel("Phone Number"), 0, 1);
        grid.add(phoneField, 1, 1);
        grid.add(formLabel("Email Address"), 0, 2);
        grid.add(emailField, 1, 2);

        VBox content = new VBox(12, metaBox, grid, helperNote, errorLabel);
        content.setPrefWidth(460);
        content.setPadding(new Insets(10, 4, 4, 4));
        dialog.getDialogPane().setContent(content);

        final Consumer[] updatedHolder = new Consumer[1];
        Button saveButton = (Button) dialog.getDialogPane().lookupButton(saveButtonType);
        saveButton.getStyleClass().add("settings-button-primary");
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                updatedHolder[0] = consumerService.updateConsumerDetails(
                        consumer.id(),
                        nameField.getText(),
                        phoneField.getText(),
                        emailField.getText()
                );
            } catch (ValidationException | StorageException ex) {
                errorLabel.setText(ex.getMessage());
                errorLabel.setVisible(true);
                errorLabel.setManaged(true);
                event.consume();
            }
        });

        dialog.setResultConverter(buttonType -> buttonType == saveButtonType ? updatedHolder[0] : null);
        return dialog.showAndWait();
    }

    /**
     * Displays a consumer's profile, active utilities (with add/deactivate controls),
     * and historical inactive utility assignments. Returns {@code true} if any changes were made.
     */
    static boolean showConsumerDetailsDialog(
            Window owner,
            ThemeManager themeManager,
            ConsumerService consumerService,
            UtilityAssignmentService utilityService,
            String consumerId
    ) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Consumer Details");
        themeManager.applyToDialog(dialog);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        VBox rootBox = new VBox(16);
        rootBox.setPadding(new Insets(8, 6, 8, 6));
        rootBox.setPrefWidth(560);

        Label feedbackLabel = new Label();
        feedbackLabel.setWrapText(true);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);

        VBox profileCard = new VBox(8);
        profileCard.getStyleClass().add("details-card");

        VBox activeSection = new VBox(10);
        activeSection.getStyleClass().add("details-card");

        VBox historySection = new VBox(10);
        historySection.getStyleClass().add("details-card");

        rootBox.getChildren().addAll(feedbackLabel, profileCard, activeSection, historySection);

        ScrollPane scrollPane = new ScrollPane(rootBox);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportHeight(460);
        scrollPane.getStyleClass().add("page-scroll");

        dialog.getDialogPane().setContent(scrollPane);

        final boolean[] modified = {false};

        Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            Consumer current = consumerService.getConsumer(consumerId).orElse(null);
            if (current == null) {
                return;
            }
            dialog.setHeaderText(current.id() + " — " + current.name());

            // 1. Profile details
            profileCard.getChildren().clear();
            Label profileHeading = new Label("HOUSEHOLD PROFILE");
            profileHeading.getStyleClass().add("settings-group-label");

            GridPane infoGrid = new GridPane();
            infoGrid.setHgap(18);
            infoGrid.setVgap(6);

            infoGrid.add(detailKey("Consumer ID"), 0, 0);
            infoGrid.add(detailValue(current.id()), 1, 0);
            infoGrid.add(detailKey("Status"), 2, 0);
            Label statusBadge = new Label(formatStatus(current));
            statusBadge.getStyleClass().add(current.isActive() ? "status-pill-active" : "status-pill-archived");
            infoGrid.add(statusBadge, 3, 0);

            infoGrid.add(detailKey("Name"), 0, 1);
            infoGrid.add(detailValue(current.name()), 1, 1);
            infoGrid.add(detailKey("Created Date"), 2, 1);
            infoGrid.add(detailValue(current.createdDate().toString()), 3, 1);

            infoGrid.add(detailKey("Phone"), 0, 2);
            infoGrid.add(detailValue(current.phoneNumber().isEmpty() ? "—" : current.phoneNumber()), 1, 2);
            infoGrid.add(detailKey("Email"), 2, 2);
            infoGrid.add(detailValue(current.emailAddress().isEmpty() ? "—" : current.emailAddress()), 3, 2);

            profileCard.getChildren().addAll(profileHeading, infoGrid);

            // Load all assignments for this consumer
            List<UtilityAssignment> allAssignments = utilityService.getAssignmentsForConsumer(current.id());
            List<UtilityAssignment> activeAssignments = allAssignments.stream()
                    .filter(UtilityAssignment::isActive)
                    .sorted(Comparator.comparing(a -> a.utilityType().ordinal()))
                    .toList();
            List<UtilityAssignment> inactiveAssignments = allAssignments.stream()
                    .filter(a -> !a.isActive())
                    .sorted(Comparator.comparing(UtilityAssignment::startDate).reversed()
                            .thenComparing(UtilityAssignment::id).reversed())
                    .toList();

            // 2. Active utilities + Add utility control
            activeSection.getChildren().clear();
            Label activeHeading = new Label("ACTIVE UTILITIES");
            activeHeading.getStyleClass().add("settings-group-label");
            activeSection.getChildren().add(activeHeading);

            if (activeAssignments.isEmpty()) {
                Label noneLabel = new Label(
                        current.isActive()
                                ? "No active utilities assigned."
                                : "No active utilities (consumer is archived)."
                );
                noneLabel.getStyleClass().add("form-helper");
                activeSection.getChildren().add(noneLabel);
            } else {
                for (UtilityAssignment assignment : activeAssignments) {
                    Label pill = new Label(formatUtilityType(assignment.utilityType()));
                    pill.getStyleClass().add("utility-pill");

                    Label meta = new Label(assignment.id() + "  •  Started " + assignment.startDate());
                    meta.getStyleClass().add("settings-path-text");

                    Region spacer = new Region();
                    HBox.setHgrow(spacer, Priority.ALWAYS);

                    Button stopButton = new Button("Stop");
                    stopButton.getStyleClass().add("table-action-danger");
                    stopButton.setOnAction(event -> {
                        boolean confirmed = showConfirmation(
                                dialog.getDialogPane().getScene().getWindow(),
                                themeManager,
                                "Stop Utility",
                                "Stop " + formatUtilityType(assignment.utilityType()) + " for " + current.name() + "?",
                                "Previous utility assignments and records will be retained."
                        );
                        if (!confirmed) {
                            return;
                        }
                        try {
                            utilityService.deactivateUtility(assignment.id(), LocalDate.now());
                            modified[0] = true;
                            showFeedback(
                                    feedbackLabel,
                                    formatUtilityType(assignment.utilityType()) + " stopped for " + current.name()
                                            + ". Historical record retained.",
                                    false
                            );
                            renderRef[0].run();
                        } catch (ValidationException | StorageException ex) {
                            showFeedback(feedbackLabel, ex.getMessage(), true);
                        }
                    });

                    HBox row = new HBox(10, pill, meta, spacer, stopButton);
                    row.setAlignment(Pos.CENTER_LEFT);
                    row.getStyleClass().add("utility-row");
                    activeSection.getChildren().add(row);
                }
            }

            if (current.isActive()) {
                Set<UtilityType> activeTypes = EnumSet.noneOf(UtilityType.class);
                for (UtilityAssignment assignment : activeAssignments) {
                    activeTypes.add(assignment.utilityType());
                }
                List<UtilityType> availableToAdd = new ArrayList<>();
                for (UtilityType type : UtilityType.values()) {
                    if (!activeTypes.contains(type)) {
                        availableToAdd.add(type);
                    }
                }

                if (!availableToAdd.isEmpty()) {
                    ComboBox<UtilityType> addCombo = new ComboBox<>();
                    addCombo.getItems().setAll(availableToAdd);
                    addCombo.getSelectionModel().selectFirst();
                    addCombo.getStyleClass().add("settings-combo");
                    addCombo.setConverter(new javafx.util.StringConverter<>() {
                        @Override
                        public String toString(UtilityType type) {
                            return type == null ? "" : formatUtilityType(type);
                        }

                        @Override
                        public UtilityType fromString(String s) {
                            return null;
                        }
                    });

                    Button addUtilityButton = new Button("Add Utility");
                    addUtilityButton.getStyleClass().add("settings-button-primary");
                    addUtilityButton.setOnAction(event -> {
                        UtilityType chosen = addCombo.getSelectionModel().getSelectedItem();
                        if (chosen == null) {
                            return;
                        }
                        try {
                            UtilityAssignment created = utilityService.assignUtility(
                                    current.id(), chosen, LocalDate.now());
                            modified[0] = true;
                            showFeedback(
                                    feedbackLabel,
                                    "Assigned " + formatUtilityType(chosen) + " (" + created.id() + ").",
                                    false
                            );
                            renderRef[0].run();
                        } catch (ValidationException | StorageException ex) {
                            showFeedback(feedbackLabel, ex.getMessage(), true);
                        }
                    });

                    HBox addRow = new HBox(10, addCombo, addUtilityButton);
                    addRow.setAlignment(Pos.CENTER_LEFT);
                    addRow.setPadding(new Insets(4, 0, 0, 0));
                    activeSection.getChildren().add(addRow);
                }
            } else {
                Label archivedHint = new Label(
                        "Restore this consumer to assign utilities again. Existing history remains preserved below."
                );
                archivedHint.getStyleClass().add("form-helper");
                archivedHint.setWrapText(true);
                activeSection.getChildren().add(archivedHint);
            }

            // 3. Historical inactive utility assignments
            historySection.getChildren().clear();
            Label historyHeading = new Label("PREVIOUS UTILITY ASSIGNMENTS (INACTIVE HISTORY)");
            historyHeading.getStyleClass().add("settings-group-label");
            historySection.getChildren().add(historyHeading);

            if (inactiveAssignments.isEmpty()) {
                Label emptyHistory = new Label("No previous inactive utility assignments.");
                emptyHistory.getStyleClass().add("form-helper");
                historySection.getChildren().add(emptyHistory);
            } else {
                for (UtilityAssignment assignment : inactiveAssignments) {
                    Label pill = new Label(formatUtilityType(assignment.utilityType()));
                    pill.getStyleClass().add("utility-pill-inactive");

                    String endText = assignment.endDate() == null ? "—" : assignment.endDate().toString();
                    Label dates = new Label(
                            assignment.id() + "  •  " + assignment.startDate() + " to " + endText
                    );
                    dates.getStyleClass().add("settings-path-text");

                    Region spacer = new Region();
                    HBox.setHgrow(spacer, Priority.ALWAYS);

                    Label inactiveBadge = new Label("Inactive");
                    inactiveBadge.getStyleClass().add("status-pill-archived");

                    HBox row = new HBox(10, pill, dates, spacer, inactiveBadge);
                    row.setAlignment(Pos.CENTER_LEFT);
                    row.getStyleClass().add("utility-row");
                    historySection.getChildren().add(row);
                }
            }
        };

        renderRef[0].run();
        dialog.showAndWait();
        return modified[0];
    }

    static boolean showConfirmation(
            Window owner,
            ThemeManager themeManager,
            String title,
            String header,
            String body
    ) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(body);
        themeManager.applyToDialog(alert);
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ButtonType.OK;
    }

    static String formatUtilityType(UtilityType type) {
        return switch (type) {
            case WATER -> "Water";
            case ELECTRICITY -> "Electricity";
            case ROOM -> "Room";
        };
    }

    static String formatStatus(Consumer consumer) {
        return consumer.isActive() ? "Active" : "Archived";
    }

    private static GridPane buildFormGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        return grid;
    }

    private static Label formLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("form-label");
        label.setMinWidth(118);
        return label;
    }

    private static Label detailKey(String text) {
        Label label = new Label(text + ":");
        label.getStyleClass().add("form-label");
        return label;
    }

    private static Label detailValue(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("details-value");
        return label;
    }

    private static void showFeedback(Label label, String message, boolean isError) {
        label.setText(message);
        label.getStyleClass().removeAll("settings-status-success", "settings-status-error");
        label.getStyleClass().add(isError ? "settings-status-error" : "settings-status-success");
        label.setVisible(true);
        label.setManaged(true);
    }
}
