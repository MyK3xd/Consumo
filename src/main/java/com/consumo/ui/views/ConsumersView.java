package com.consumo.ui.views;

import com.consumo.model.Consumer;
import com.consumo.model.ConsumerStatus;
import com.consumo.model.UtilityAssignment;
import com.consumo.navigation.NavDestination;
import com.consumo.service.ConsumerService;
import com.consumo.service.UtilityAssignmentService;
import com.consumo.service.ValidationException;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Consumer Management page backed by {@link ConsumerService} and {@link UtilityAssignmentService}.
 * Supports registration, editing, independent utility management, archiving, restoration,
 * details/history inspection, and live search/filtering.
 */
public final class ConsumersView extends VBox {

    private final ConsumerService consumerService;
    private final UtilityAssignmentService utilityAssignmentService;
    private final ThemeManager themeManager;

    private final TextField searchField = new TextField();
    private final ToggleButton activeFilterButton = new ToggleButton("Active");
    private final ToggleButton archivedFilterButton = new ToggleButton("Archived");
    private final Label summaryCountLabel = new Label();
    private final Label feedbackLabel = new Label();
    private final TableView<ConsumerRow> consumerTable = new TableView<>();

    private ConsumerStatus activeFilter = ConsumerStatus.ACTIVE;

    public ConsumersView(
            ConsumerService consumerService,
            UtilityAssignmentService utilityAssignmentService,
            ThemeManager themeManager
    ) {
        this.consumerService = Objects.requireNonNull(consumerService, "ConsumerService must not be null.");
        this.utilityAssignmentService = Objects.requireNonNull(
                utilityAssignmentService,
                "UtilityAssignmentService must not be null."
        );
        this.themeManager = Objects.requireNonNull(themeManager, "ThemeManager must not be null.");

        getStyleClass().add("page-container");
        setFillWidth(true);

        HBox headerRow = buildHeaderRow();
        HBox toolbarRow = buildToolbarRow();

        feedbackLabel.setWrapText(true);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);

        configureTable();
        VBox.setVgrow(consumerTable, Priority.ALWAYS);

        getChildren().addAll(headerRow, toolbarRow, feedbackLabel, consumerTable);
        refresh();
    }

    /**
     * Reloads consumer rows from the service layer using the current search query and status filter.
     */
    public void refresh() {
        try {
            List<Consumer> consumers = consumerService.searchConsumers(searchField.getText(), activeFilter);
            java.util.Map<String, List<UtilityAssignment>> activeByConsumer =
                    utilityAssignmentService.getActiveAssignmentsGroupedByConsumer();
            List<ConsumerRow> rows = consumers.stream()
                    .map(consumer -> new ConsumerRow(
                            consumer,
                            activeByConsumer.getOrDefault(consumer.id(), List.of()).stream()
                                    .sorted(Comparator.comparing(a -> a.utilityType().ordinal()))
                                    .toList()
                    ))
                    .toList();

            consumerTable.getItems().setAll(rows);
            updateSummaryCount(rows.size());
            updateTablePlaceholder();
        } catch (StorageException ex) {
            showFeedback("Unable to load consumers: " + ex.getMessage(), true);
        }
    }

    private HBox buildHeaderRow() {
        Label title = new Label(NavDestination.CONSUMERS.getLabel());
        title.getStyleClass().add("page-title");

        Label subtitle = new Label(NavDestination.CONSUMERS.getSubtitle());
        subtitle.getStyleClass().add("page-subtitle");

        VBox titleBox = new VBox(4, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button addButton = new Button("+ Add Consumer");
        addButton.getStyleClass().add("settings-button-primary");
        addButton.setOnAction(event -> handleAddConsumer());

        HBox header = new HBox(16, titleBox, spacer, addButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("page-header");
        return header;
    }

    private HBox buildToolbarRow() {
        searchField.setPromptText("Search by Consumer ID or name...");
        searchField.getStyleClass().add("search-input");
        searchField.setPrefWidth(290);
        searchField.textProperty().addListener((obs, oldVal, newVal) -> refresh());

        ToggleGroup filterGroup = new ToggleGroup();
        activeFilterButton.setToggleGroup(filterGroup);
        archivedFilterButton.setToggleGroup(filterGroup);
        activeFilterButton.setSelected(true);
        activeFilterButton.getStyleClass().addAll("filter-toggle", "filter-toggle-left");
        archivedFilterButton.getStyleClass().addAll("filter-toggle", "filter-toggle-right");

        filterGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                // Keep one filter always selected
                oldToggle.setSelected(true);
                return;
            }
            activeFilter = (newToggle == activeFilterButton)
                    ? ConsumerStatus.ACTIVE
                    : ConsumerStatus.ARCHIVED;
            refresh();
        });

        HBox filterGroupBox = new HBox(activeFilterButton, archivedFilterButton);
        filterGroupBox.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        summaryCountLabel.getStyleClass().add("settings-path-text");

        HBox toolbar = new HBox(12, searchField, filterGroupBox, spacer, summaryCountLabel);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        return toolbar;
    }

    private void configureTable() {
        consumerTable.getStyleClass().add("consumo-table");
        consumerTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<ConsumerRow, String> idCol = new TableColumn<>("Consumer ID");
        idCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().consumer().id()));
        idCol.setMinWidth(100);
        idCol.setMaxWidth(130);
        idCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    getStyleClass().remove("table-id-cell");
                } else {
                    setText(item);
                    if (!getStyleClass().contains("table-id-cell")) {
                        getStyleClass().add("table-id-cell");
                    }
                }
            }
        });

        TableColumn<ConsumerRow, String> nameCol = new TableColumn<>("Consumer Name");
        nameCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().consumer().name()));
        nameCol.setMinWidth(180);

        TableColumn<ConsumerRow, List<UtilityAssignment>> utilitiesCol = new TableColumn<>("Utilities");
        utilitiesCol.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().activeUtilities()));
        utilitiesCol.setSortable(false);
        utilitiesCol.setMinWidth(200);
        utilitiesCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(List<UtilityAssignment> items, boolean empty) {
                super.updateItem(items, empty);
                if (empty || items == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                if (items.isEmpty()) {
                    Label none = new Label("None active");
                    none.getStyleClass().add("form-helper");
                    setGraphic(none);
                    setText(null);
                    return;
                }
                HBox pills = new HBox(6);
                pills.setAlignment(Pos.CENTER_LEFT);
                for (UtilityAssignment assignment : items) {
                    Label pill = new Label(ConsumerDialogs.formatUtilityType(assignment.utilityType()));
                    pill.getStyleClass().add("utility-pill");
                    pills.getChildren().add(pill);
                }
                setGraphic(pills);
                setText(null);
            }
        });

        TableColumn<ConsumerRow, Consumer> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().consumer()));
        statusCol.setMinWidth(96);
        statusCol.setMaxWidth(120);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Consumer item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label badge = new Label(ConsumerDialogs.formatStatus(item));
                badge.getStyleClass().add(item.isActive() ? "status-pill-active" : "status-pill-archived");
                setGraphic(badge);
                setText(null);
            }
        });

        TableColumn<ConsumerRow, Consumer> actionsCol = new TableColumn<>("Actions");
        actionsCol.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().consumer()));
        actionsCol.setSortable(false);
        actionsCol.setMinWidth(235);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Consumer consumer, boolean empty) {
                super.updateItem(consumer, empty);
                if (empty || consumer == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }

                Button detailsBtn = new Button("Details");
                detailsBtn.getStyleClass().add("table-action-button");
                detailsBtn.setOnAction(event -> handleOpenDetails(consumer));

                Button editBtn = new Button("Edit");
                editBtn.getStyleClass().add("table-action-button");
                editBtn.setOnAction(event -> handleEditConsumer(consumer));

                Button lifecycleBtn;
                if (consumer.isActive()) {
                    lifecycleBtn = new Button("Archive");
                    lifecycleBtn.getStyleClass().add("table-action-danger");
                    lifecycleBtn.setOnAction(event -> handleArchiveConsumer(consumer));
                } else {
                    lifecycleBtn = new Button("Restore");
                    lifecycleBtn.getStyleClass().add("table-action-accent");
                    lifecycleBtn.setOnAction(event -> handleRestoreConsumer(consumer));
                }

                HBox box = new HBox(6, detailsBtn, editBtn, lifecycleBtn);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
                setText(null);
            }
        });

        consumerTable.getColumns().setAll(List.of(idCol, nameCol, utilitiesCol, statusCol, actionsCol));
    }

    private void handleAddConsumer() {
        Optional<Consumer> created = ConsumerDialogs.showAddConsumerDialog(
                ownerWindow(), themeManager, consumerService
        );
        if (created.isPresent()) {
            Consumer c = created.get();
            activeFilter = ConsumerStatus.ACTIVE;
            activeFilterButton.setSelected(true);
            refresh();
            showFeedback("Registered consumer " + c.id() + " (" + c.name() + ").", false);
        }
    }

    private void handleEditConsumer(Consumer consumer) {
        Optional<Consumer> updated = ConsumerDialogs.showEditConsumerDialog(
                ownerWindow(), themeManager, consumerService, consumer
        );
        if (updated.isPresent()) {
            refresh();
            showFeedback("Updated details for " + updated.get().id() + " (" + updated.get().name() + ").", false);
        }
    }

    private void handleOpenDetails(Consumer consumer) {
        boolean changed = ConsumerDialogs.showConsumerDetailsDialog(
                ownerWindow(), themeManager, consumerService, utilityAssignmentService, consumer.id()
        );
        if (changed) {
            refresh();
        }
    }

    private void handleArchiveConsumer(Consumer consumer) {
        boolean confirmed = ConsumerDialogs.showConfirmation(
                ownerWindow(),
                themeManager,
                "Archive Consumer",
                "Archive " + consumer.name() + " (" + consumer.id() + ")?",
                "All currently active utilities for this household will be deactivated with today's end date. "
                        + "The consumer and all previous utility records will remain accessible under Archived."
        );
        if (!confirmed) {
            return;
        }
        try {
            consumerService.archiveConsumer(consumer.id());
            refresh();
            showFeedback(
                    "Archived " + consumer.id() + " (" + consumer.name()
                            + "). Active utilities were deactivated and history was preserved.",
                    false
            );
        } catch (ValidationException | StorageException ex) {
            showFeedback("Unable to archive consumer: " + ex.getMessage(), true);
        }
    }

    private void handleRestoreConsumer(Consumer consumer) {
        boolean confirmed = ConsumerDialogs.showConfirmation(
                ownerWindow(),
                themeManager,
                "Restore Consumer",
                "Restore " + consumer.name() + " (" + consumer.id() + ") to Active?",
                "Previous utility assignments will NOT be automatically reactivated. "
                        + "After restoring, open Details to choose which utilities to assign."
        );
        if (!confirmed) {
            return;
        }
        try {
            consumerService.restoreConsumer(consumer.id());
            refresh();
            showFeedback(
                    "Restored " + consumer.id() + " (" + consumer.name()
                            + ") to Active. Open Details to assign utilities.",
                    false
            );
        } catch (ValidationException | StorageException ex) {
            showFeedback("Unable to restore consumer: " + ex.getMessage(), true);
        }
    }

    private void updateSummaryCount(int count) {
        String label = activeFilter == ConsumerStatus.ACTIVE ? "active" : "archived";
        String noun = count == 1 ? "consumer" : "consumers";
        summaryCountLabel.setText(count + " " + label + " " + noun);
    }

    private void updateTablePlaceholder() {
        String query = searchField.getText() == null ? "" : searchField.getText().trim();
        String message;
        if (!query.isEmpty()) {
            message = "No " + activeFilter.name().toLowerCase() + " consumers match \"" + query + "\".";
        } else if (activeFilter == ConsumerStatus.ACTIVE) {
            message = "No active consumers registered yet. Click \"+ Add Consumer\" to register a household.";
        } else {
            message = "No archived consumers.";
        }
        Label placeholder = new Label(message);
        placeholder.getStyleClass().add("form-helper");
        consumerTable.setPlaceholder(placeholder);
    }

    private void showFeedback(String message, boolean isError) {
        feedbackLabel.setText(message);
        feedbackLabel.getStyleClass().removeAll("settings-status-success", "settings-status-error");
        feedbackLabel.getStyleClass().add(isError ? "settings-status-error" : "settings-status-success");
        feedbackLabel.setVisible(true);
        feedbackLabel.setManaged(true);
    }

    private Window ownerWindow() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private record ConsumerRow(Consumer consumer, List<UtilityAssignment> activeUtilities) {
    }
}
