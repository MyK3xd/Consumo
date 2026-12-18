package com.consumo.ui.views;

import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.CarriedReading;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.WaterBillingCycle;
import com.consumo.service.AppSettingsService;
import com.consumo.service.ValidationException;
import com.consumo.service.WaterBillingFormState;
import com.consumo.service.WaterBillingRequest;
import com.consumo.service.WaterBillingService;
import com.consumo.service.WaterRateService;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Water Billing workspace displayed under Bill Generation -> Water Billing.
 * Delegates all validation, calculations, and persistence strictly to the service layer.
 */
final class WaterBillingPane extends ScrollPane {

    private final WaterRateService waterRateService;
    private final WaterBillingService waterBillingService;
    private final AppSettingsService appSettingsService;
    private final ThemeManager themeManager;

    private final Label defaultRateLabel = new Label();
    private final TextField periodField = new TextField(YearMonth.now().toString());
    private final DatePicker prevDatePicker = new DatePicker();
    private final DatePicker currDatePicker = new DatePicker();
    private final TextField rateOverrideField = new TextField();

    private final TextField mainPrevField = new TextField();
    private final TextField mainCurrField = new TextField();
    private final Label mainCorrectionPrompt = new Label();
    private final TextField mainCorrectionReasonField = new TextField();
    private final HBox mainCorrectionRow = new HBox(10);
    private final Label carryForwardInfoLabel = new Label();

    private final VBox submetersContainer = new VBox(8);
    private final List<SubmeterRowControls> submeterControls = new ArrayList<>();

    private CarriedForwardReadings activeCarryForward = CarriedForwardReadings.disabled();
    private BigDecimal autoFilledMainReading = null;
    private LocalDate autoFilledPrevDate = null;
    private String lastSyncedDefaultProvider = null;

    private final TextField providerNameField = new TextField();
    private final TextField basicChargesField = new TextField("0.00");
    private final TextField envChargesField = new TextField("0.00");
    private final TextField sewerChargeField = new TextField("0.00");
    private final TextField scDiscountField = new TextField("0.00");
    private final TextField vatField = new TextField("0.00");
    private final TextField providerSubtotalField = new TextField("0.00");
    private final Label calculatedBreakdownLabel = new Label("Calculated Breakdown: ₱0.00");
    private final Label subtotalDiscrepancyLabel = new Label();
    private final VBox providerItemsListBox = new VBox(6);

    private final CheckBox allocateEnvCheck = new CheckBox("Allocate Environmental Charges to selected households (Consumption-based)");
    private final FlowPane envParticipantsBox = new FlowPane(14, 8);
    private final List<CheckBox> envParticipantChecks = new ArrayList<>();

    private final VBox customChargesListBox = new VBox(6);
    private final WaterBillingFormState formState = new WaterBillingFormState();

    private final Label feedbackLabel = new Label();
    private final VBox previewCard = new VBox(12);
    private final VBox finalizedBillsBox = new VBox(8);

    private List<Consumer> eligibleConsumers = List.of();

    WaterBillingPane(
            WaterRateService waterRateService,
            WaterBillingService waterBillingService,
            AppSettingsService appSettingsService,
            ThemeManager themeManager
    ) {
        this.waterRateService = Objects.requireNonNull(waterRateService, "WaterRateService must not be null.");
        this.waterBillingService = Objects.requireNonNull(waterBillingService, "WaterBillingService must not be null.");
        this.appSettingsService = Objects.requireNonNull(appSettingsService, "AppSettingsService must not be null.");
        this.themeManager = Objects.requireNonNull(themeManager, "ThemeManager must not be null.");

        getStyleClass().add("page-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        feedbackLabel.setWrapText(true);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);

        previewCard.getStyleClass().add("billing-section");
        previewCard.setMaxWidth(Double.MAX_VALUE);
        previewCard.setVisible(false);
        previewCard.setManaged(false);

        VBox container = new VBox(18,
                buildRateAndPeriodCard(),
                buildMetersCard(),
                buildProviderBillCard(),
                buildAdditionalChargesCard(),
                buildActionsRow(),
                feedbackLabel,
                previewCard,
                buildFinalizedBillsCard()
        );
        container.setPadding(new Insets(4, 12, 24, 0));
        container.setFillWidth(true);
        container.setMaxWidth(Double.MAX_VALUE);

        setContent(container);
        refresh();
    }

    void refresh() {
        updateDefaultRateDisplay();
        syncDefaultProviderName(false);
        activeCarryForward = waterBillingService.resolveCarriedForwardReadings();
        applyPreviousReadingDateCarryForward(false);
        applyMainMeterCarryForward(false);
        reloadEligibleConsumers(false);
        refreshFinalizedBillsList();
        updateProviderBreakdownPreview();
    }

    private VBox buildRateAndPeriodCard() {
        Label title = new Label("Billing Cycle & Water Rate");
        title.getStyleClass().add("settings-section-title");

        defaultRateLabel.getStyleClass().add("utility-pill");

        Button manageRateBtn = new Button("Manage Default Rate & History");
        manageRateBtn.getStyleClass().add("settings-button-secondary");
        manageRateBtn.setOnAction(event -> {
            if (WaterBillingDialogs.showWaterRateDialog(ownerWindow(), themeManager, waterRateService)) {
                updateDefaultRateDisplay();
                showFeedback("Default water rate updated.", false);
            }
        });

        HBox rateBar = new HBox(12, formLabel("Default Rate:"), defaultRateLabel, manageRateBtn);
        rateBar.setAlignment(Pos.CENTER_LEFT);

        periodField.getStyleClass().add("form-input");
        periodField.setPromptText("e.g., 2026-12");
        periodField.setMaxWidth(Double.MAX_VALUE);

        rateOverrideField.getStyleClass().add("form-input");
        rateOverrideField.setPromptText("Optional (leave blank for default)");
        rateOverrideField.setMaxWidth(Double.MAX_VALUE);

        prevDatePicker.setMaxWidth(Double.MAX_VALUE);
        prevDatePicker.setEditable(false);
        prevDatePicker.setPromptText("Select previous reading date");
        currDatePicker.setMaxWidth(Double.MAX_VALUE);
        currDatePicker.setEditable(false);
        currDatePicker.setPromptText("Select current reading date");

        GridPane grid = buildResponsiveFourColumnGrid();
        grid.add(formLabel("Billing Period *"), 0, 0);
        grid.add(periodField, 1, 0);
        grid.add(formLabel("Cycle Rate Override (₱/m³)"), 2, 0);
        grid.add(rateOverrideField, 3, 0);
        grid.add(formLabel("Previous Reading Date *"), 0, 1);
        grid.add(prevDatePicker, 1, 1);
        grid.add(formLabel("Current Reading Date *"), 2, 1);
        grid.add(currDatePicker, 3, 1);

        Label note = new Label("Main meter and all household submeters share the same reading dates for each billing cycle.");
        note.getStyleClass().add("form-helper");
        note.setWrapText(true);

        VBox card = new VBox(12, title, rateBar, grid, note);
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private VBox buildMetersCard() {
        Label title = new Label("Water Meter Readings");
        title.getStyleClass().add("settings-section-title");

        mainPrevField.getStyleClass().add("form-input");
        mainPrevField.setPromptText("Enter previous reading");
        mainPrevField.setMaxWidth(Double.MAX_VALUE);
        mainCurrField.getStyleClass().add("form-input");
        mainCurrField.setPromptText("Enter current reading");
        mainCurrField.setMaxWidth(Double.MAX_VALUE);

        carryForwardInfoLabel.getStyleClass().add("settings-status-success");
        carryForwardInfoLabel.setWrapText(true);
        carryForwardInfoLabel.setVisible(false);
        carryForwardInfoLabel.setManaged(false);

        mainCorrectionPrompt.getStyleClass().add("form-helper");
        mainCorrectionReasonField.getStyleClass().add("form-input");
        mainCorrectionReasonField.setPromptText("Reason for correcting auto-filled main meter previous reading *");
        mainCorrectionReasonField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(mainCorrectionReasonField, Priority.ALWAYS);

        mainCorrectionRow.getChildren().setAll(mainCorrectionPrompt, mainCorrectionReasonField);
        mainCorrectionRow.setAlignment(Pos.CENTER_LEFT);
        mainCorrectionRow.setVisible(false);
        mainCorrectionRow.setManaged(false);

        mainPrevField.textProperty().addListener((obs, oldVal, newVal) -> updateMainCorrectionVisibility());

        VBox mainPrevBox = labeledMeterInput("Previous Reading (m³)", mainPrevField);
        VBox mainCurrBox = labeledMeterInput("Current Reading (m³)", mainCurrField);

        GridPane mainGrid = new GridPane();
        mainGrid.setHgap(12);
        mainGrid.setVgap(8);
        mainGrid.setMaxWidth(Double.MAX_VALUE);
        ColumnConstraints meterLabelCol = new ColumnConstraints();
        meterLabelCol.setMinWidth(175);
        meterLabelCol.setPrefWidth(210);
        ColumnConstraints prevCol = new ColumnConstraints();
        prevCol.setHgrow(Priority.ALWAYS);
        prevCol.setFillWidth(true);
        ColumnConstraints currCol = new ColumnConstraints();
        currCol.setHgrow(Priority.ALWAYS);
        currCol.setFillWidth(true);
        mainGrid.getColumnConstraints().addAll(meterLabelCol, prevCol, currCol);

        mainGrid.add(formLabel("Main Meter"), 0, 0);
        mainGrid.add(mainPrevBox, 1, 0);
        mainGrid.add(mainCurrBox, 2, 0);

        Label subHeading = new Label("HOUSEHOLD SUBMETERS (OWNER EXCLUDED FROM HOUSEHOLD BILLING)");
        subHeading.getStyleClass().add("settings-group-label");

        VBox card = new VBox(12, title, carryForwardInfoLabel, mainGrid, mainCorrectionRow, subHeading, submetersContainer);
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private VBox buildProviderBillCard() {
        Label title = new Label("Provider Bill");
        title.getStyleClass().add("settings-section-title");

        Label desc = new Label(
                "Record the water service provider's bill breakdown and stated subtotal. "
                        + "Provider bill items and VAT apply only to owner reconciliation and are never automatically added to household statements."
        );
        desc.getStyleClass().add("settings-section-description");
        desc.setWrapText(true);

        providerNameField.getStyleClass().add("form-input");
        providerNameField.setPromptText("e.g., Laguna Water, Manila Water, Maynilad");
        providerNameField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(providerNameField, Priority.ALWAYS);

        Button saveDefaultProviderBtn = new Button("Save as Default");
        saveDefaultProviderBtn.getStyleClass().add("settings-button-secondary");
        saveDefaultProviderBtn.setMinWidth(Region.USE_PREF_SIZE);
        saveDefaultProviderBtn.setOnAction(event -> {
            try {
                appSettingsService.setDefaultWaterProviderName(providerNameField.getText());
                lastSyncedDefaultProvider = appSettingsService.getDefaultWaterProviderName();
                providerNameField.setText(lastSyncedDefaultProvider);
                showFeedback("Saved default water service provider as \"" + lastSyncedDefaultProvider + "\".", false);
            } catch (ValidationException | StorageException ex) {
                showFeedback(ex.getMessage(), true);
            }
        });

        HBox providerNameRow = new HBox(10, formLabel("Water Service Provider *"), providerNameField, saveDefaultProviderBtn);
        providerNameRow.setAlignment(Pos.CENTER_LEFT);

        basicChargesField.getStyleClass().add("form-input");
        basicChargesField.setMaxWidth(Double.MAX_VALUE);
        envChargesField.getStyleClass().add("form-input");
        envChargesField.setMaxWidth(Double.MAX_VALUE);
        sewerChargeField.getStyleClass().add("form-input");
        sewerChargeField.setMaxWidth(Double.MAX_VALUE);
        scDiscountField.getStyleClass().add("form-input");
        scDiscountField.setMaxWidth(Double.MAX_VALUE);
        vatField.getStyleClass().add("form-input");
        vatField.setMaxWidth(Double.MAX_VALUE);
        providerSubtotalField.getStyleClass().add("form-input");
        providerSubtotalField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(providerSubtotalField, Priority.ALWAYS);

        Button useCalculatedBtn = new Button("Use Calculated");
        useCalculatedBtn.getStyleClass().add("table-action-button");
        useCalculatedBtn.setMinWidth(Region.USE_PREF_SIZE);
        useCalculatedBtn.setOnAction(event -> {
            BigDecimal calc = tryCalculateBreakdownTotal();
            if (calc != null && calc.compareTo(BigDecimal.ZERO) >= 0) {
                providerSubtotalField.setText(calc.toPlainString());
                updateProviderBreakdownPreview();
            } else {
                showFeedback("Enter valid non-negative provider breakdown amounts first.", true);
            }
        });

        HBox subtotalBox = new HBox(8, providerSubtotalField, useCalculatedBtn);
        subtotalBox.setAlignment(Pos.CENTER_LEFT);
        subtotalBox.setMaxWidth(Double.MAX_VALUE);

        Runnable breakdownListener = this::updateProviderBreakdownPreview;
        basicChargesField.textProperty().addListener((o, a, b) -> breakdownListener.run());
        envChargesField.textProperty().addListener((o, a, b) -> breakdownListener.run());
        sewerChargeField.textProperty().addListener((o, a, b) -> breakdownListener.run());
        scDiscountField.textProperty().addListener((o, a, b) -> breakdownListener.run());
        vatField.textProperty().addListener((o, a, b) -> breakdownListener.run());
        providerSubtotalField.textProperty().addListener((o, a, b) -> breakdownListener.run());

        GridPane grid = buildResponsiveFourColumnGrid();
        grid.add(formLabel("Basic Charges (₱)"), 0, 0);
        grid.add(basicChargesField, 1, 0);
        grid.add(formLabel("Environmental Charges (₱)"), 2, 0);
        grid.add(envChargesField, 3, 0);
        grid.add(formLabel("Sewer Charge (₱)"), 0, 1);
        grid.add(sewerChargeField, 1, 1);
        grid.add(formLabel("S.C. Discount (₱)"), 2, 1);
        grid.add(scDiscountField, 3, 1);
        grid.add(formLabel("VAT (₱)"), 0, 2);
        grid.add(vatField, 1, 2);
        grid.add(formLabel("Provider Subtotal (₱) *"), 2, 2);
        grid.add(subtotalBox, 3, 2);

        Button addProviderItemBtn = new Button("+ Add Other Item");
        addProviderItemBtn.getStyleClass().add("settings-button-secondary");
        addProviderItemBtn.setMinWidth(Region.USE_PREF_SIZE);
        addProviderItemBtn.setOnAction(event -> {
            Optional<ProviderBillItem> created = WaterBillingDialogs.showProviderBillItemDialog(
                    ownerWindow(),
                    themeManager,
                    appSettingsService.getRememberedProviderItemDescriptions(),
                    null
            );
            if (created.isPresent()) {
                formState.addProviderBillItem(created.get());
                renderProviderItemsList();
                updateProviderBreakdownPreview();
            }
        });

        HBox itemsHeader = new HBox(12, formLabel("Other Provider Bill Items:"), addProviderItemBtn);
        itemsHeader.setAlignment(Pos.CENTER_LEFT);

        calculatedBreakdownLabel.getStyleClass().add("settings-path-text");
        subtotalDiscrepancyLabel.getStyleClass().add("settings-status-error");
        subtotalDiscrepancyLabel.setWrapText(true);
        subtotalDiscrepancyLabel.setVisible(false);
        subtotalDiscrepancyLabel.setManaged(false);

        renderProviderItemsList();

        VBox card = new VBox(
                12,
                title,
                desc,
                providerNameRow,
                grid,
                itemsHeader,
                providerItemsListBox,
                calculatedBreakdownLabel,
                subtotalDiscrepancyLabel
        );
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private void syncDefaultProviderName(boolean forceReplace) {
        String configuredDefault = appSettingsService.getDefaultWaterProviderName();
        boolean wasUnedited = providerNameField.getText() == null || providerNameField.getText().isBlank()
                || (lastSyncedDefaultProvider != null
                        && providerNameField.getText().trim().equals(lastSyncedDefaultProvider));
        lastSyncedDefaultProvider = configuredDefault;
        if (forceReplace || wasUnedited) {
            providerNameField.setText(configuredDefault);
        }
    }

    private void applyPreviousReadingDateCarryForward(boolean forceReplace) {
        if (!activeCarryForward.autoFillEnabled()) {
            if (autoFilledPrevDate != null && autoFilledPrevDate.equals(prevDatePicker.getValue())) {
                prevDatePicker.setValue(null);
            }
            autoFilledPrevDate = null;
            return;
        }
        Optional<LocalDate> carriedDate = activeCarryForward.previousReadingDate();
        if (carriedDate.isPresent()) {
            LocalDate targetDate = carriedDate.get();
            boolean wasUnedited = prevDatePicker.getValue() == null
                    || (autoFilledPrevDate != null && autoFilledPrevDate.equals(prevDatePicker.getValue()));
            autoFilledPrevDate = targetDate;
            if (forceReplace || wasUnedited) {
                prevDatePicker.setValue(targetDate);
            }
        } else {
            autoFilledPrevDate = null;
        }
    }

    private void renderProviderItemsList() {
        providerItemsListBox.getChildren().clear();
        List<ProviderBillItem> items = formState.getProviderBillItems();
        if (items.isEmpty()) {
            Label none = new Label("No custom provider bill items added.");
            none.getStyleClass().add("form-helper");
            providerItemsListBox.getChildren().add(none);
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            ProviderBillItem item = items.get(i);
            final int index = i;

            Label typeBadge = new Label(WaterBillingDialogs.formatProviderBillItemType(item.type()));
            typeBadge.getStyleClass().add(
                    item.type() == ProviderBillItemType.CHARGE ? "utility-pill" : "utility-pill-inactive"
            );

            String sign = item.type() == ProviderBillItemType.DEDUCTION ? "−₱" : "+₱";
            Label info = new Label(item.description() + "  •  " + sign + item.amount().toPlainString());
            info.getStyleClass().add("details-value");
            info.setWrapText(true);
            HBox.setHgrow(info, Priority.ALWAYS);

            Button editBtn = new Button("Edit");
            editBtn.getStyleClass().add("table-action-button");
            editBtn.setMinWidth(Region.USE_PREF_SIZE);
            editBtn.setOnAction(e -> {
                Optional<ProviderBillItem> updated = WaterBillingDialogs.showProviderBillItemDialog(
                        ownerWindow(),
                        themeManager,
                        appSettingsService.getRememberedProviderItemDescriptions(),
                        item
                );
                if (updated.isPresent()) {
                    formState.updateProviderBillItem(index, updated.get());
                    renderProviderItemsList();
                    updateProviderBreakdownPreview();
                }
            });

            Button removeBtn = new Button("Remove");
            removeBtn.getStyleClass().add("table-action-danger");
            removeBtn.setMinWidth(Region.USE_PREF_SIZE);
            removeBtn.setOnAction(e -> {
                formState.removeProviderBillItem(index);
                renderProviderItemsList();
                updateProviderBreakdownPreview();
            });

            HBox row = new HBox(10, typeBadge, info, editBtn, removeBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            providerItemsListBox.getChildren().add(row);
        }
    }

    private BigDecimal tryCalculateBreakdownTotal() {
        try {
            BigDecimal basic = parseOptionalDecimal(basicChargesField.getText(), "Basic Charges");
            BigDecimal env = parseOptionalDecimal(envChargesField.getText(), "Environmental Charges");
            BigDecimal sewer = parseOptionalDecimal(sewerChargeField.getText(), "Sewer Charge");
            BigDecimal scDiscount = parseOptionalDecimal(scDiscountField.getText(), "S.C. Discount");
            BigDecimal vat = parseOptionalDecimal(vatField.getText(), "VAT");
            if (basic.compareTo(BigDecimal.ZERO) < 0 || env.compareTo(BigDecimal.ZERO) < 0
                    || sewer.compareTo(BigDecimal.ZERO) < 0 || scDiscount.compareTo(BigDecimal.ZERO) < 0
                    || vat.compareTo(BigDecimal.ZERO) < 0) {
                return null;
            }
            BigDecimal total = basic.add(env).add(sewer).add(vat).subtract(scDiscount);
            for (ProviderBillItem item : formState.getProviderBillItems()) {
                total = total.add(item.signedAmount());
            }
            return total.setScale(2, java.math.RoundingMode.HALF_UP);
        } catch (ValidationException ex) {
            return null;
        }
    }

    private void updateProviderBreakdownPreview() {
        BigDecimal calc = tryCalculateBreakdownTotal();
        if (calc == null) {
            calculatedBreakdownLabel.setText("Calculated Breakdown: (enter valid non-negative numbers)");
            subtotalDiscrepancyLabel.setVisible(false);
            subtotalDiscrepancyLabel.setManaged(false);
            return;
        }
        calculatedBreakdownLabel.setText("Calculated Breakdown: ₱" + calc.toPlainString());

        String rawSub = providerSubtotalField.getText();
        if (rawSub == null || rawSub.isBlank()) {
            subtotalDiscrepancyLabel.setVisible(false);
            subtotalDiscrepancyLabel.setManaged(false);
            return;
        }
        try {
            BigDecimal enteredSubtotal = new BigDecimal(rawSub.trim()).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal diff = enteredSubtotal.subtract(calc).setScale(2, java.math.RoundingMode.HALF_UP);
            if (diff.compareTo(BigDecimal.ZERO) != 0) {
                String sign = diff.compareTo(BigDecimal.ZERO) > 0 ? "+" : "−";
                subtotalDiscrepancyLabel.setText(
                        "Note: Entered Provider Subtotal (₱" + enteredSubtotal.toPlainString()
                                + ") differs from Calculated Breakdown (₱" + calc.toPlainString()
                                + ") by " + sign + "₱" + diff.abs().toPlainString()
                                + ". Your entered Provider Subtotal will be preserved for reconciliation."
                );
                subtotalDiscrepancyLabel.setVisible(true);
                subtotalDiscrepancyLabel.setManaged(true);
            } else {
                subtotalDiscrepancyLabel.setVisible(false);
                subtotalDiscrepancyLabel.setManaged(false);
            }
        } catch (NumberFormatException ex) {
            subtotalDiscrepancyLabel.setVisible(false);
            subtotalDiscrepancyLabel.setManaged(false);
        }
    }

    private VBox buildAdditionalChargesCard() {
        Label title = new Label("Additional Charges & Environmental Charge Allocation");
        title.getStyleClass().add("settings-section-title");

        allocateEnvCheck.getStyleClass().add("form-checkbox");
        allocateEnvCheck.setWrapText(true);
        envParticipantsBox.setPadding(new Insets(0, 0, 0, 22));
        envParticipantsBox.disableProperty().bind(allocateEnvCheck.selectedProperty().not());

        Button addCustomBtn = new Button("+ Add Additional Charge");
        addCustomBtn.getStyleClass().add("settings-button-secondary");
        addCustomBtn.setOnAction(event -> {
            if (eligibleConsumers.isEmpty()) {
                showFeedback("Register at least one active Water consumer before adding charges.", true);
                return;
            }
            Optional<AdditionalChargeInput> added = WaterBillingDialogs.showAddAdditionalChargeDialog(
                    ownerWindow(), themeManager, eligibleConsumers
            );
            if (added.isPresent()) {
                formState.addCustomCharge(added.get());
                renderCustomChargesList();
            }
        });

        HBox customHeader = new HBox(12, formLabel("Other Additional Charges:"), addCustomBtn);
        customHeader.setAlignment(Pos.CENTER_LEFT);

        renderCustomChargesList();

        VBox card = new VBox(12, title, allocateEnvCheck, envParticipantsBox, customHeader, customChargesListBox);
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private HBox buildActionsRow() {
        Button previewBtn = new Button("Calculate Preview");
        previewBtn.getStyleClass().add("settings-button-secondary");
        previewBtn.setOnAction(event -> handlePreview());

        Button finalizeBtn = new Button("Finalize & Save Bill");
        finalizeBtn.getStyleClass().add("settings-button-primary");
        finalizeBtn.setOnAction(event -> handleFinalize());

        Button resetBtn = new Button("Clear Inputs");
        resetBtn.getStyleClass().add("settings-button-secondary");
        resetBtn.setOnAction(event -> resetForm());

        HBox row = new HBox(10, previewBtn, finalizeBtn, resetBtn);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private VBox buildFinalizedBillsCard() {
        Label title = new Label("Finalized Water Billing Snapshots");
        title.getStyleClass().add("settings-section-title");

        Label desc = new Label("Finalized bills preserve immutable historical snapshots of readings, rates, charges, statements, and reconciliation.");
        desc.getStyleClass().add("settings-section-description");
        desc.setWrapText(true);

        VBox card = new VBox(12, title, desc, finalizedBillsBox);
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private void applyMainMeterCarryForward(boolean forceReplace) {
        if (!activeCarryForward.autoFillEnabled()) {
            carryForwardInfoLabel.setVisible(false);
            carryForwardInfoLabel.setManaged(false);
            if (autoFilledMainReading != null && matchesReadingText(mainPrevField.getText(), autoFilledMainReading)) {
                mainPrevField.clear();
            }
            autoFilledMainReading = null;
            mainCorrectionReasonField.clear();
            updateMainCorrectionVisibility();
            return;
        }

        if (activeCarryForward.mainMeterReading().isPresent()) {
            BigDecimal latestMain = activeCarryForward.mainMeterReading().get();
            carryForwardInfoLabel.setText(
                    "Auto-fill ON: Previous readings and reading date carried forward from "
                            + activeCarryForward.sourceBillId()
                            + " (" + activeCarryForward.latestReadingDate()
                            + "). Enter current readings and current date; editing a carried-forward previous reading requires a reason."
            );
            carryForwardInfoLabel.setVisible(true);
            carryForwardInfoLabel.setManaged(true);

            boolean wasUnedited = mainPrevField.getText() == null || mainPrevField.getText().isBlank()
                    || (autoFilledMainReading != null && matchesReadingText(mainPrevField.getText(), autoFilledMainReading));
            autoFilledMainReading = latestMain;
            if (forceReplace || wasUnedited) {
                mainPrevField.setText(latestMain.stripTrailingZeros().toPlainString());
                mainCorrectionReasonField.clear();
            }
            updateMainCorrectionVisibility();
        } else {
            carryForwardInfoLabel.setText(
                    "Auto-fill ON: No finalized water billing cycle yet. Enter initial previous and current readings."
            );
            carryForwardInfoLabel.setVisible(true);
            carryForwardInfoLabel.setManaged(true);
            autoFilledMainReading = null;
            mainCorrectionReasonField.clear();
            updateMainCorrectionVisibility();
        }
    }

    private void updateMainCorrectionVisibility() {
        boolean modified = isManuallyModified(mainPrevField.getText(), autoFilledMainReading);
        if (modified && autoFilledMainReading != null) {
            mainCorrectionPrompt.setText("Auto-filled: " + autoFilledMainReading.stripTrailingZeros().toPlainString() + " m³ — Correction reason *:");
            mainCorrectionRow.setVisible(true);
            mainCorrectionRow.setManaged(true);
        } else {
            mainCorrectionRow.setVisible(false);
            mainCorrectionRow.setManaged(false);
        }
    }

    private void reloadEligibleConsumers(boolean forceCarryForwardReplace) {
        record PreservedInput(String prevText, String currText, String reasonText, BigDecimal prevAutoFilled) {
        }
        Map<String, PreservedInput> preservedInputs = new LinkedHashMap<>();
        for (SubmeterRowControls rc : submeterControls) {
            preservedInputs.put(
                    rc.consumer.id(),
                    new PreservedInput(
                            rc.prevField.getText(),
                            rc.currField.getText(),
                            rc.correctionReasonField.getText(),
                            rc.autoFilledReading
                    )
            );
        }

        eligibleConsumers = waterBillingService.getEligibleWaterConsumers();
        List<String> eligibleIds = eligibleConsumers.stream().map(Consumer::id).toList();
        formState.syncEligibleConsumers(eligibleIds);

        submetersContainer.getChildren().clear();
        submeterControls.clear();
        envParticipantsBox.getChildren().clear();
        envParticipantChecks.clear();

        if (eligibleConsumers.isEmpty()) {
            Label empty = new Label("No active consumers with an active Water utility assignment. Assign Water under Consumers first.");
            empty.getStyleClass().add("form-helper");
            empty.setWrapText(true);
            submetersContainer.getChildren().add(empty);
            renderCustomChargesList();
            return;
        }

        for (Consumer consumer : eligibleConsumers) {
            Optional<CarriedReading> carriedEntry = activeCarryForward.autoFillEnabled()
                    ? activeCarryForward.carriedReadingForConsumer(consumer.id())
                    : Optional.empty();
            Optional<BigDecimal> carriedReading = carriedEntry.map(CarriedReading::reading);
            String consumerSourceBillId = carriedEntry.map(CarriedReading::sourceBillId).orElse("");

            TextField prev = new TextField();
            prev.setPromptText(
                    activeCarryForward.autoFillEnabled() && carriedReading.isEmpty()
                            ? "Initial reading required"
                            : "Enter previous reading"
            );
            prev.getStyleClass().add("form-input");
            prev.setMinWidth(100);
            prev.setMaxWidth(Double.MAX_VALUE);

            TextField curr = new TextField();
            curr.setPromptText("Enter current reading");
            curr.getStyleClass().add("form-input");
            curr.setMinWidth(100);
            curr.setMaxWidth(Double.MAX_VALUE);

            Label corrPrompt = new Label();
            corrPrompt.getStyleClass().add("form-helper");

            TextField corrReason = new TextField();
            corrReason.getStyleClass().add("form-input");
            corrReason.setPromptText("Reason for correcting auto-filled previous reading *");
            corrReason.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(corrReason, Priority.ALWAYS);

            HBox corrRow = new HBox(10, corrPrompt, corrReason);
            corrRow.setAlignment(Pos.CENTER_LEFT);
            corrRow.setVisible(false);
            corrRow.setManaged(false);

            BigDecimal autoFilled = carriedReading.orElse(null);
            PreservedInput existing = preservedInputs.get(consumer.id());
            if (!forceCarryForwardReplace && existing != null) {
                curr.setText(existing.currText());
                boolean wasUnedited = existing.prevText() == null || existing.prevText().isBlank()
                        || (existing.prevAutoFilled() != null
                                && matchesReadingText(existing.prevText(), existing.prevAutoFilled()));
                if (autoFilled != null && wasUnedited) {
                    prev.setText(autoFilled.stripTrailingZeros().toPlainString());
                } else if (autoFilled == null && existing.prevAutoFilled() != null
                        && matchesReadingText(existing.prevText(), existing.prevAutoFilled())) {
                    // Auto-fill was turned OFF while field still held untouched auto-filled reading
                    prev.clear();
                } else {
                    prev.setText(existing.prevText());
                    corrReason.setText(existing.reasonText());
                }
            } else if (autoFilled != null) {
                prev.setText(autoFilled.stripTrailingZeros().toPlainString());
            }

            Runnable syncCorrectionRow = () -> {
                boolean modified = isManuallyModified(prev.getText(), autoFilled);
                if (modified && autoFilled != null) {
                    String srcSuffix = consumerSourceBillId.isEmpty() ? "" : " from " + consumerSourceBillId;
                    corrPrompt.setText("Auto-filled: " + autoFilled.stripTrailingZeros().toPlainString()
                            + " m³" + srcSuffix + " — Correction reason *:");
                    corrRow.setVisible(true);
                    corrRow.setManaged(true);
                } else {
                    corrRow.setVisible(false);
                    corrRow.setManaged(false);
                }
            };
            prev.textProperty().addListener((obs, oldVal, newVal) -> syncCorrectionRow.run());
            syncCorrectionRow.run();

            Label nameLbl = new Label(consumer.id() + " — " + consumer.name());
            nameLbl.getStyleClass().add("details-value");
            nameLbl.setMinWidth(165);
            nameLbl.setPrefWidth(200);

            VBox prevBox = labeledMeterInput("Previous Reading (m³)", prev);
            VBox currBox = labeledMeterInput("Current Reading (m³)", curr);
            HBox.setHgrow(prevBox, Priority.ALWAYS);
            HBox.setHgrow(currBox, Priority.ALWAYS);

            HBox topRow = new HBox(12, nameLbl, prevBox, currBox);
            topRow.setAlignment(Pos.CENTER_LEFT);
            topRow.setMaxWidth(Double.MAX_VALUE);

            VBox meterEntryBox = new VBox(8, topRow, corrRow);
            meterEntryBox.setMaxWidth(Double.MAX_VALUE);
            meterEntryBox.getStyleClass().add("utility-row");

            submetersContainer.getChildren().add(meterEntryBox);
            submeterControls.add(new SubmeterRowControls(
                    consumer, prev, curr, autoFilled, consumerSourceBillId, corrReason
            ));

            CheckBox envCb = new CheckBox(consumer.name());
            envCb.setSelected(formState.isEnvParticipantSelected(consumer.id()));
            envCb.setUserData(consumer.id());
            envCb.getStyleClass().add("form-checkbox");
            envCb.selectedProperty().addListener((obs, oldVal, newVal) ->
                    formState.setEnvParticipantSelected(consumer.id(), newVal));
            envParticipantChecks.add(envCb);
            envParticipantsBox.getChildren().add(envCb);
        }

        // Re-render custom charges to flag any newly ineligible participants (M3)
        renderCustomChargesList();
    }

    private void renderCustomChargesList() {
        customChargesListBox.getChildren().clear();
        List<AdditionalChargeInput> charges = formState.getCustomCharges();
        if (charges.isEmpty()) {
            Label none = new Label("No additional custom charges added.");
            none.getStyleClass().add("form-helper");
            customChargesListBox.getChildren().add(none);
            return;
        }
        Set<String> eligibleIdSet = currentEligibleIdSet();
        for (int i = 0; i < charges.size(); i++) {
            AdditionalChargeInput charge = charges.get(i);
            final int index = i;
            List<String> staleIds = formState.findIneligibleParticipants(charge, eligibleIdSet);

            Label text = new Label(charge.description() + "  •  ₱" + charge.amount().toPlainString()
                    + "  •  " + WaterBillingDialogs.formatAllocationMethod(charge.allocationMethod())
                    + "  •  " + charge.participatingConsumerIds().size() + " household(s)");
            text.getStyleClass().add("details-value");
            text.setWrapText(true);
            HBox.setHgrow(text, Priority.ALWAYS);

            Button removeBtn = new Button("Remove");
            removeBtn.getStyleClass().add("table-action-danger");
            removeBtn.setMinWidth(Region.USE_PREF_SIZE);
            removeBtn.setOnAction(e -> {
                formState.removeCustomCharge(index);
                renderCustomChargesList();
            });

            HBox topRow = new HBox(10, text, removeBtn);
            topRow.setAlignment(Pos.CENTER_LEFT);

            VBox entryBox = new VBox(6, topRow);
            entryBox.getStyleClass().add("utility-row");
            if (!staleIds.isEmpty()) {
                Label staleWarn = new Label(
                        "Needs update: household(s) " + String.join(", ", staleIds)
                                + " are no longer eligible for Water billing. Remove and re-add this charge before calculating."
                );
                staleWarn.getStyleClass().add("settings-status-error");
                staleWarn.setWrapText(true);
                entryBox.getChildren().add(staleWarn);
            }
            customChargesListBox.getChildren().add(entryBox);
        }
    }

    private void handlePreview() {
        try {
            WaterBillingRequest request = buildRequestFromForm();
            WaterBillingCycle preview = waterBillingService.previewBillingCycle(request);
            renderPreview(preview);
            if (preview.householdConsumptionExceedsMain()) {
                showFeedback(
                        "Preview calculated — WARNING: Combined household consumption ("
                                + preview.combinedHouseholdConsumption().stripTrailingZeros().toPlainString()
                                + " m³) exceeds main meter consumption ("
                                + preview.mainConsumption().stripTrailingZeros().toPlainString()
                                + " m³). Please verify meter readings.",
                        true
                );
            } else {
                showFeedback("Preview calculated cleanly. Review household statements and reconciliation below.", false);
            }
        } catch (ValidationException | StorageException ex) {
            showFeedback(ex.getMessage(), true);
        }
    }

    private void handleFinalize() {
        try {
            WaterBillingRequest request = buildRequestFromForm();
            WaterBillingCycle preview = waterBillingService.previewBillingCycle(request);
            String warningExtra = preview.householdConsumptionExceedsMain()
                    ? "\n\nWARNING: Combined household consumption exceeds main meter consumption."
                    : "";
            if (preview.providerBill().hasSubtotalDiscrepancy()) {
                BigDecimal diff = preview.providerBill().subtotalDiscrepancy();
                String sign = diff.compareTo(BigDecimal.ZERO) > 0 ? "+" : "−";
                warningExtra += "\n\nNOTE: Entered Provider Subtotal differs from calculated breakdown by "
                        + sign + "₱" + diff.abs().toPlainString() + ".";
            }

            boolean confirmed = ConsumerDialogs.showConfirmation(
                    ownerWindow(),
                    themeManager,
                    "Finalize Water Billing Cycle",
                    "Finalize and save water bill for period " + preview.billingPeriodLabel() + "?",
                    "Total Household Collections: ₱" + preview.reconciliation().totalHouseholdCollections().toPlainString()
                            + "\nOwner's Remaining Responsibility: ₱" + preview.reconciliation().ownerRemainingResponsibility().toPlainString()
                            + "\n\nFinalized snapshots are preserved permanently." + warningExtra
            );
            if (!confirmed) {
                return;
            }

            WaterBillingCycle saved = waterBillingService.finalizeBillingCycle(request);
            // Reset input fields for the next cycle and refresh carry-forward, while keeping
            // the finalized bill summary card visible so the user can inspect statements (H1).
            resetInputsOnly();
            renderPreview(saved);
            refreshFinalizedBillsList();
            showFeedback(
                    "Finalized and saved water bill " + saved.billId() + " for period "
                            + saved.billingPeriodLabel() + ". Form has been reset for the next billing cycle.",
                    false
            );
        } catch (ValidationException | StorageException ex) {
            showFeedback(ex.getMessage(), true);
        }
    }

    private WaterBillingRequest buildRequestFromForm() {
        // Reject custom charges with stale/ineligible participants before calculating (M3)
        formState.validateCustomCharges(currentEligibleIdSet());

        BigDecimal mainPrev = parseRequiredDecimal(mainPrevField.getText(), "Main meter previous reading");
        BigDecimal mainCurr = parseRequiredDecimal(mainCurrField.getText(), "Main meter current reading");

        BigDecimal rateOverride = null;
        if (rateOverrideField.getText() != null && !rateOverrideField.getText().isBlank()) {
            rateOverride = parseRequiredDecimal(rateOverrideField.getText(), "Cycle rate override");
        }

        List<MeterReadingCorrectionInput> corrections = new ArrayList<>();
        String mainSourceBillId = activeCarryForward.sourceBillId() == null ? "" : activeCarryForward.sourceBillId();
        if (autoFilledMainReading != null && mainPrev.compareTo(autoFilledMainReading) != 0) {
            corrections.add(new MeterReadingCorrectionInput(
                    mainSourceBillId,
                    MeterReadingCorrectionInput.METER_MAIN,
                    "",
                    "Main Meter",
                    autoFilledMainReading,
                    mainPrev,
                    mainCorrectionReasonField.getText()
            ));
        }

        List<SubmeterReadingInput> readings = new ArrayList<>();
        for (SubmeterRowControls rc : submeterControls) {
            BigDecimal prev = parseRequiredDecimal(rc.prevField.getText(), rc.consumer.name() + " previous reading");
            BigDecimal curr = parseRequiredDecimal(rc.currField.getText(), rc.consumer.name() + " current reading");
            readings.add(new SubmeterReadingInput(rc.consumer.id(), rc.consumer.name(), prev, curr));
            if (rc.autoFilledReading != null && prev.compareTo(rc.autoFilledReading) != 0) {
                corrections.add(new MeterReadingCorrectionInput(
                        rc.sourceBillId,
                        MeterReadingCorrectionInput.METER_SUBMETER,
                        rc.consumer.id(),
                        rc.consumer.name() + " (" + rc.consumer.id() + ")",
                        rc.autoFilledReading,
                        prev,
                        rc.correctionReasonField.getText()
                ));
            }
        }

            String providerName = providerNameField.getText() == null || providerNameField.getText().isBlank()
                ? appSettingsService.getDefaultWaterProviderName()
                : providerNameField.getText().trim();
        BigDecimal basic = parseOptionalDecimal(basicChargesField.getText(), "Basic Charges");
        BigDecimal env = parseOptionalDecimal(envChargesField.getText(), "Environmental Charges");
        BigDecimal sewer = parseOptionalDecimal(sewerChargeField.getText(), "Sewer Charge");
        BigDecimal scDiscount = parseOptionalDecimal(scDiscountField.getText(), "S.C. Discount");
        BigDecimal vat = parseOptionalDecimal(vatField.getText(), "VAT");
        BigDecimal subtotal = parseRequiredDecimal(providerSubtotalField.getText(), "Provider Subtotal");

        ProviderWaterBill providerBill;
        try {
            providerBill = new ProviderWaterBill(
                    providerName,
                    basic,
                    env,
                    sewer,
                    scDiscount,
                    vat,
                    formState.getProviderBillItems(),
                    subtotal
            );
        } catch (IllegalArgumentException ex) {
            throw new ValidationException(ex.getMessage());
        }

        List<AdditionalChargeInput> allCharges = new ArrayList<>();
        if (allocateEnvCheck.isSelected()) {
            if (env.compareTo(BigDecimal.ZERO) <= 0) {
                throw new ValidationException("Enter an Environmental Charges amount greater than zero to allocate it.");
            }
            List<String> envParticipants = new ArrayList<>();
            for (CheckBox cb : envParticipantChecks) {
                if (cb.isSelected()) {
                    envParticipants.add((String) cb.getUserData());
                }
            }
            allCharges.add(new AdditionalChargeInput(
                    "Environmental Charges",
                    env,
                    AllocationMethod.CONSUMPTION_BASED,
                    envParticipants,
                    true
            ));
        }
        allCharges.addAll(formState.getCustomCharges());

        return new WaterBillingRequest(
                periodField.getText(),
                prevDatePicker.getValue(),
                currDatePicker.getValue(),
                mainPrev,
                mainCurr,
                readings,
                rateOverride,
                providerBill,
                allCharges,
                corrections
        );
    }

    private void renderPreview(WaterBillingCycle cycle) {
        previewCard.getChildren().clear();

        Label heading = new Label(
                cycle.billId().equals("PREVIEW")
                        ? "Calculation Preview & Reconciliation"
                        : "Finalized Bill Summary — " + cycle.billId()
        );
        heading.getStyleClass().add("settings-section-title");
        previewCard.getChildren().add(heading);

        if (cycle.householdConsumptionExceedsMain()) {
            Label warn = new Label(
                    "Warning: Combined household consumption ("
                            + cycle.combinedHouseholdConsumption().stripTrailingZeros().toPlainString()
                            + " m³) exceeds main meter consumption ("
                            + cycle.mainConsumption().stripTrailingZeros().toPlainString() + " m³)."
            );
            warn.getStyleClass().add("settings-status-error");
            warn.setWrapText(true);
            previewCard.getChildren().add(warn);
        }

        // Volume metrics row
        HBox volumeRow = new HBox(12,
                metricBox("Main Meter Consumption", cycle.mainConsumption().stripTrailingZeros().toPlainString() + " m³"),
                metricBox("Combined Household Submeters", cycle.combinedHouseholdConsumption().stripTrailingZeros().toPlainString() + " m³"),
                metricBox("Unaccounted Water (Volume)", cycle.unaccountedWater().stripTrailingZeros().toPlainString() + " m³")
        );

        // Monetary reconciliation row
        HBox reconRow = new HBox(12,
                metricBox("Provider Subtotal (incl. VAT)", "₱" + cycle.reconciliation().providerSubtotal().toPlainString()),
                metricBox("Total Household Collections", "₱" + cycle.reconciliation().totalHouseholdCollections().toPlainString()),
                metricBox("Owner's Remaining Responsibility", "₱" + cycle.reconciliation().ownerRemainingResponsibility().toPlainString())
        );
        if (cycle.reconciliation().hasExcessCollections()) {
            reconRow.getChildren().add(
                    metricBox("Excess Collections", "₱" + cycle.reconciliation().excessCollections().toPlainString())
            );
        }

        Label stHeading = new Label("HOUSEHOLD STATEMENTS");
        stHeading.getStyleClass().add("settings-group-label");

        VBox statementsList = new VBox(6);
        for (HouseholdWaterStatement s : cycle.householdStatements()) {
            String extra = s.additionalCharges().isEmpty()
                    ? ""
                    : " + ₱" + s.additionalChargesTotal().toPlainString() + " add'l";
            Label info = new Label(
                    s.householdNameSnapshot() + " (" + s.consumerId() + ")  •  "
                            + s.consumptionCubicMeters().stripTrailingZeros().toPlainString() + " m³ × ₱"
                            + s.appliedRate().toPlainString() + " = ₱" + s.waterCharge().toPlainString()
                            + extra + "  →  Total: ₱" + s.totalAmountDue().toPlainString()
            );
            info.getStyleClass().add("details-value");
            info.setWrapText(true);
            HBox.setHgrow(info, Priority.ALWAYS);

            Button viewBtn = new Button("View Statement");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setMinWidth(Region.USE_PREF_SIZE);
            viewBtn.setOnAction(e -> WaterBillingDialogs.showHouseholdStatementDialog(ownerWindow(), themeManager, s));

            HBox row = new HBox(10, info, viewBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            statementsList.getChildren().add(row);
        }

        previewCard.getChildren().addAll(volumeRow, reconRow, stHeading, statementsList);
        previewCard.setVisible(true);
        previewCard.setManaged(true);
    }

    private void refreshFinalizedBillsList() {
        finalizedBillsBox.getChildren().clear();
        List<WaterBillingCycle> bills = waterBillingService.getAllFinalizedBills();
        if (bills.isEmpty()) {
            Label none = new Label("No finalized water bills saved yet.");
            none.getStyleClass().add("form-helper");
            finalizedBillsBox.getChildren().add(none);
            return;
        }
        for (int i = bills.size() - 1; i >= 0; i--) {
            WaterBillingCycle bill = bills.get(i);
            Label summary = new Label(
                    bill.billId() + "  •  Period " + bill.billingPeriodLabel()
                            + "  •  Rate ₱" + bill.appliedRate().toPlainString() + "/m³"
                            + "  •  Collections ₱" + bill.reconciliation().totalHouseholdCollections().toPlainString()
                            + "  •  Owner ₱" + bill.reconciliation().ownerRemainingResponsibility().toPlainString()
            );
            summary.getStyleClass().add("details-value");
            summary.setWrapText(true);
            HBox.setHgrow(summary, Priority.ALWAYS);

            Button viewBtn = new Button("View Snapshot");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setMinWidth(Region.USE_PREF_SIZE);
            viewBtn.setOnAction(e -> WaterBillingDialogs.showFinalizedBillSnapshotDialog(
                    ownerWindow(),
                    themeManager,
                    bill,
                    waterBillingService.getReadingCorrectionsForBill(bill.billId())
            ));

            HBox row = new HBox(10, summary, viewBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            finalizedBillsBox.getChildren().add(row);
        }
    }

    private void resetForm() {
        resetInputsOnly();
        previewCard.setVisible(false);
        previewCard.setManaged(false);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);
    }

    private void resetInputsOnly() {
        prevDatePicker.setValue(null);
        currDatePicker.setValue(null);
        mainPrevField.clear();
        mainCurrField.clear();
        mainCorrectionReasonField.clear();
        rateOverrideField.clear();
        for (SubmeterRowControls rc : submeterControls) {
            rc.prevField.clear();
            rc.currField.clear();
            rc.correctionReasonField.clear();
        }
        syncDefaultProviderName(true);
        basicChargesField.setText("0.00");
        envChargesField.setText("0.00");
        sewerChargeField.setText("0.00");
        scDiscountField.setText("0.00");
        vatField.setText("0.00");
        providerSubtotalField.setText("0.00");
        allocateEnvCheck.setSelected(false);
        formState.resetForNewCycle(eligibleConsumers.stream().map(Consumer::id).toList());
        renderProviderItemsList();
        renderCustomChargesList();
        updateProviderBreakdownPreview();

        // Re-apply automatic carry-forward (readings + previous reading date) from the latest finalized cycle if enabled
        activeCarryForward = waterBillingService.resolveCarriedForwardReadings();
        applyPreviousReadingDateCarryForward(true);
        applyMainMeterCarryForward(true);
        reloadEligibleConsumers(true);
    }

    private Set<String> currentEligibleIdSet() {
        Set<String> set = new LinkedHashSet<>();
        for (Consumer c : eligibleConsumers) {
            set.add(c.id());
        }
        return set;
    }

    private static boolean matchesReadingText(String text, BigDecimal reference) {
        if (text == null || text.isBlank() || reference == null) {
            return false;
        }
        try {
            return new BigDecimal(text.trim()).compareTo(reference) == 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static boolean isManuallyModified(String text, BigDecimal autoFilled) {
        if (autoFilled == null || text == null || text.isBlank()) {
            return false;
        }
        try {
            return new BigDecimal(text.trim()).compareTo(autoFilled) != 0;
        } catch (NumberFormatException ex) {
            return true;
        }
    }

    private void updateDefaultRateDisplay() {
        BigDecimal rate = waterRateService.getCurrentDefaultRate().ratePerCubicMeter();
        defaultRateLabel.setText("₱" + rate.toPlainString() + " / m³");
    }

    private static GridPane buildResponsiveFourColumnGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(10);
        grid.setMaxWidth(Double.MAX_VALUE);

        ColumnConstraints labelCol1 = new ColumnConstraints();
        labelCol1.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints inputCol1 = new ColumnConstraints();
        inputCol1.setHgrow(Priority.ALWAYS);
        inputCol1.setFillWidth(true);
        inputCol1.setMinWidth(110);

        ColumnConstraints labelCol2 = new ColumnConstraints();
        labelCol2.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints inputCol2 = new ColumnConstraints();
        inputCol2.setHgrow(Priority.ALWAYS);
        inputCol2.setFillWidth(true);
        inputCol2.setMinWidth(110);

        grid.getColumnConstraints().addAll(labelCol1, inputCol1, labelCol2, inputCol2);
        return grid;
    }

    private static VBox metricBox(String title, String value) {
        Label k = new Label(title);
        k.getStyleClass().add("form-helper");
        k.setWrapText(true);
        Label v = new Label(value);
        v.getStyleClass().add("metric-value");
        VBox box = new VBox(4, k, v);
        box.getStyleClass().add("metric-box");
        box.setMinWidth(0);
        box.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private static BigDecimal parseRequiredDecimal(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw new ValidationException(fieldName + " is required.");
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ValidationException(fieldName + " must be a valid number.");
        }
    }

    private static BigDecimal parseOptionalDecimal(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ValidationException(fieldName + " must be a valid number.");
        }
    }

    private static VBox labeledMeterInput(String caption, TextField field) {
        Label label = new Label(caption);
        label.getStyleClass().add("form-helper");
        VBox box = new VBox(3, label, field);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private static Label formLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("form-label");
        return l;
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

    private record SubmeterRowControls(
            Consumer consumer,
            TextField prevField,
            TextField currField,
            BigDecimal autoFilledReading,
            String sourceBillId,
            TextField correctionReasonField
    ) {
    }
}
