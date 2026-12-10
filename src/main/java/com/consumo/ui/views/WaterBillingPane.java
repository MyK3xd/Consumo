package com.consumo.ui.views;

import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.WaterBillingCycle;
import com.consumo.service.ValidationException;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Water Billing workspace displayed under Bill Generation -> Water Billing.
 * Delegates all validation, calculations, and persistence strictly to the service layer.
 */
final class WaterBillingPane extends ScrollPane {

    private final WaterRateService waterRateService;
    private final WaterBillingService waterBillingService;
    private final ThemeManager themeManager;

    private final Label defaultRateLabel = new Label();
    private final TextField periodField = new TextField(YearMonth.now().toString());
    private final DatePicker prevDatePicker = new DatePicker(LocalDate.now().minusMonths(1));
    private final DatePicker currDatePicker = new DatePicker(LocalDate.now());
    private final TextField rateOverrideField = new TextField();

    private final TextField mainPrevField = new TextField();
    private final TextField mainCurrField = new TextField();

    private final VBox submetersContainer = new VBox(8);
    private final List<SubmeterRowControls> submeterControls = new ArrayList<>();

    private final TextField basicChargesField = new TextField("0.00");
    private final TextField envChargesField = new TextField("0.00");
    private final TextField scDiscountField = new TextField("0.00");
    private final TextField providerSubtotalField = new TextField("0.00");

    private final CheckBox allocateEnvCheck = new CheckBox("Allocate Environmental Charges to selected households (Consumption-based)");
    private final HBox envParticipantsBox = new HBox(14);
    private final List<CheckBox> envParticipantChecks = new ArrayList<>();

    private final VBox customChargesListBox = new VBox(6);
    private final List<AdditionalChargeInput> customCharges = new ArrayList<>();

    private final Label feedbackLabel = new Label();
    private final VBox previewCard = new VBox(12);
    private final VBox finalizedBillsBox = new VBox(8);

    private List<Consumer> eligibleConsumers = List.of();

    WaterBillingPane(
            WaterRateService waterRateService,
            WaterBillingService waterBillingService,
            ThemeManager themeManager
    ) {
        this.waterRateService = Objects.requireNonNull(waterRateService, "WaterRateService must not be null.");
        this.waterBillingService = Objects.requireNonNull(waterBillingService, "WaterBillingService must not be null.");
        this.themeManager = Objects.requireNonNull(themeManager, "ThemeManager must not be null.");

        getStyleClass().add("page-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        feedbackLabel.setWrapText(true);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);

        previewCard.getStyleClass().add("settings-section");
        previewCard.setMaxWidth(920);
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
        container.setPadding(new Insets(4, 4, 24, 0));
        container.setFillWidth(true);

        setContent(container);
        refresh();
    }

    void refresh() {
        updateDefaultRateDisplay();
        reloadEligibleConsumers();
        refreshFinalizedBillsList();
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

        rateOverrideField.getStyleClass().add("form-input");
        rateOverrideField.setPromptText("Optional (leave blank for default)");

        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(10);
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

        VBox card = new VBox(12, title, rateBar, grid, note);
        card.getStyleClass().add("settings-section");
        card.setMaxWidth(920);
        return card;
    }

    private VBox buildMetersCard() {
        Label title = new Label("Water Meter Readings");
        title.getStyleClass().add("settings-section-title");

        mainPrevField.getStyleClass().add("form-input");
        mainPrevField.setPromptText("Previous (m³)");
        mainCurrField.getStyleClass().add("form-input");
        mainCurrField.setPromptText("Current (m³)");

        GridPane mainGrid = new GridPane();
        mainGrid.setHgap(12);
        mainGrid.setVgap(8);
        mainGrid.add(formLabel("Main Meter (Laguna Water)"), 0, 0);
        mainGrid.add(mainPrevField, 1, 0);
        mainGrid.add(mainCurrField, 2, 0);

        Label subHeading = new Label("HOUSEHOLD SUBMETERS (OWNER EXCLUDED FROM TENANT BILLING)");
        subHeading.getStyleClass().add("settings-group-label");

        VBox card = new VBox(12, title, mainGrid, subHeading, submetersContainer);
        card.getStyleClass().add("settings-section");
        card.setMaxWidth(920);
        return card;
    }

    private VBox buildProviderBillCard() {
        Label title = new Label("Provider Bill (Laguna Water)");
        title.getStyleClass().add("settings-section-title");

        Label desc = new Label(
                "Enter the provider's billed figures. Provider Subtotal already includes VAT; "
                        + "Consumo does not compute separate VAT lines or Sewer Charge."
        );
        desc.getStyleClass().add("settings-section-description");
        desc.setWrapText(true);

        basicChargesField.getStyleClass().add("form-input");
        envChargesField.getStyleClass().add("form-input");
        scDiscountField.getStyleClass().add("form-input");
        providerSubtotalField.getStyleClass().add("form-input");

        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(10);
        grid.add(formLabel("Basic Charges (₱)"), 0, 0);
        grid.add(basicChargesField, 1, 0);
        grid.add(formLabel("Environmental Charges (₱)"), 2, 0);
        grid.add(envChargesField, 3, 0);
        grid.add(formLabel("S.C. Discount (₱)"), 0, 1);
        grid.add(scDiscountField, 1, 1);
        grid.add(formLabel("Provider Subtotal (₱) *"), 2, 1);
        grid.add(providerSubtotalField, 3, 1);

        VBox card = new VBox(12, title, desc, grid);
        card.getStyleClass().add("settings-section");
        card.setMaxWidth(920);
        return card;
    }

    private VBox buildAdditionalChargesCard() {
        Label title = new Label("Additional Charges & Environmental Charge Allocation");
        title.getStyleClass().add("settings-section-title");

        allocateEnvCheck.getStyleClass().add("form-checkbox");
        envParticipantsBox.setAlignment(Pos.CENTER_LEFT);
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
                customCharges.add(added.get());
                renderCustomChargesList();
            }
        });

        HBox customHeader = new HBox(12, formLabel("Other Additional Charges:"), addCustomBtn);
        customHeader.setAlignment(Pos.CENTER_LEFT);

        renderCustomChargesList();

        VBox card = new VBox(12, title, allocateEnvCheck, envParticipantsBox, customHeader, customChargesListBox);
        card.getStyleClass().add("settings-section");
        card.setMaxWidth(920);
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
        card.getStyleClass().add("settings-section");
        card.setMaxWidth(920);
        return card;
    }

    private void reloadEligibleConsumers() {
        Map<String, String[]> preservedInputs = new LinkedHashMap<>();
        for (SubmeterRowControls rc : submeterControls) {
            preservedInputs.put(rc.consumer.id(), new String[]{rc.prevField.getText(), rc.currField.getText()});
        }

        eligibleConsumers = waterBillingService.getEligibleWaterConsumers();
        submetersContainer.getChildren().clear();
        submeterControls.clear();
        envParticipantsBox.getChildren().clear();
        envParticipantChecks.clear();

        if (eligibleConsumers.isEmpty()) {
            Label empty = new Label("No active consumers with an active Water utility assignment. Assign Water under Consumers first.");
            empty.getStyleClass().add("form-helper");
            empty.setWrapText(true);
            submetersContainer.getChildren().add(empty);
            return;
        }

        for (Consumer consumer : eligibleConsumers) {
            TextField prev = new TextField();
            prev.setPromptText("Previous (m³)");
            prev.getStyleClass().add("form-input");
            prev.setPrefWidth(150);

            TextField curr = new TextField();
            curr.setPromptText("Current (m³)");
            curr.getStyleClass().add("form-input");
            curr.setPrefWidth(150);

            String[] existing = preservedInputs.get(consumer.id());
            if (existing != null) {
                prev.setText(existing[0]);
                curr.setText(existing[1]);
            }

            Label nameLbl = new Label(consumer.id() + " — " + consumer.name());
            nameLbl.getStyleClass().add("details-value");
            nameLbl.setMinWidth(210);

            HBox row = new HBox(12, nameLbl, prev, curr);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            submetersContainer.getChildren().add(row);
            submeterControls.add(new SubmeterRowControls(consumer, prev, curr));

            CheckBox envCb = new CheckBox(consumer.name());
            envCb.setSelected(true);
            envCb.setUserData(consumer.id());
            envCb.getStyleClass().add("form-checkbox");
            envParticipantChecks.add(envCb);
            envParticipantsBox.getChildren().add(envCb);
        }
    }

    private void renderCustomChargesList() {
        customChargesListBox.getChildren().clear();
        if (customCharges.isEmpty()) {
            Label none = new Label("No additional custom charges added.");
            none.getStyleClass().add("form-helper");
            customChargesListBox.getChildren().add(none);
            return;
        }
        for (int i = 0; i < customCharges.size(); i++) {
            AdditionalChargeInput charge = customCharges.get(i);
            final int index = i;
            Label text = new Label(charge.description() + "  •  ₱" + charge.amount().toPlainString()
                    + "  •  " + WaterBillingDialogs.formatAllocationMethod(charge.allocationMethod())
                    + "  •  " + charge.participatingConsumerIds().size() + " household(s)");
            text.getStyleClass().add("details-value");

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Button removeBtn = new Button("Remove");
            removeBtn.getStyleClass().add("table-action-danger");
            removeBtn.setOnAction(e -> {
                customCharges.remove(index);
                renderCustomChargesList();
            });

            HBox row = new HBox(10, text, sp, removeBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            customChargesListBox.getChildren().add(row);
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
            renderPreview(saved);
            refreshFinalizedBillsList();
            showFeedback("Finalized and saved water bill " + saved.billId() + " for period " + saved.billingPeriodLabel() + ".", false);
        } catch (ValidationException | StorageException ex) {
            showFeedback(ex.getMessage(), true);
        }
    }

    private WaterBillingRequest buildRequestFromForm() {
        BigDecimal mainPrev = parseRequiredDecimal(mainPrevField.getText(), "Main meter previous reading");
        BigDecimal mainCurr = parseRequiredDecimal(mainCurrField.getText(), "Main meter current reading");

        BigDecimal rateOverride = null;
        if (rateOverrideField.getText() != null && !rateOverrideField.getText().isBlank()) {
            rateOverride = parseRequiredDecimal(rateOverrideField.getText(), "Cycle rate override");
        }

        List<SubmeterReadingInput> readings = new ArrayList<>();
        for (SubmeterRowControls rc : submeterControls) {
            BigDecimal prev = parseRequiredDecimal(rc.prevField.getText(), rc.consumer.name() + " previous reading");
            BigDecimal curr = parseRequiredDecimal(rc.currField.getText(), rc.consumer.name() + " current reading");
            readings.add(new SubmeterReadingInput(rc.consumer.id(), rc.consumer.name(), prev, curr));
        }

        BigDecimal basic = parseOptionalDecimal(basicChargesField.getText(), "Basic Charges");
        BigDecimal env = parseOptionalDecimal(envChargesField.getText(), "Environmental Charges");
        BigDecimal scDiscount = parseOptionalDecimal(scDiscountField.getText(), "S.C. Discount");
        BigDecimal subtotal = parseRequiredDecimal(providerSubtotalField.getText(), "Provider Subtotal");

        ProviderWaterBill providerBill;
        try {
            providerBill = new ProviderWaterBill(basic, env, scDiscount, subtotal);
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
        allCharges.addAll(customCharges);

        return new WaterBillingRequest(
                periodField.getText(),
                prevDatePicker.getValue(),
                currDatePicker.getValue(),
                mainPrev,
                mainCurr,
                readings,
                rateOverride,
                providerBill,
                allCharges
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

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Button viewBtn = new Button("View Statement");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setOnAction(e -> WaterBillingDialogs.showHouseholdStatementDialog(ownerWindow(), themeManager, s));

            HBox row = new HBox(10, info, sp, viewBtn);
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

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Button viewBtn = new Button("View Snapshot");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setOnAction(e -> WaterBillingDialogs.showFinalizedBillSnapshotDialog(ownerWindow(), themeManager, bill));

            HBox row = new HBox(10, summary, sp, viewBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            finalizedBillsBox.getChildren().add(row);
        }
    }

    private void resetForm() {
        mainPrevField.clear();
        mainCurrField.clear();
        rateOverrideField.clear();
        for (SubmeterRowControls rc : submeterControls) {
            rc.prevField.clear();
            rc.currField.clear();
        }
        basicChargesField.setText("0.00");
        envChargesField.setText("0.00");
        scDiscountField.setText("0.00");
        providerSubtotalField.setText("0.00");
        allocateEnvCheck.setSelected(false);
        customCharges.clear();
        renderCustomChargesList();
        previewCard.setVisible(false);
        previewCard.setManaged(false);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);
    }

    private void updateDefaultRateDisplay() {
        BigDecimal rate = waterRateService.getCurrentDefaultRate().ratePerCubicMeter();
        defaultRateLabel.setText("₱" + rate.toPlainString() + " / m³");
    }

    private static VBox metricBox(String title, String value) {
        Label k = new Label(title);
        k.getStyleClass().add("form-helper");
        Label v = new Label(value);
        v.getStyleClass().add("metric-value");
        VBox box = new VBox(4, k, v);
        box.getStyleClass().add("metric-box");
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

    private record SubmeterRowControls(Consumer consumer, TextField prevField, TextField currField) {
    }
}
