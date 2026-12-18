package com.consumo.ui.views;

import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.navigation.NavDestination;
import com.consumo.service.AppSettingsService;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;
import java.util.Objects;

/**
 * Read-only Billing History view displaying previously finalized water billing cycles
 * and their immutable historical household statements.
 */
public final class BillingHistoryView extends VBox {

    private final WaterBillingService waterBillingService;
    private final StatementPdfExportService statementPdfExportService;
    private final AppSettingsService appSettingsService;
    private final ThemeManager themeManager;

    private final TextField searchField = new TextField();
    private final Label countLabel = new Label();
    private final Label feedbackLabel = new Label();
    private final TableView<WaterBillingCycle> historyTable = new TableView<>();

    public BillingHistoryView(WaterBillingService waterBillingService, ThemeManager themeManager) {
        this(waterBillingService, null, null, themeManager);
    }

    public BillingHistoryView(
            WaterBillingService waterBillingService,
            StatementPdfExportService statementPdfExportService,
            AppSettingsService appSettingsService,
            ThemeManager themeManager
    ) {
        this.waterBillingService = Objects.requireNonNull(
                waterBillingService,
                "WaterBillingService must not be null."
        );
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
     * Reloads finalized billing cycles from {@link WaterBillingService}.
     */
    public void refresh() {
        try {
            List<WaterBillingCycle> cycles = waterBillingService.searchFinalizedBills(searchField.getText());
            historyTable.getItems().setAll(cycles);
            updateCount(cycles.size());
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
        searchField.setPromptText("Search by Bill ID, billing period, or household...");
        searchField.getStyleClass().add("search-input");
        searchField.setPrefWidth(320);
        searchField.textProperty().addListener((obs, oldVal, newVal) -> refresh());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        countLabel.getStyleClass().add("settings-path-text");

        HBox toolbar = new HBox(12, searchField, spacer, countLabel);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        return toolbar;
    }

    private void configureTable() {
        historyTable.getStyleClass().add("consumo-table");
        historyTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        historyTable.setRowFactory(tv -> {
            TableRow<WaterBillingCycle> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    openSnapshot(row.getItem());
                }
            });
            return row;
        });

        TableColumn<WaterBillingCycle, String> idCol = new TableColumn<>("Bill ID");
        idCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().billId()));
        idCol.setMinWidth(82);
        idCol.setMaxWidth(96);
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

        TableColumn<WaterBillingCycle, String> periodCol = new TableColumn<>("Billing Period");
        periodCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().billingPeriodLabel()));
        periodCol.setMinWidth(105);

        TableColumn<WaterBillingCycle, String> datesCol = new TableColumn<>("Reading Dates");
        datesCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().previousReadingDate() + " to " + data.getValue().currentReadingDate()
        ));
        datesCol.setMinWidth(185);

        TableColumn<WaterBillingCycle, String> subtotalCol = new TableColumn<>("Provider Subtotal");
        subtotalCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                "₱" + data.getValue().providerBill().providerSubtotal().toPlainString()
        ));
        subtotalCol.setMinWidth(120);

        TableColumn<WaterBillingCycle, String> collectionsCol = new TableColumn<>("Collections");
        collectionsCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                "₱" + data.getValue().reconciliation().totalHouseholdCollections().toPlainString()
        ));
        collectionsCol.setMinWidth(110);

        TableColumn<WaterBillingCycle, String> ownerCol = new TableColumn<>("Owner Share");
        ownerCol.setCellValueFactory(data -> {
            var rec = data.getValue().reconciliation();
            String text = rec.hasExcessCollections()
                    ? "₱0.00 (+₱" + rec.excessCollections().toPlainString() + " excess)"
                    : "₱" + rec.ownerRemainingResponsibility().toPlainString();
            return new ReadOnlyStringWrapper(text);
        });
        ownerCol.setMinWidth(125);

        TableColumn<WaterBillingCycle, String> statementsCol = new TableColumn<>("Statements");
        statementsCol.setCellValueFactory(data -> {
            int count = data.getValue().householdStatements().size();
            return new ReadOnlyStringWrapper(count + (count == 1 ? " household" : " households"));
        });
        statementsCol.setMinWidth(98);

        TableColumn<WaterBillingCycle, WaterBillStatus> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().status()));
        statusCol.setMinWidth(95);
        statusCol.setMaxWidth(110);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(WaterBillStatus status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label badge = new Label(status == WaterBillStatus.FINALIZED ? "Finalized" : status.name());
                badge.getStyleClass().add("status-pill-active");
                setGraphic(badge);
                setText(null);
            }
        });

        TableColumn<WaterBillingCycle, WaterBillingCycle> actionsCol = new TableColumn<>("Actions");
        actionsCol.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        actionsCol.setSortable(false);
        actionsCol.setMinWidth(statementPdfExportService != null ? 186 : 96);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(WaterBillingCycle cycle, boolean empty) {
                super.updateItem(cycle, empty);
                if (empty || cycle == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Button openBtn = new Button("Open");
                openBtn.getStyleClass().add("table-action-button");
                openBtn.setMinWidth(Region.USE_PREF_SIZE);
                openBtn.setOnAction(event -> openSnapshot(cycle));

                if (statementPdfExportService != null && cycle.status() == WaterBillStatus.FINALIZED) {
                    Button pdfBtn = new Button("Generate PDF");
                    pdfBtn.getStyleClass().add("table-action-accent");
                    pdfBtn.setMinWidth(Region.USE_PREF_SIZE);
                    pdfBtn.setOnAction(event -> handleGeneratePdf(ownerWindow(), cycle));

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

    private void openSnapshot(WaterBillingCycle cycle) {
        java.util.function.Consumer<Window> pdfHandler = statementPdfExportService == null
                ? null
                : dialogWindow -> handleGeneratePdf(dialogWindow, cycle);
        WaterBillingDialogs.showFinalizedBillSnapshotDialog(
                ownerWindow(),
                themeManager,
                cycle,
                waterBillingService.getReadingCorrectionsForBill(cycle.billId()),
                pdfHandler
        );
    }

    private void handleGeneratePdf(Window owner, WaterBillingCycle cycle) {
        StatementPdfExportWorkflow.runExport(
                owner,
                themeManager,
                statementPdfExportService,
                appSettingsService,
                cycle,
                this::showSuccess,
                this::showError
        );
    }

    private void updateCount(int count) {
        String noun = count == 1 ? "finalized billing cycle" : "finalized billing cycles";
        countLabel.setText(count + " " + noun);
    }

    private void updatePlaceholder() {
        String query = searchField.getText() == null ? "" : searchField.getText().trim();
        String msg = query.isEmpty()
                ? "No finalized billing cycles yet. Finalize a bill under Bill Generation → Water Billing to view it here."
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
