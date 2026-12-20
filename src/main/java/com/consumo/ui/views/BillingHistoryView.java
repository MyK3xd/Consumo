package com.consumo.ui.views;

import com.consumo.model.ElectricityBillStatus;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.navigation.NavDestination;
import com.consumo.service.AppSettingsService;
import com.consumo.service.ElectricityBillingService;
import com.consumo.service.StatementPdfExportService;
import com.consumo.service.WaterBillingService;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Unified read-only Billing History view displaying previously finalized Water and Electricity
 * billing cycles, immutable historical snapshots, and ready-to-print PDF statement generation.
 */
public final class BillingHistoryView extends VBox {

    private enum UtilityFilter {
        ALL, WATER, ELECTRICITY
    }

    private record HistoryEntry(
            UtilityType utilityType,
            String billId,
            String billingPeriodLabel,
            LocalDate previousReadingDate,
            LocalDate currentReadingDate,
            LocalDate finalizedDate,
            BigDecimal providerSubtotal,
            BigDecimal totalHouseholdCollections,
            BigDecimal ownerRemainingResponsibility,
            BigDecimal excessCollections,
            int statementCount,
            String statusDisplay,
            boolean finalized,
            WaterBillingCycle waterCycle,
            ElectricityBillingCycle electricityCycle
    ) {
        static HistoryEntry fromWater(WaterBillingCycle c) {
            return new HistoryEntry(
                    UtilityType.WATER,
                    c.billId(),
                    c.billingPeriodLabel(),
                    c.previousReadingDate(),
                    c.currentReadingDate(),
                    c.finalizedDate(),
                    c.providerBill().providerSubtotal(),
                    c.reconciliation().totalHouseholdCollections(),
                    c.reconciliation().ownerRemainingResponsibility(),
                    c.reconciliation().excessCollections(),
                    c.householdStatements().size(),
                    c.status() == WaterBillStatus.FINALIZED ? "Finalized" : c.status().name(),
                    c.status() == WaterBillStatus.FINALIZED,
                    c,
                    null
            );
        }

        static HistoryEntry fromElectricity(ElectricityBillingCycle c) {
            return new HistoryEntry(
                    UtilityType.ELECTRICITY,
                    c.billId(),
                    c.billingPeriodLabel(),
                    c.previousReadingDate(),
                    c.currentReadingDate(),
                    c.finalizedDate(),
                    c.providerBill().providerSubtotal(),
                    c.reconciliation().totalHouseholdCollections(),
                    c.reconciliation().ownerRemainingResponsibility(),
                    c.reconciliation().excessCollections(),
                    c.householdStatements().size(),
                    c.status() == ElectricityBillStatus.FINALIZED ? "Finalized" : c.status().name(),
                    c.status() == ElectricityBillStatus.FINALIZED,
                    null,
                    c
            );
        }

        boolean hasExcess() {
            return excessCollections.compareTo(BigDecimal.ZERO) > 0;
        }
    }

    private final WaterBillingService waterBillingService;
    private final ElectricityBillingService electricityBillingService;
    private final StatementPdfExportService statementPdfExportService;
    private final AppSettingsService appSettingsService;
    private final ThemeManager themeManager;

    private final TextField searchField = new TextField();
    private final Label countLabel = new Label();
    private final Label feedbackLabel = new Label();
    private final TableView<HistoryEntry> historyTable = new TableView<>();
    private UtilityFilter activeFilter = UtilityFilter.ALL;

    public BillingHistoryView(WaterBillingService waterBillingService, ThemeManager themeManager) {
        this(waterBillingService, null, null, null, themeManager);
    }

    public BillingHistoryView(
            WaterBillingService waterBillingService,
            StatementPdfExportService statementPdfExportService,
            AppSettingsService appSettingsService,
            ThemeManager themeManager
    ) {
        this(waterBillingService, null, statementPdfExportService, appSettingsService, themeManager);
    }

    public BillingHistoryView(
            WaterBillingService waterBillingService,
            ElectricityBillingService electricityBillingService,
            StatementPdfExportService statementPdfExportService,
            AppSettingsService appSettingsService,
            ThemeManager themeManager
    ) {
        this.waterBillingService = Objects.requireNonNull(
                waterBillingService,
                "WaterBillingService must not be null."
        );
        this.electricityBillingService = electricityBillingService;
        this.statementPdfExportService = statementPdfExportService;
        this.appSettingsService = appSettingsService;
        this.themeManager = Objects.requireNonNull(themeManager, "ThemeManager must not be null.");

        getStyleClass().add("page-container");
        setFillWidth(true);

        HBox header = buildHeader();
        HBox toolbar = buildToolbar();

        feedbackLabel.setWrapText(true);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);

        configureTable();
        VBox.setVgrow(historyTable, Priority.ALWAYS);

        getChildren().addAll(header, toolbar, feedbackLabel, historyTable);
        refresh();
    }

    /**
     * Reloads finalized Water and Electricity billing cycles from their services.
     */
    public void refresh() {
        try {
            String query = searchField.getText();
            List<HistoryEntry> entries = new ArrayList<>();

            if (activeFilter == UtilityFilter.ALL || activeFilter == UtilityFilter.WATER) {
                for (WaterBillingCycle c : waterBillingService.searchFinalizedBills(query)) {
                    entries.add(HistoryEntry.fromWater(c));
                }
            }
            if (electricityBillingService != null
                    && (activeFilter == UtilityFilter.ALL || activeFilter == UtilityFilter.ELECTRICITY)) {
                for (ElectricityBillingCycle c : electricityBillingService.searchFinalizedBills(query)) {
                    entries.add(HistoryEntry.fromElectricity(c));
                }
            }

            entries.sort(Comparator
                    .comparing(HistoryEntry::finalizedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(HistoryEntry::currentReadingDate, Comparator.reverseOrder())
                    .thenComparing(HistoryEntry::billId, Comparator.reverseOrder()));

            historyTable.getItems().setAll(entries);
            updateCount(entries.size());
            updatePlaceholder();
            feedbackLabel.setVisible(false);
            feedbackLabel.setManaged(false);
        } catch (StorageException ex) {
            showError("Unable to load billing history: " + ex.getMessage());
        }
    }

    private HBox buildHeader() {
        Label title = new Label(NavDestination.BILLING_HISTORY.getLabel());
        title.getStyleClass().add("page-title");

        Label subtitle = new Label(NavDestination.BILLING_HISTORY.getSubtitle());
        subtitle.getStyleClass().add("page-subtitle");

        VBox titleBox = new VBox(4, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("settings-button-secondary");
        refreshBtn.setOnAction(event -> refresh());

        HBox header = new HBox(16, titleBox, spacer, refreshBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("page-header");
        return header;
    }

    private HBox buildToolbar() {
        searchField.setPromptText("Search by Bill ID, billing period, provider, or household...");
        searchField.getStyleClass().add("search-input");
        searchField.setPrefWidth(320);
        searchField.textProperty().addListener((obs, oldVal, newVal) -> refresh());

        HBox filterGroup = new HBox();
        if (electricityBillingService != null) {
            ToggleGroup tg = new ToggleGroup();
            ToggleButton allBtn = new ToggleButton("All");
            ToggleButton waterBtn = new ToggleButton("Water");
            ToggleButton elecBtn = new ToggleButton("Electricity");

            allBtn.setToggleGroup(tg);
            waterBtn.setToggleGroup(tg);
            elecBtn.setToggleGroup(tg);
            allBtn.setSelected(true);

            allBtn.getStyleClass().addAll("filter-toggle", "filter-toggle-left");
            waterBtn.getStyleClass().add("filter-toggle");
            elecBtn.getStyleClass().addAll("filter-toggle", "filter-toggle-right");

            tg.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
                if (newToggle == null) {
                    oldToggle.setSelected(true);
                    return;
                }
                if (newToggle == waterBtn) {
                    activeFilter = UtilityFilter.WATER;
                } else if (newToggle == elecBtn) {
                    activeFilter = UtilityFilter.ELECTRICITY;
                } else {
                    activeFilter = UtilityFilter.ALL;
                }
                refresh();
            });
            filterGroup.getChildren().addAll(allBtn, waterBtn, elecBtn);
            filterGroup.setAlignment(Pos.CENTER_LEFT);
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        countLabel.getStyleClass().add("settings-path-text");

        HBox toolbar = electricityBillingService != null
                ? new HBox(12, searchField, filterGroup, spacer, countLabel)
                : new HBox(12, searchField, spacer, countLabel);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        return toolbar;
    }

    private void configureTable() {
        historyTable.getStyleClass().add("consumo-table");
        historyTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        historyTable.setRowFactory(tv -> {
            TableRow<HistoryEntry> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    openSnapshot(row.getItem());
                }
            });
            return row;
        });

        TableColumn<HistoryEntry, String> idCol = new TableColumn<>("Bill ID");
        idCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().billId()));
        idCol.setMinWidth(78);
        idCol.setMaxWidth(92);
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

        TableColumn<HistoryEntry, UtilityType> utilityCol = new TableColumn<>("Utility");
        utilityCol.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().utilityType()));
        utilityCol.setMinWidth(95);
        utilityCol.setMaxWidth(112);
        utilityCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(UtilityType type, boolean empty) {
                super.updateItem(type, empty);
                if (empty || type == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label pill = new Label(type == UtilityType.ELECTRICITY ? "Electricity" : "Water");
                pill.getStyleClass().add("utility-pill");
                setGraphic(pill);
                setText(null);
            }
        });

        TableColumn<HistoryEntry, String> periodCol = new TableColumn<>("Billing Period");
        periodCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().billingPeriodLabel()));
        periodCol.setMinWidth(98);

        TableColumn<HistoryEntry, String> datesCol = new TableColumn<>("Reading Dates");
        datesCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().previousReadingDate() + " to " + data.getValue().currentReadingDate()
        ));
        datesCol.setMinWidth(175);

        TableColumn<HistoryEntry, String> subtotalCol = new TableColumn<>("Provider Subtotal");
        subtotalCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                "₱" + data.getValue().providerSubtotal().toPlainString()
        ));
        subtotalCol.setMinWidth(115);

        TableColumn<HistoryEntry, String> collectionsCol = new TableColumn<>("Collections");
        collectionsCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                "₱" + data.getValue().totalHouseholdCollections().toPlainString()
        ));
        collectionsCol.setMinWidth(105);

        TableColumn<HistoryEntry, String> ownerCol = new TableColumn<>("Owner Share");
        ownerCol.setCellValueFactory(data -> {
            HistoryEntry e = data.getValue();
            String text = e.hasExcess()
                    ? "₱0.00 (+₱" + e.excessCollections().toPlainString() + " surplus)"
                    : "₱" + e.ownerRemainingResponsibility().toPlainString();
            return new ReadOnlyStringWrapper(text);
        });
        ownerCol.setMinWidth(125);

        TableColumn<HistoryEntry, String> statementsCol = new TableColumn<>("Statements");
        statementsCol.setCellValueFactory(data -> {
            int count = data.getValue().statementCount();
            return new ReadOnlyStringWrapper(count + (count == 1 ? " household" : " households"));
        });
        statementsCol.setMinWidth(95);

        TableColumn<HistoryEntry, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusDisplay()));
        statusCol.setMinWidth(90);
        statusCol.setMaxWidth(104);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label badge = new Label(status);
                badge.getStyleClass().add("status-pill-active");
                setGraphic(badge);
                setText(null);
            }
        });

        TableColumn<HistoryEntry, HistoryEntry> actionsCol = new TableColumn<>("Actions");
        actionsCol.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        actionsCol.setSortable(false);
        actionsCol.setMinWidth(statementPdfExportService != null ? 186 : 96);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(HistoryEntry entry, boolean empty) {
                super.updateItem(entry, empty);
                if (empty || entry == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Button openBtn = new Button("Open");
                openBtn.getStyleClass().add("table-action-button");
                openBtn.setMinWidth(Region.USE_PREF_SIZE);
                openBtn.setOnAction(event -> openSnapshot(entry));

                if (statementPdfExportService != null && entry.finalized()) {
                    Button pdfBtn = new Button("Generate PDF");
                    pdfBtn.getStyleClass().add("table-action-accent");
                    pdfBtn.setMinWidth(Region.USE_PREF_SIZE);
                    pdfBtn.setOnAction(event -> handleGeneratePdf(ownerWindow(), entry));

                    HBox buttons = new HBox(6, openBtn, pdfBtn);
                    buttons.setAlignment(Pos.CENTER_LEFT);
                    setGraphic(buttons);
                } else {
                    setGraphic(openBtn);
                }
                setText(null);
            }
        });

        historyTable.getColumns().setAll(List.of(
                idCol,
                utilityCol,
                periodCol,
                datesCol,
                subtotalCol,
                collectionsCol,
                ownerCol,
                statementsCol,
                statusCol,
                actionsCol
        ));
    }

    private void openSnapshot(HistoryEntry entry) {
        java.util.function.Consumer<Window> pdfHandler = statementPdfExportService == null
                ? null
                : dialogWindow -> handleGeneratePdf(dialogWindow, entry);

        if (entry.waterCycle() != null) {
            WaterBillingDialogs.showFinalizedBillSnapshotDialog(
                    ownerWindow(),
                    themeManager,
                    entry.waterCycle(),
                    waterBillingService.getReadingCorrectionsForBill(entry.billId()),
                    pdfHandler
            );
        } else if (entry.electricityCycle() != null && electricityBillingService != null) {
            ElectricityBillingDialogs.showFinalizedBillSnapshotDialog(
                    ownerWindow(),
                    themeManager,
                    entry.electricityCycle(),
                    electricityBillingService.getReadingCorrectionsForBill(entry.billId()),
                    pdfHandler
            );
        }
    }

    private void handleGeneratePdf(Window owner, HistoryEntry entry) {
        if (entry.waterCycle() != null) {
            StatementPdfExportWorkflow.runExport(
                    owner,
                    themeManager,
                    statementPdfExportService,
                    appSettingsService,
                    entry.waterCycle(),
                    this::showSuccess,
                    this::showError
            );
        } else if (entry.electricityCycle() != null) {
            StatementPdfExportWorkflow.runElectricityExport(
                    owner,
                    themeManager,
                    statementPdfExportService,
                    appSettingsService,
                    entry.electricityCycle(),
                    this::showSuccess,
                    this::showError
            );
        }
    }

    private void updateCount(int count) {
        String noun = count == 1 ? "finalized billing cycle" : "finalized billing cycles";
        countLabel.setText(count + " " + noun);
    }

    private void updatePlaceholder() {
        String query = searchField.getText() == null ? "" : searchField.getText().trim();
        String msg = query.isEmpty()
                ? "No finalized billing cycles yet. Finalize a Water or Electricity bill under Bill Generation to view it here."
                : "No billing cycles match \"" + query + "\".";
        Label placeholder = new Label(msg);
        placeholder.getStyleClass().add("form-helper");
        historyTable.setPlaceholder(placeholder);
    }

    private void showSuccess(String message) {
        feedbackLabel.setText(message);
        feedbackLabel.getStyleClass().removeAll("settings-status-success", "settings-status-error");
        feedbackLabel.getStyleClass().add("settings-status-success");
        feedbackLabel.setVisible(true);
        feedbackLabel.setManaged(true);
    }

    private void showError(String message) {
        feedbackLabel.setText(message);
        feedbackLabel.getStyleClass().removeAll("settings-status-success", "settings-status-error");
        feedbackLabel.getStyleClass().add("settings-status-error");
        feedbackLabel.setVisible(true);
        feedbackLabel.setManaged(true);
    }

    private Window ownerWindow() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
