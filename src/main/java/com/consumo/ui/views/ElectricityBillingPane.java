package com.consumo.ui.views;

import com.consumo.model.AllocationMethod;
import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.CarriedReading;
import com.consumo.model.Consumer;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.ElectricityChargeInput;
import com.consumo.model.ElectricityProviderComponent;
import com.consumo.model.HouseholdElectricityStatement;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderElectricityBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.service.AppSettingsService;
import com.consumo.service.ElectricityBillingFormState;
import com.consumo.service.ElectricityBillingRequest;
import com.consumo.service.ElectricityBillingService;
import com.consumo.service.ElectricityRateService;
import com.consumo.service.ValidationException;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Electricity Billing workspace displayed under Bill Generation -> Electricity Billing.
 * Mirrors WaterBillingPane's responsive layout and delegates all validation, calculations,
 * and persistence strictly to the service layer.
 */
final class ElectricityBillingPane extends ScrollPane {

    private final ElectricityRateService electricityRateService;
    private final ElectricityBillingService electricityBillingService;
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

    // Provider bill fields (all 11 standard components + editable provider name + subtotal)
    private final TextField providerNameField = new TextField();
    private final Map<ElectricityProviderComponent, TextField> componentFields =
            new EnumMap<>(ElectricityProviderComponent.class);
    private final ComboBox<ProviderBillItemType> lifelineTypeCombo = new ComboBox<>();
    private final TextField providerSubtotalField = new TextField("0.00");
    private final Label calculatedBreakdownLabel = new Label("Calculated Breakdown: ₱0.00");
    private final Label subtotalDiscrepancyLabel = new Label();
    private final VBox providerItemsListBox = new VBox(6);

    // Additional Charges: provider component selection + expanded allocation rows + custom household charges
    private final FlowPane componentSelectorPane = new FlowPane(14, 8);
    private final VBox selectedComponentsConfigBox = new VBox(8);
    private final VBox customHouseholdChargesListBox = new VBox(6);
    private final ElectricityBillingFormState formState = new ElectricityBillingFormState();

    private final Label feedbackLabel = new Label();
    private final VBox previewCard = new VBox(12);
    private final VBox finalizedBillsBox = new VBox(8);

    private List<Consumer> eligibleConsumers = List.of();

    ElectricityBillingPane(
            ElectricityRateService electricityRateService,
            ElectricityBillingService electricityBillingService,
            AppSettingsService appSettingsService,
            ThemeManager themeManager
    ) {
        this.electricityRateService = Objects.requireNonNull(electricityRateService, "ElectricityRateService must not be null.");
        this.electricityBillingService = Objects.requireNonNull(electricityBillingService, "ElectricityBillingService must not be null.");
        this.appSettingsService = Objects.requireNonNull(appSettingsService, "AppSettingsService must not be null.");
        this.themeManager = Objects.requireNonNull(themeManager, "ThemeManager must not be null.");

        for (ElectricityProviderComponent comp : ElectricityProviderComponent.values()) {
            TextField tf = new TextField("0.00");
            tf.getStyleClass().add("form-input");
            tf.setMaxWidth(Double.MAX_VALUE);
            componentFields.put(comp, tf);
        }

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
        activeCarryForward = electricityBillingService.resolveCarriedForwardReadings();
        applyPreviousReadingDateCarryForward(false);
        applyMainMeterCarryForward(false);
        reloadEligibleConsumers(false);
        refreshFinalizedBillsList();
        updateProviderBreakdownPreview();
    }

    private VBox buildRateAndPeriodCard() {
        Label title = new Label("Billing Cycle & Agreed Electricity Rate");
        title.getStyleClass().add("settings-section-title");

        defaultRateLabel.getStyleClass().add("utility-pill");

        Button manageRateBtn = new Button("Manage Default Rate & History");
        manageRateBtn.getStyleClass().add("settings-button-secondary");
        manageRateBtn.setOnAction(event -> {
            if (ElectricityBillingDialogs.showElectricityRateDialog(ownerWindow(), themeManager, electricityRateService)) {
                updateDefaultRateDisplay();
                showFeedback("Agreed electricity rate updated.", false);
            }
        });

        HBox rateBar = new HBox(12, formLabel("Agreed Rate:"), defaultRateLabel, manageRateBtn);
        rateBar.setAlignment(Pos.CENTER_LEFT);

        periodField.getStyleClass().add("form-input");
        periodField.setPromptText("e.g., 2026-12");
        periodField.setMaxWidth(Double.MAX_VALUE);

        rateOverrideField.getStyleClass().add("form-input");
        rateOverrideField.setPromptText("Optional (leave blank for agreed default)");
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
        grid.add(formLabel("Cycle Rate Override (₱/kWh)"), 2, 0);
        grid.add(rateOverrideField, 3, 0);
        grid.add(formLabel("Previous Reading Date *"), 0, 1);
        grid.add(prevDatePicker, 1, 1);
        grid.add(formLabel("Current Reading Date *"), 2, 1);
        grid.add(currDatePicker, 3, 1);

        Label note = new Label(
                "Main electricity meter and all household submeters share the same reading dates. "
                        + "The agreed kWh rate is independent of the electricity provider's rate."
        );
        note.getStyleClass().add("form-helper");
        note.setWrapText(true);

        VBox card = new VBox(12, title, rateBar, grid, note);
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private VBox buildMetersCard() {
        Label title = new Label("Electricity Meter Readings (kWh)");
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

        VBox mainPrevBox = labeledMeterInput("Previous Reading (kWh)", mainPrevField);
        VBox mainCurrBox = labeledMeterInput("Current Reading (kWh)", mainCurrField);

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

        Label subHeading = new Label("HOUSEHOLD ELECTRICITY SUBMETERS");
        subHeading.getStyleClass().add("settings-group-label");

        VBox card = new VBox(12, title, carryForwardInfoLabel, mainGrid, mainCorrectionRow, subHeading, submetersContainer);
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private VBox buildProviderBillCard() {
        Label title = new Label("Electricity Provider Bill");
        title.getStyleClass().add("settings-section-title");

        Label desc = new Label(
                "Record the electricity service provider's bill breakdown and stated subtotal. "
                        + "Charges increase the total and deductions (such as S.C. Discount) reduce it. "
                        + "Provider expenses are NOT charged to households unless explicitly selected under Additional Charges below."
        );
        desc.getStyleClass().add("settings-section-description");
        desc.setWrapText(true);

        providerNameField.getStyleClass().add("form-input");
        providerNameField.setPromptText("e.g., Meralco, BATELEC, VECO, or custom provider");
        providerNameField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(providerNameField, Priority.ALWAYS);

        Button saveDefaultProviderBtn = new Button("Save as Default");
        saveDefaultProviderBtn.getStyleClass().add("settings-button-secondary");
        saveDefaultProviderBtn.setMinWidth(Region.USE_PREF_SIZE);
        saveDefaultProviderBtn.setOnAction(event -> {
            try {
                appSettingsService.setDefaultElectricityProviderName(providerNameField.getText());
                lastSyncedDefaultProvider = appSettingsService.getDefaultElectricityProviderName();
                providerNameField.setText(lastSyncedDefaultProvider);
                showFeedback("Saved default electricity service provider as \"" + lastSyncedDefaultProvider + "\".", false);
            } catch (ValidationException | StorageException ex) {
                showFeedback(ex.getMessage(), true);
            }
        });

        HBox providerNameRow = new HBox(10, formLabel("Electricity Service Provider *"), providerNameField, saveDefaultProviderBtn);
        providerNameRow.setAlignment(Pos.CENTER_LEFT);

        lifelineTypeCombo.getItems().setAll(ProviderBillItemType.CHARGE, ProviderBillItemType.DEDUCTION);
        lifelineTypeCombo.getSelectionModel().select(ProviderBillItemType.CHARGE);
        lifelineTypeCombo.getStyleClass().add("settings-combo");
        lifelineTypeCombo.setMinWidth(Region.USE_PREF_SIZE);
        lifelineTypeCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(ProviderBillItemType type) {
                return type == null ? "" : WaterBillingDialogs.formatProviderBillItemType(type);
            }

            @Override
            public ProviderBillItemType fromString(String s) {
                return null;
            }
        });
        lifelineTypeCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal == ProviderBillItemType.DEDUCTION) {
                ElectricityBillingFormState.ComponentShareSelection lifelineShare =
                        formState.getComponentSelection(ElectricityProviderComponent.LIFELINE);
                if (lifelineShare != null) {
                    lifelineShare.setSelected(false);
                }
            }
            updateProviderBreakdownPreview();
            renderAdditionalChargeSelectors();
        });

        TextField lifelineField = componentFields.get(ElectricityProviderComponent.LIFELINE);
        HBox.setHgrow(lifelineField, Priority.ALWAYS);
        HBox lifelineBox = new HBox(8, lifelineField, lifelineTypeCombo);
        lifelineBox.setAlignment(Pos.CENTER_LEFT);
        lifelineBox.setMaxWidth(Double.MAX_VALUE);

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

        Runnable breakdownListener = () -> {
            updateProviderBreakdownPreview();
            renderAdditionalChargeSelectors();
        };
        for (TextField tf : componentFields.values()) {
            tf.textProperty().addListener((o, a, b) -> breakdownListener.run());
        }
        providerSubtotalField.textProperty().addListener((o, a, b) -> updateProviderBreakdownPreview());

        GridPane grid = buildResponsiveFourColumnGrid();
        grid.add(formLabel("Generation (₱)"), 0, 0);
        grid.add(componentFields.get(ElectricityProviderComponent.GENERATION), 1, 0);
        grid.add(formLabel("Transmission (₱)"), 2, 0);
        grid.add(componentFields.get(ElectricityProviderComponent.TRANSMISSION), 3, 0);

        grid.add(formLabel("System Loss (₱)"), 0, 1);
        grid.add(componentFields.get(ElectricityProviderComponent.SYSTEM_LOSS), 1, 1);
        grid.add(formLabel("Distribution (₱)"), 2, 1);
        grid.add(componentFields.get(ElectricityProviderComponent.DISTRIBUTION), 3, 1);

        grid.add(formLabel("S.C. Discount (₱, Deduction)"), 0, 2);
        grid.add(componentFields.get(ElectricityProviderComponent.SC_DISCOUNT), 1, 2);
        grid.add(formLabel("Government Taxes (₱)"), 2, 2);
        grid.add(componentFields.get(ElectricityProviderComponent.GOVERNMENT_TAXES), 3, 2);

        grid.add(formLabel("Universal Charges (₱)"), 0, 3);
        grid.add(componentFields.get(ElectricityProviderComponent.UNIVERSAL_CHARGES), 1, 3);
        grid.add(formLabel("FIT-ALL (₱)"), 2, 3);
        grid.add(componentFields.get(ElectricityProviderComponent.FIT_ALL), 3, 3);

        grid.add(formLabel("GEA-ALL (₱)"), 0, 4);
        grid.add(componentFields.get(ElectricityProviderComponent.GEA_ALL), 1, 4);
        grid.add(formLabel("Lifeline (₱)"), 2, 4);
        grid.add(lifelineBox, 3, 4);

        grid.add(formLabel("Other Charges (₱)"), 0, 5);
        grid.add(componentFields.get(ElectricityProviderComponent.OTHER_CHARGES), 1, 5);
        grid.add(formLabel("Provider Subtotal (₱) *"), 2, 5);
        grid.add(subtotalBox, 3, 5);

        Button addProviderItemBtn = new Button("+ Add Other Item");
        addProviderItemBtn.getStyleClass().add("settings-button-secondary");
        addProviderItemBtn.setMinWidth(Region.USE_PREF_SIZE);
        addProviderItemBtn.setOnAction(event -> {
            Optional<ProviderBillItem> created = WaterBillingDialogs.showProviderBillItemDialog(
                    ownerWindow(),
                    themeManager,
                    appSettingsService.getRememberedElectricityProviderItemDescriptions(),
                    null
            );
            if (created.isPresent()) {
                formState.addProviderBillItem(created.get());
                renderProviderItemsList();
                updateProviderBreakdownPreview();
                renderAdditionalChargeSelectors();
            }
        });

        HBox itemsHeader = new HBox(12, formLabel("Custom Provider Bill Items:"), addProviderItemBtn);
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

    private VBox buildAdditionalChargesCard() {
        Label title = new Label("Additional Charges (Optional Expense Sharing)");
        title.getStyleClass().add("settings-section-title");

        Label desc = new Label(
                "Choose which recorded provider bill charges to share among participating households "
                        + "(System Loss is selected by default; S.C. Discount is excluded). "
                        + "Each selected component uses its actual provider bill amount and cannot be allocated twice."
        );
        desc.getStyleClass().add("settings-section-description");
        desc.setWrapText(true);

        Label selectHeading = new Label("PROVIDER BILL COMPONENTS AVAILABLE FOR SHARING");
        selectHeading.getStyleClass().add("settings-group-label");

        Label customHeading = new Label("DISTINCT HOUSEHOLD ADDITIONAL CHARGES");
        customHeading.getStyleClass().add("settings-group-label");

        Button addHouseholdChargeBtn = new Button("+ Add Household Charge");
        addHouseholdChargeBtn.getStyleClass().add("settings-button-secondary");
        addHouseholdChargeBtn.setMinWidth(Region.USE_PREF_SIZE);
        addHouseholdChargeBtn.setOnAction(event -> {
            if (eligibleConsumers.isEmpty()) {
                showFeedback("Register at least one active Electricity consumer before adding charges.", true);
                return;
            }
            Optional<ElectricityChargeInput> added = ElectricityBillingDialogs.showAddHouseholdChargeDialog(
                    ownerWindow(), themeManager, eligibleConsumers
            );
            if (added.isPresent()) {
                formState.addCustomHouseholdCharge(added.get());
                renderCustomHouseholdChargesList();
            }
        });

        HBox customHeader = new HBox(12, customHeading, addHouseholdChargeBtn);
        customHeader.setAlignment(Pos.CENTER_LEFT);

        renderAdditionalChargeSelectors();
        renderCustomHouseholdChargesList();

        VBox card = new VBox(
                12,
                title,
                desc,
                selectHeading,
                componentSelectorPane,
                selectedComponentsConfigBox,
                customHeader,
                customHouseholdChargesListBox
        );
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
        Label title = new Label("Finalized Electricity Billing Snapshots");
        title.getStyleClass().add("settings-section-title");

        Label desc = new Label(
                "Finalized electricity bills preserve immutable historical snapshots of readings, agreed rates, "
                        + "provider bill breakdowns, additional charge allocations, statements, and reconciliation."
        );
        desc.getStyleClass().add("settings-section-description");
        desc.setWrapText(true);

        VBox card = new VBox(12, title, desc, finalizedBillsBox);
        card.getStyleClass().add("billing-section");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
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
                        appSettingsService.getRememberedElectricityProviderItemDescriptions(),
                        item
                );
                if (updated.isPresent()) {
                    formState.updateProviderBillItem(index, updated.get());
                    renderProviderItemsList();
                    updateProviderBreakdownPreview();
                    renderAdditionalChargeSelectors();
                }
            });

            Button removeBtn = new Button("Remove");
            removeBtn.getStyleClass().add("table-action-danger");
            removeBtn.setMinWidth(Region.USE_PREF_SIZE);
            removeBtn.setOnAction(e -> {
                formState.removeProviderBillItem(index);
                renderProviderItemsList();
                updateProviderBreakdownPreview();
                renderAdditionalChargeSelectors();
            });

            HBox row = new HBox(10, typeBadge, info, editBtn, removeBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            providerItemsListBox.getChildren().add(row);
        }
    }

    private void renderAdditionalChargeSelectors() {
        componentSelectorPane.getChildren().clear();
        selectedComponentsConfigBox.getChildren().clear();

        boolean lifelineIsDeduction = lifelineTypeCombo.getValue() == ProviderBillItemType.DEDUCTION;

        for (ElectricityProviderComponent comp : ElectricityProviderComponent.values()) {
            if (!comp.isEligibleForAdditionalCharge()) {
                continue;
            }
            ElectricityBillingFormState.ComponentShareSelection share = formState.getComponentSelection(comp);
            if (share == null) {
                continue;
            }

            BigDecimal amount = tryParseNonNegativeField(componentFields.get(comp).getText());
            String amountSuffix = amount != null && amount.compareTo(BigDecimal.ZERO) > 0
                    ? " (₱" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString() + ")"
                    : "";

            CheckBox cb = new CheckBox(comp.displayName() + amountSuffix);
            cb.getStyleClass().add("form-checkbox");
            if (comp == ElectricityProviderComponent.LIFELINE && lifelineIsDeduction) {
                share.setSelected(false);
                cb.setSelected(false);
                cb.setDisable(true);
            } else {
                cb.setSelected(share.isSelected());
                cb.selectedProperty().addListener((obs, oldVal, newVal) -> {
                    share.setSelected(newVal);
                    renderSelectedComponentConfigs();
                });
            }
            componentSelectorPane.getChildren().add(cb);
        }

        // Also allow selecting custom provider CHARGE items
        List<ProviderBillItem> customProviderItems = formState.getProviderBillItems();
        for (int i = 0; i < customProviderItems.size(); i++) {
            ProviderBillItem item = customProviderItems.get(i);
            if (item.type() != ProviderBillItemType.CHARGE) {
                continue;
            }
            ElectricityBillingFormState.ComponentShareSelection share = formState.getCustomProviderShareSelection(i);
            CheckBox cb = new CheckBox(item.description() + " (₱" + item.amount().toPlainString() + ")");
            cb.getStyleClass().add("form-checkbox");
            cb.setSelected(share.isSelected());
            cb.selectedProperty().addListener((obs, oldVal, newVal) -> {
                share.setSelected(newVal);
                renderSelectedComponentConfigs();
            });
            componentSelectorPane.getChildren().add(cb);
        }

        renderSelectedComponentConfigs();
    }

    private void renderSelectedComponentConfigs() {
        selectedComponentsConfigBox.getChildren().clear();

        boolean lifelineIsDeduction = lifelineTypeCombo.getValue() == ProviderBillItemType.DEDUCTION;
        int shown = 0;

        for (ElectricityProviderComponent comp : ElectricityProviderComponent.values()) {
            if (!comp.isEligibleForAdditionalCharge()) {
                continue;
            }
            if (comp == ElectricityProviderComponent.LIFELINE && lifelineIsDeduction) {
                continue;
            }
            ElectricityBillingFormState.ComponentShareSelection share = formState.getComponentSelection(comp);
            if (share != null && share.isSelected()) {
                BigDecimal amount = tryParseNonNegativeField(componentFields.get(comp).getText());
                selectedComponentsConfigBox.getChildren().add(
                        buildShareConfigRow(comp.displayName(), amount, share)
                );
                shown++;
            }
        }

        List<ProviderBillItem> customItems = formState.getProviderBillItems();
        for (int i = 0; i < customItems.size(); i++) {
            ProviderBillItem item = customItems.get(i);
            if (item.type() != ProviderBillItemType.CHARGE) {
                continue;
            }
            ElectricityBillingFormState.ComponentShareSelection share = formState.getCustomProviderShareSelection(i);
            if (share.isSelected()) {
                selectedComponentsConfigBox.getChildren().add(
                        buildShareConfigRow(item.description() + " (Custom Provider Charge)", item.amount(), share)
                );
                shown++;
            }
        }

        if (shown == 0) {
            Label none = new Label("No provider bill components are currently selected for household sharing.");
            none.getStyleClass().add("form-helper");
            selectedComponentsConfigBox.getChildren().add(none);
        }
    }

    private VBox buildShareConfigRow(
            String labelText,
            BigDecimal recordedAmount,
            ElectricityBillingFormState.ComponentShareSelection share
    ) {
        String amountText = recordedAmount == null
                ? "(enter valid amount)"
                : "₱" + recordedAmount.setScale(2, RoundingMode.HALF_UP).toPlainString();
        Label title = new Label(labelText + "  •  " + amountText);
        title.getStyleClass().add("details-value");
        HBox.setHgrow(title, Priority.ALWAYS);

        ComboBox<AllocationMethod> methodCombo = new ComboBox<>();
        methodCombo.getItems().setAll(AllocationMethod.CONSUMPTION_BASED, AllocationMethod.EQUAL);
        methodCombo.getSelectionModel().select(share.getAllocationMethod());
        methodCombo.getStyleClass().add("settings-combo");
        methodCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(AllocationMethod m) {
                return m == null ? "" : WaterBillingDialogs.formatAllocationMethod(m);
            }

            @Override
            public AllocationMethod fromString(String s) {
                return null;
            }
        });
        methodCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                share.setAllocationMethod(newVal);
            }
        });

        HBox topRow = new HBox(10, title, formLabel("Method:"), methodCombo);
        topRow.setAlignment(Pos.CENTER_LEFT);

        FlowPane participants = new FlowPane(12, 6);
        if (eligibleConsumers.isEmpty()) {
            Label noConsumers = new Label("No active Electricity households.");
            noConsumers.getStyleClass().add("form-helper");
            participants.getChildren().add(noConsumers);
        } else {
            for (Consumer c : eligibleConsumers) {
                CheckBox pCb = new CheckBox(c.name());
                pCb.getStyleClass().add("form-checkbox");
                pCb.setSelected(share.isParticipantSelected(c.id()));
                pCb.selectedProperty().addListener((obs, oldVal, newVal) ->
                        share.setParticipantSelected(c.id(), newVal));
                participants.getChildren().add(pCb);
            }
        }

        VBox box = new VBox(6, topRow, participants);
        box.getStyleClass().add("utility-row");
        if (recordedAmount != null && recordedAmount.compareTo(BigDecimal.ZERO) == 0) {
            Label zeroNote = new Label("Amount is ₱0.00 — this component will be skipped unless a positive amount is entered above.");
            zeroNote.getStyleClass().add("form-helper");
            zeroNote.setWrapText(true);
            box.getChildren().add(zeroNote);
        }
        return box;
    }

    private void renderCustomHouseholdChargesList() {
        customHouseholdChargesListBox.getChildren().clear();
        List<ElectricityChargeInput> charges = formState.getCustomHouseholdCharges();
        if (charges.isEmpty()) {
            Label none = new Label("No distinct custom household additional charges added.");
            none.getStyleClass().add("form-helper");
            customHouseholdChargesListBox.getChildren().add(none);
            return;
        }
        Set<String> eligibleIdSet = currentEligibleIdSet();
        for (int i = 0; i < charges.size(); i++) {
            ElectricityChargeInput charge = charges.get(i);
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
                formState.removeCustomHouseholdCharge(index);
                renderCustomHouseholdChargesList();
            });

            HBox topRow = new HBox(10, text, removeBtn);
            topRow.setAlignment(Pos.CENTER_LEFT);

            VBox entryBox = new VBox(6, topRow);
            entryBox.getStyleClass().add("utility-row");
            if (!staleIds.isEmpty()) {
                Label staleWarn = new Label(
                        "Needs update: household(s) " + String.join(", ", staleIds)
                                + " are no longer eligible for Electricity billing. Remove and re-add this charge before calculating."
                );
                staleWarn.getStyleClass().add("settings-status-error");
                staleWarn.setWrapText(true);
                entryBox.getChildren().add(staleWarn);
            }
            customHouseholdChargesListBox.getChildren().add(entryBox);
        }
    }

    private void syncDefaultProviderName(boolean forceReplace) {
        String configuredDefault = appSettingsService.getDefaultElectricityProviderName();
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
                    "Auto-fill ON: Previous electricity readings and reading date carried forward from "
                            + activeCarryForward.sourceBillId()
                            + " (" + activeCarryForward.latestReadingDate()
                            + "). Enter current kWh readings and current date; editing an auto-filled previous reading requires a reason."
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
                    "Auto-fill ON: No finalized electricity billing cycle yet. Enter initial previous and current kWh readings."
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
            mainCorrectionPrompt.setText(
                    "Auto-filled: " + autoFilledMainReading.stripTrailingZeros().toPlainString() + " kWh — Correction reason *:"
            );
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

        eligibleConsumers = electricityBillingService.getEligibleElectricityConsumers();
        List<String> eligibleIds = eligibleConsumers.stream().map(Consumer::id).toList();
        formState.syncEligibleConsumers(eligibleIds);

        submetersContainer.getChildren().clear();
        submeterControls.clear();

        if (eligibleConsumers.isEmpty()) {
            Label empty = new Label(
                    "No active consumers with an active Electricity utility assignment. Assign Electricity under Consumers first."
            );
            empty.getStyleClass().add("form-helper");
            empty.setWrapText(true);
            submetersContainer.getChildren().add(empty);
            renderAdditionalChargeSelectors();
            renderCustomHouseholdChargesList();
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
                            + " kWh" + srcSuffix + " — Correction reason *:");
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

            VBox prevBox = labeledMeterInput("Previous Reading (kWh)", prev);
            VBox currBox = labeledMeterInput("Current Reading (kWh)", curr);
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
        }

        renderAdditionalChargeSelectors();
        renderCustomHouseholdChargesList();
    }

    private BigDecimal tryCalculateBreakdownTotal() {
        try {
            ProviderElectricityBill bill = buildProviderBillForCalculation(BigDecimal.ZERO);
            return bill.calculatedBreakdownTotal();
        } catch (ValidationException | IllegalArgumentException ex) {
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
            BigDecimal enteredSubtotal = new BigDecimal(rawSub.trim()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal diff = enteredSubtotal.subtract(calc).setScale(2, RoundingMode.HALF_UP);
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

    private void handlePreview() {
        try {
            ElectricityBillingRequest request = buildRequestFromForm();
            ElectricityBillingCycle preview = electricityBillingService.previewBillingCycle(request);
            renderPreview(preview);
            if (preview.householdConsumptionExceedsMain()) {
                showFeedback(
                        "Preview calculated — WARNING: Combined household consumption ("
                                + preview.combinedHouseholdConsumption().stripTrailingZeros().toPlainString()
                                + " kWh) exceeds main meter consumption ("
                                + preview.mainConsumption().stripTrailingZeros().toPlainString()
                                + " kWh). Please verify meter readings.",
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
            ElectricityBillingRequest request = buildRequestFromForm();
            ElectricityBillingCycle preview = electricityBillingService.previewBillingCycle(request);
            String warningExtra = preview.householdConsumptionExceedsMain()
                    ? "\n\nWARNING: Combined household consumption exceeds main meter consumption."
                    : "";
            if (preview.providerBill().hasSubtotalDiscrepancy()) {
                BigDecimal diff = preview.providerBill().subtotalDiscrepancy();
                String sign = diff.compareTo(BigDecimal.ZERO) > 0 ? "+" : "−";
                warningExtra += "\n\nNOTE: Entered Provider Subtotal differs from calculated breakdown by "
                        + sign + "₱" + diff.abs().toPlainString() + ".";
            }

            String reconSummary = preview.reconciliation().hasExcessCollections()
                    ? "Total Household Collections: ₱" + preview.reconciliation().totalHouseholdCollections().toPlainString()
                            + "\nOwner's Remaining Responsibility: ₱0.00"
                            + "\nSurplus / Excess Collections: ₱" + preview.reconciliation().excessCollections().toPlainString()
                    : "Total Household Collections: ₱" + preview.reconciliation().totalHouseholdCollections().toPlainString()
                            + "\nOwner's Remaining Responsibility: ₱" + preview.reconciliation().ownerRemainingResponsibility().toPlainString();

            boolean confirmed = ConsumerDialogs.showConfirmation(
                    ownerWindow(),
                    themeManager,
                    "Finalize Electricity Billing Cycle",
                    "Finalize and save electricity bill for period " + preview.billingPeriodLabel() + "?",
                    reconSummary + "\n\nFinalized snapshots are preserved permanently." + warningExtra
            );
            if (!confirmed) {
                return;
            }

            ElectricityBillingCycle saved = electricityBillingService.finalizeBillingCycle(request);
            resetInputsOnly();
            renderPreview(saved);
            refreshFinalizedBillsList();
            showFeedback(
                    "Finalized and saved electricity bill " + saved.billId() + " for period "
                            + saved.billingPeriodLabel() + ". Form has been reset for the next billing cycle.",
                    false
            );
        } catch (ValidationException | StorageException ex) {
            showFeedback(ex.getMessage(), true);
        }
    }

    private ProviderElectricityBill buildProviderBillForCalculation(BigDecimal subtotal) {
        String providerName = providerNameField.getText() == null || providerNameField.getText().isBlank()
                ? appSettingsService.getDefaultElectricityProviderName()
                : providerNameField.getText().trim();

        BigDecimal generation = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.GENERATION).getText(), "Generation");
        BigDecimal transmission = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.TRANSMISSION).getText(), "Transmission");
        BigDecimal systemLoss = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.SYSTEM_LOSS).getText(), "System Loss");
        BigDecimal distribution = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.DISTRIBUTION).getText(), "Distribution");
        BigDecimal scDiscount = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.SC_DISCOUNT).getText(), "S.C. Discount");
        BigDecimal govTaxes = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.GOVERNMENT_TAXES).getText(), "Government Taxes");
        BigDecimal universal = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.UNIVERSAL_CHARGES).getText(), "Universal Charges");
        BigDecimal fitAll = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.FIT_ALL).getText(), "FIT-ALL");
        BigDecimal geaAll = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.GEA_ALL).getText(), "GEA-ALL");
        BigDecimal lifeline = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.LIFELINE).getText(), "Lifeline");
        ProviderBillItemType lifelineType = lifelineTypeCombo.getValue() == null
                ? ProviderBillItemType.CHARGE
                : lifelineTypeCombo.getValue();
        BigDecimal otherCharges = parseOptionalDecimal(componentFields.get(ElectricityProviderComponent.OTHER_CHARGES).getText(), "Other Charges");

        try {
            return new ProviderElectricityBill(
                    providerName,
                    generation,
                    transmission,
                    systemLoss,
                    distribution,
                    scDiscount,
                    govTaxes,
                    universal,
                    fitAll,
                    geaAll,
                    lifeline,
                    lifelineType,
                    otherCharges,
                    formState.getProviderBillItems(),
                    subtotal
            );
        } catch (IllegalArgumentException ex) {
            throw new ValidationException(ex.getMessage());
        }
    }

    private ElectricityBillingRequest buildRequestFromForm() {
        formState.validateCustomHouseholdCharges(currentEligibleIdSet());

        BigDecimal mainPrev = parseRequiredDecimal(mainPrevField.getText(), "Main electricity meter previous reading");
        BigDecimal mainCurr = parseRequiredDecimal(mainCurrField.getText(), "Main electricity meter current reading");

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
                    "Main Electricity Meter",
                    autoFilledMainReading,
                    mainPrev,
                    mainCorrectionReasonField.getText()
            ));
        }

        List<SubmeterReadingInput> readings = new ArrayList<>();
        List<String> orderedEligibleIds = new ArrayList<>();
        for (SubmeterRowControls rc : submeterControls) {
            BigDecimal prev = parseRequiredDecimal(rc.prevField.getText(), rc.consumer.name() + " previous reading");
            BigDecimal curr = parseRequiredDecimal(rc.currField.getText(), rc.consumer.name() + " current reading");
            readings.add(new SubmeterReadingInput(rc.consumer.id(), rc.consumer.name(), prev, curr));
            orderedEligibleIds.add(rc.consumer.id());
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

        BigDecimal subtotal = parseRequiredDecimal(providerSubtotalField.getText(), "Provider Subtotal");
        ProviderElectricityBill providerBill = buildProviderBillForCalculation(subtotal);

        List<ElectricityChargeInput> allCharges = new ArrayList<>();

        // Standard provider bill components selected for sharing (skip zero amounts gracefully)
        for (ElectricityProviderComponent comp : ElectricityProviderComponent.values()) {
            if (!providerBill.isComponentShareableCharge(comp)) {
                continue;
            }
            ElectricityBillingFormState.ComponentShareSelection share = formState.getComponentSelection(comp);
            if (share != null && share.isSelected()) {
                BigDecimal amount = providerBill.amountForComponent(comp);
                if (amount.compareTo(BigDecimal.ZERO) > 0) {
                    List<String> participants = share.getSelectedParticipants(orderedEligibleIds);
                    allCharges.add(ElectricityChargeInput.fromProviderComponent(
                            comp,
                            amount,
                            share.getAllocationMethod(),
                            participants
                    ));
                }
            }
        }

        // Custom provider CHARGE items selected for sharing
        List<ProviderBillItem> customProviderItems = providerBill.customItems();
        for (int i = 0; i < customProviderItems.size(); i++) {
            ProviderBillItem item = customProviderItems.get(i);
            if (item.type() != ProviderBillItemType.CHARGE) {
                continue;
            }
            ElectricityBillingFormState.ComponentShareSelection share = formState.getCustomProviderShareSelection(i);
            if (share.isSelected()) {
                List<String> participants = share.getSelectedParticipants(orderedEligibleIds);
                allCharges.add(ElectricityChargeInput.fromCustomProviderCharge(
                        i,
                        item.description(),
                        item.amount(),
                        share.getAllocationMethod(),
                        participants
                ));
            }
        }

        // Distinct custom household additional charges
        allCharges.addAll(formState.getCustomHouseholdCharges());

        return new ElectricityBillingRequest(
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

    private void renderPreview(ElectricityBillingCycle cycle) {
        previewCard.getChildren().clear();

        Label heading = new Label(
                cycle.billId().equals("PREVIEW")
                        ? "Calculation Preview & Reconciliation"
                        : "Finalized Electricity Bill Summary — " + cycle.billId()
        );
        heading.getStyleClass().add("settings-section-title");
        previewCard.getChildren().add(heading);

        if (cycle.householdConsumptionExceedsMain()) {
            Label warn = new Label(
                    "Warning: Combined household consumption ("
                            + cycle.combinedHouseholdConsumption().stripTrailingZeros().toPlainString()
                            + " kWh) exceeds main meter consumption ("
                            + cycle.mainConsumption().stripTrailingZeros().toPlainString() + " kWh)."
            );
            warn.getStyleClass().add("settings-status-error");
            warn.setWrapText(true);
            previewCard.getChildren().add(warn);
        }

        HBox volumeRow = new HBox(12,
                metricBox("Main Meter Consumption", cycle.mainConsumption().stripTrailingZeros().toPlainString() + " kWh"),
                metricBox("Combined Household Submeters", cycle.combinedHouseholdConsumption().stripTrailingZeros().toPlainString() + " kWh"),
                metricBox("Unaccounted Electricity (kWh)", cycle.unaccountedElectricity().stripTrailingZeros().toPlainString() + " kWh")
        );

        HBox reconRow = new HBox(12,
                metricBox("Provider Subtotal (" + cycle.providerBill().providerName() + ")", "₱" + cycle.reconciliation().providerSubtotal().toPlainString()),
                metricBox("Total Household Collections", "₱" + cycle.reconciliation().totalHouseholdCollections().toPlainString()),
                metricBox("Owner's Remaining Responsibility", "₱" + cycle.reconciliation().ownerRemainingResponsibility().toPlainString())
        );
        if (cycle.reconciliation().hasExcessCollections()) {
            reconRow.getChildren().add(
                    metricBox("Surplus / Excess Collections", "₱" + cycle.reconciliation().excessCollections().toPlainString())
            );
        }

        Label stHeading = new Label("HOUSEHOLD ELECTRICITY STATEMENTS");
        stHeading.getStyleClass().add("settings-group-label");

        VBox statementsList = new VBox(6);
        for (HouseholdElectricityStatement s : cycle.householdStatements()) {
            String extra = s.additionalCharges().isEmpty()
                    ? ""
                    : " + ₱" + s.additionalChargesTotal().toPlainString() + " add'l";
            Label info = new Label(
                    s.householdNameSnapshot() + " (" + s.consumerId() + ")  •  "
                            + s.consumptionKwh().stripTrailingZeros().toPlainString() + " kWh × ₱"
                            + s.appliedRate().toPlainString() + " = ₱" + s.electricityCharge().toPlainString()
                            + extra + "  →  Total: ₱" + s.totalAmountDue().toPlainString()
            );
            info.getStyleClass().add("details-value");
            info.setWrapText(true);
            HBox.setHgrow(info, Priority.ALWAYS);

            Button viewBtn = new Button("View Statement");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setMinWidth(Region.USE_PREF_SIZE);
            viewBtn.setOnAction(e -> ElectricityBillingDialogs.showHouseholdStatementDialog(ownerWindow(), themeManager, s));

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
        List<ElectricityBillingCycle> bills = electricityBillingService.getAllFinalizedBills();
        if (bills.isEmpty()) {
            Label none = new Label("No finalized electricity bills saved yet.");
            none.getStyleClass().add("form-helper");
            finalizedBillsBox.getChildren().add(none);
            return;
        }
        for (int i = bills.size() - 1; i >= 0; i--) {
            ElectricityBillingCycle bill = bills.get(i);
            String ownerSummary = bill.reconciliation().hasExcessCollections()
                    ? "Surplus ₱" + bill.reconciliation().excessCollections().toPlainString()
                    : "Owner ₱" + bill.reconciliation().ownerRemainingResponsibility().toPlainString();
            Label summary = new Label(
                    bill.billId() + "  •  Period " + bill.billingPeriodLabel()
                            + "  •  Rate ₱" + bill.appliedRate().toPlainString() + "/kWh"
                            + "  •  Collections ₱" + bill.reconciliation().totalHouseholdCollections().toPlainString()
                            + "  •  " + ownerSummary
            );
            summary.getStyleClass().add("details-value");
            summary.setWrapText(true);
            HBox.setHgrow(summary, Priority.ALWAYS);

            Button viewBtn = new Button("View Snapshot");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setMinWidth(Region.USE_PREF_SIZE);
            viewBtn.setOnAction(e -> ElectricityBillingDialogs.showFinalizedBillSnapshotDialog(
                    ownerWindow(),
                    themeManager,
                    bill,
                    electricityBillingService.getReadingCorrectionsForBill(bill.billId()),
                    null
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
        for (TextField tf : componentFields.values()) {
            tf.setText("0.00");
        }
        lifelineTypeCombo.getSelectionModel().select(ProviderBillItemType.CHARGE);
        providerSubtotalField.setText("0.00");
        formState.resetForNewCycle(eligibleConsumers.stream().map(Consumer::id).toList());
        renderProviderItemsList();
        renderAdditionalChargeSelectors();
        renderCustomHouseholdChargesList();
        updateProviderBreakdownPreview();

        activeCarryForward = electricityBillingService.resolveCarriedForwardReadings();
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

    private void updateDefaultRateDisplay() {
        BigDecimal rate = electricityRateService.getCurrentDefaultRate().ratePerKwh();
        defaultRateLabel.setText("₱" + rate.toPlainString() + " / kWh");
    }

    private static BigDecimal tryParseNonNegativeField(String raw) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal val = new BigDecimal(raw.trim());
            return val.compareTo(BigDecimal.ZERO) < 0 ? null : val;
        } catch (NumberFormatException ex) {
            return null;
        }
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
