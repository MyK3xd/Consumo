package com.consumo.ui.views;

import com.consumo.model.AdditionalChargeAllocation;
import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterChargeLine;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.model.WaterRateEntry;
import com.consumo.service.ValidationException;
import com.consumo.service.WaterRateService;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Modal dialogs for Water Billing: rate management, additional charge entry,
 * concise household statement view, and finalized billing cycle snapshot inspection.
 */
final class WaterBillingDialogs {

    private WaterBillingDialogs() {
    }

    static boolean showWaterRateDialog(
            Window owner,
            ThemeManager themeManager,
            WaterRateService waterRateService
    ) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Water Rate Settings & History");
        dialog.setHeaderText("Manage default water rate per cubic meter (m³)");
        themeManager.applyToDialog(dialog);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        VBox content = new VBox(14);
        content.setPrefWidth(480);
        content.setPadding(new Insets(10, 4, 4, 4));

        Label feedback = new Label();
        feedback.setWrapText(true);
        feedback.setVisible(false);
        feedback.setManaged(false);

        TextField rateField = new TextField(waterRateService.getCurrentDefaultRate().ratePerCubicMeter().toPlainString());
        rateField.getStyleClass().add("form-input");
        DatePicker datePicker = new DatePicker(LocalDate.now());
        datePicker.setEditable(false);
        TextField notesField = new TextField();
        notesField.setPromptText("Optional reason (e.g., Laguna Water rate adjustment)");
        notesField.getStyleClass().add("form-input");

        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(8);
        form.add(label("New Rate (₱/m³) *"), 0, 0);
        form.add(rateField, 1, 0);
        form.add(label("Effective Date *"), 0, 1);
        form.add(datePicker, 1, 1);
        form.add(label("Notes"), 0, 2);
        form.add(notesField, 1, 2);

        Button updateBtn = new Button("Save New Default Rate");
        updateBtn.getStyleClass().add("settings-button-primary");

        VBox historyBox = new VBox(6);
        historyBox.getStyleClass().add("details-card");

        final boolean[] updated = {false};

        Runnable renderHistory = () -> {
            historyBox.getChildren().clear();
            Label heading = new Label("RATE HISTORY");
            heading.getStyleClass().add("settings-group-label");
            historyBox.getChildren().add(heading);

            List<WaterRateEntry> entries = waterRateService.getRateHistory();
            for (int i = entries.size() - 1; i >= 0; i--) {
                WaterRateEntry entry = entries.get(i);
                Label left = new Label(entry.id() + "  •  ₱" + entry.ratePerCubicMeter().toPlainString() + " / m³");
                left.getStyleClass().add("details-value");
                String suffix = entry.effectiveDate() + (entry.notes().isEmpty() ? "" : " — " + entry.notes());
                Label right = new Label(suffix);
                right.getStyleClass().add("settings-path-text");

                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);
                HBox row = new HBox(10, left, sp, right);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("utility-row");
                historyBox.getChildren().add(row);
            }
        };

        updateBtn.setOnAction(event -> {
            try {
                BigDecimal parsed = new BigDecimal(rateField.getText().trim());
                waterRateService.updateDefaultRate(parsed, datePicker.getValue(), notesField.getText());
                updated[0] = true;
                notesField.clear();
                showFeedback(feedback, "Default water rate updated to ₱" + parsed.setScale(2, java.math.RoundingMode.HALF_UP) + "/m³. Existing finalized bills remain unchanged.", false);
                renderHistory.run();
            } catch (NumberFormatException ex) {
                showFeedback(feedback, "Enter a valid positive number for the water rate.", true);
            } catch (ValidationException | StorageException ex) {
                showFeedback(feedback, ex.getMessage(), true);
            }
        });

        renderHistory.run();

        ScrollPane historyScroll = new ScrollPane(historyBox);
        historyScroll.setFitToWidth(true);
        historyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        historyScroll.setPrefViewportHeight(220);
        historyScroll.setMaxHeight(220);
        historyScroll.getStyleClass().add("page-scroll");

        content.getChildren().addAll(feedback, form, updateBtn, historyScroll);
        dialog.getDialogPane().setContent(content);
        dialog.showAndWait();
        return updated[0];
    }

    static Optional<AdditionalChargeInput> showAddAdditionalChargeDialog(
            Window owner,
            ThemeManager themeManager,
            List<Consumer> eligibleHouseholds
    ) {
        Dialog<AdditionalChargeInput> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Add Additional Charge");
        dialog.setHeaderText("Configure an additional charge to distribute across selected households");
        themeManager.applyToDialog(dialog);

        ButtonType addType = new ButtonType("Add Charge", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addType, ButtonType.CANCEL);

        TextField descField = new TextField();
        descField.setPromptText("e.g., Shared Pump Maintenance");
        descField.getStyleClass().add("form-input");

        TextField amountField = new TextField();
        amountField.setPromptText("e.g., 120.00");
        amountField.getStyleClass().add("form-input");

        ComboBox<AllocationMethod> methodCombo = new ComboBox<>();
        methodCombo.getItems().setAll(AllocationMethod.CONSUMPTION_BASED, AllocationMethod.EQUAL);
        methodCombo.getSelectionModel().select(AllocationMethod.CONSUMPTION_BASED);
        methodCombo.getStyleClass().add("settings-combo");
        methodCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(AllocationMethod method) {
                return method == null ? "" : formatAllocationMethod(method);
            }

            @Override
            public AllocationMethod fromString(String s) {
                return null;
            }
        });

        VBox participantsBox = new VBox(6);
        List<CheckBox> checks = new ArrayList<>();
        for (Consumer consumer : eligibleHouseholds) {
            CheckBox cb = new CheckBox(consumer.id() + " — " + consumer.name());
            cb.setSelected(true);
            cb.setUserData(consumer.id());
            cb.getStyleClass().add("form-checkbox");
            checks.add(cb);
            participantsBox.getChildren().add(cb);
        }

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("settings-status-error");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.add(label("Description *"), 0, 0);
        grid.add(descField, 1, 0);
        grid.add(label("Amount (₱) *"), 0, 1);
        grid.add(amountField, 1, 1);
        grid.add(label("Allocation Method *"), 0, 2);
        grid.add(methodCombo, 1, 2);
        grid.add(label("Participants *"), 0, 3);
        grid.add(participantsBox, 1, 3);

        VBox content = new VBox(12, grid, errorLabel);
        content.setPrefWidth(460);
        content.setPadding(new Insets(10, 4, 4, 4));
        dialog.getDialogPane().setContent(content);

        final AdditionalChargeInput[] holder = new AdditionalChargeInput[1];
        Button okBtn = (Button) dialog.getDialogPane().lookupButton(addType);
        okBtn.getStyleClass().add("settings-button-primary");
        okBtn.addEventFilter(ActionEvent.ACTION, event -> {
            String desc = descField.getText() == null ? "" : descField.getText().trim();
            if (desc.isEmpty()) {
                showFeedback(errorLabel, "Charge description is required.", true);
                event.consume();
                return;
            }
            BigDecimal amount;
            try {
                amount = new BigDecimal(amountField.getText().trim());
                if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new NumberFormatException();
                }
            } catch (Exception ex) {
                showFeedback(errorLabel, "Enter a valid positive amount.", true);
                event.consume();
                return;
            }
            List<String> selectedIds = new ArrayList<>();
            for (CheckBox cb : checks) {
                if (cb.isSelected()) {
                    selectedIds.add((String) cb.getUserData());
                }
            }
            if (selectedIds.isEmpty()) {
                showFeedback(errorLabel, "Select at least one participating household.", true);
                event.consume();
                return;
            }
            holder[0] = new AdditionalChargeInput(
                    desc,
                    amount,
                    methodCombo.getValue(),
                    selectedIds,
                    false
            );
        });

        dialog.setResultConverter(btn -> btn == addType ? holder[0] : null);
        return dialog.showAndWait();
    }

    /**
     * Dialog for adding or editing a custom line item (Charge or Deduction) on the
     * water service provider's bill. When {@code rememberedDescriptions} is non-empty,
     * users may pick a remembered description or enter/edit a new one; amounts are
     * never pre-filled for new items.
     */
    static Optional<ProviderBillItem> showProviderBillItemDialog(
            Window owner,
            ThemeManager themeManager,
            List<String> rememberedDescriptions,
            ProviderBillItem existingItem
    ) {
        boolean editing = existingItem != null;
        Dialog<ProviderBillItem> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(editing ? "Edit Provider Bill Item" : "Add Provider Bill Item");
        dialog.setHeaderText(editing
                ? "Update custom provider bill item"
                : "Add a custom charge or deduction from the water service provider's bill");
        themeManager.applyToDialog(dialog);

        ButtonType saveType = new ButtonType(editing ? "Save Item" : "Add Item", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

        boolean useRememberedCombo = rememberedDescriptions != null && !rememberedDescriptions.isEmpty();
        ComboBox<String> descCombo = new ComboBox<>();
        TextField descField = new TextField();

        if (useRememberedCombo) {
            descCombo.setEditable(true);
            descCombo.getItems().setAll(rememberedDescriptions);
            descCombo.setPromptText("Select remembered or type description");
            descCombo.getStyleClass().add("settings-combo");
            descCombo.setMaxWidth(Double.MAX_VALUE);
            if (editing) {
                descCombo.getEditor().setText(existingItem.description());
                descCombo.setValue(existingItem.description());
            }
        } else {
            descField.setPromptText("e.g., Maintenance Fee, Adjustment");
            descField.getStyleClass().add("form-input");
            descField.setMaxWidth(Double.MAX_VALUE);
            if (editing) {
                descField.setText(existingItem.description());
            }
        }

        TextField amountField = new TextField(editing ? existingItem.amount().toPlainString() : "");
        amountField.setPromptText("Enter amount for this cycle (e.g., 50.00)");
        amountField.getStyleClass().add("form-input");

        ComboBox<ProviderBillItemType> typeCombo = new ComboBox<>();
        typeCombo.getItems().setAll(ProviderBillItemType.CHARGE, ProviderBillItemType.DEDUCTION);
        typeCombo.getSelectionModel().select(editing ? existingItem.type() : ProviderBillItemType.CHARGE);
        typeCombo.getStyleClass().add("settings-combo");
        typeCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(ProviderBillItemType type) {
                return type == null ? "" : formatProviderBillItemType(type);
            }

            @Override
            public ProviderBillItemType fromString(String s) {
                return null;
            }
        });

        Label helper = new Label("Provider bill items apply only to the provider bill and owner reconciliation — never automatically to household statements.");
        helper.getStyleClass().add("form-helper");
        helper.setWrapText(true);

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("settings-status-error");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.add(label("Description *"), 0, 0);
        grid.add(useRememberedCombo ? descCombo : descField, 1, 0);
        grid.add(label("Amount (₱) *"), 0, 1);
        grid.add(amountField, 1, 1);
        grid.add(label("Item Type *"), 0, 2);
        grid.add(typeCombo, 1, 2);

        VBox content = new VBox(12, grid, helper, errorLabel);
        content.setPrefWidth(460);
        content.setPadding(new Insets(10, 4, 4, 4));
        dialog.getDialogPane().setContent(content);

        final ProviderBillItem[] holder = new ProviderBillItem[1];
        Button okBtn = (Button) dialog.getDialogPane().lookupButton(saveType);
        okBtn.getStyleClass().add("settings-button-primary");
        okBtn.addEventFilter(ActionEvent.ACTION, event -> {
            String rawDesc = useRememberedCombo
                    ? (descCombo.getEditor().getText() != null ? descCombo.getEditor().getText() : descCombo.getValue())
                    : descField.getText();
            String desc = rawDesc == null ? "" : rawDesc.trim();
            if (desc.isEmpty()) {
                showFeedback(errorLabel, "Item description is required.", true);
                event.consume();
                return;
            }
            BigDecimal amount;
            try {
                amount = new BigDecimal(amountField.getText().trim());
                if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new NumberFormatException();
                }
            } catch (Exception ex) {
                showFeedback(errorLabel, "Enter a valid positive amount greater than zero.", true);
                event.consume();
                return;
            }
            holder[0] = new ProviderBillItem(desc, amount, typeCombo.getValue());
        });

        dialog.setResultConverter(btn -> btn == saveType ? holder[0] : null);
        return dialog.showAndWait();
    }

    /**
     * Displays a concise, paper-saving household water statement slip containing ONLY
     * household-relevant information (no provider breakdown, no VAT line, no owner reconciliation).
     */
    static void showHouseholdStatementDialog(
            Window owner,
            ThemeManager themeManager,
            HouseholdWaterStatement statement
    ) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Household Water Statement — " + statement.householdNameSnapshot());
        dialog.setHeaderText(null);
        themeManager.applyToDialog(dialog);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        VBox slip = new VBox(10);
        slip.getStyleClass().add("statement-slip");
        slip.setPrefWidth(390);

        Label brand = new Label("CONSUMO  •  WATER BILLING STATEMENT");
        brand.getStyleClass().add("settings-group-label");

        Label household = new Label(statement.householdNameSnapshot());
        household.getStyleClass().add("page-title");

        Label period = new Label("Billing Period: " + statement.billingPeriodLabel());
        period.getStyleClass().add("details-value");

        Label dates = new Label("Reading Dates: " + statement.previousReadingDate() + " to " + statement.currentReadingDate());
        dates.getStyleClass().add("settings-path-text");

        GridPane readingsGrid = new GridPane();
        readingsGrid.setHgap(16);
        readingsGrid.setVgap(6);
        readingsGrid.add(label("Previous Reading"), 0, 0);
        readingsGrid.add(val(statement.previousReading().stripTrailingZeros().toPlainString() + " m³"), 1, 0);
        readingsGrid.add(label("Current Reading"), 0, 1);
        readingsGrid.add(val(statement.currentReading().stripTrailingZeros().toPlainString() + " m³"), 1, 1);
        readingsGrid.add(label("Consumption"), 0, 2);
        readingsGrid.add(val(statement.consumptionCubicMeters().stripTrailingZeros().toPlainString() + " m³"), 1, 2);
        readingsGrid.add(label("Applied Water Rate"), 0, 3);
        readingsGrid.add(val("₱" + statement.appliedRate().toPlainString() + " / m³"), 1, 3);

        VBox chargesBox = new VBox(6);
        chargesBox.getChildren().add(lineRow("Water Charge", "₱" + statement.waterCharge().toPlainString(), false));

        for (HouseholdWaterChargeLine line : statement.additionalCharges()) {
            chargesBox.getChildren().add(lineRow(line.description(), "₱" + line.amount().toPlainString(), false));
        }

        HBox totalRow = lineRow("TOTAL AMOUNT DUE", "₱" + statement.totalAmountDue().toPlainString(), true);

        slip.getChildren().addAll(
                brand,
                household,
                period,
                dates,
                new Separator(),
                readingsGrid,
                new Separator(),
                chargesBox,
                new Separator(),
                totalRow
        );

        dialog.getDialogPane().setContent(slip);
        dialog.showAndWait();
    }

    static void showFinalizedBillSnapshotDialog(
            Window owner,
            ThemeManager themeManager,
            WaterBillingCycle cycle
    ) {
        showFinalizedBillSnapshotDialog(owner, themeManager, cycle, List.of());
    }

    static void showFinalizedBillSnapshotDialog(
            Window owner,
            ThemeManager themeManager,
            WaterBillingCycle cycle,
            List<MeterReadingCorrection> readingCorrections
    ) {
        showFinalizedBillSnapshotDialog(owner, themeManager, cycle, readingCorrections, null);
    }

    static void showFinalizedBillSnapshotDialog(
            Window owner,
            ThemeManager themeManager,
            WaterBillingCycle cycle,
            List<MeterReadingCorrection> readingCorrections,
            java.util.function.Consumer<Window> onGeneratePdf
    ) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Water Bill Snapshot — " + cycle.billId());
        dialog.setHeaderText(cycle.billId() + "  •  Period " + cycle.billingPeriodLabel()
                + "  (" + cycle.previousReadingDate() + " to " + cycle.currentReadingDate() + ")");
        themeManager.applyToDialog(dialog);

        if (onGeneratePdf != null && cycle.status() == WaterBillStatus.FINALIZED) {
            ButtonType generatePdfType = new ButtonType("Generate PDF", ButtonBar.ButtonData.LEFT);
            dialog.getDialogPane().getButtonTypes().addAll(generatePdfType, ButtonType.CLOSE);
            Button pdfBtn = (Button) dialog.getDialogPane().lookupButton(generatePdfType);
            if (pdfBtn != null) {
                pdfBtn.getStyleClass().add("settings-button-primary");
                pdfBtn.addEventFilter(ActionEvent.ACTION, event -> {
                    event.consume();
                    Window dialogWindow = dialog.getDialogPane().getScene() == null
                            ? owner
                            : dialog.getDialogPane().getScene().getWindow();
                    onGeneratePdf.accept(dialogWindow);
                });
            }
        } else {
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        }

        VBox body = new VBox(14);
        body.setPrefWidth(560);
        body.setPadding(new Insets(8, 4, 8, 4));

        // 1. Volumes & Rate
        VBox volCard = new VBox(6);
        volCard.getStyleClass().add("details-card");
        Label volHeading = new Label("METER VOLUMES, STATUS & APPLIED RATE");
        volHeading.getStyleClass().add("settings-group-label");
        volCard.getChildren().addAll(
                volHeading,
                lineRow("Billing Status", cycle.status().name()
                        + (cycle.finalizedDate() == null ? "" : " (Finalized " + cycle.finalizedDate() + ")"), false),
                lineRow("Main Meter Reading", cycle.mainPreviousReading().stripTrailingZeros().toPlainString()
                        + " → " + cycle.mainCurrentReading().stripTrailingZeros().toPlainString()
                        + " (" + cycle.mainConsumption().stripTrailingZeros().toPlainString() + " m³)", false),
                lineRow("Combined Household Submeters", cycle.combinedHouseholdConsumption().stripTrailingZeros().toPlainString() + " m³", false),
                lineRow("Unaccounted Water (Volume Difference)", cycle.unaccountedWater().stripTrailingZeros().toPlainString() + " m³", false),
                lineRow("Applied Water Rate", "₱" + cycle.appliedRate().toPlainString() + " / m³"
                        + (cycle.rateOverridden() ? " (Cycle Override)" : " (Default)"), false)
        );
        if (cycle.householdConsumptionExceedsMain()) {
            Label warn = new Label("Note: Combined household submeter consumption exceeded main meter consumption in this cycle.");
            warn.getStyleClass().add("settings-status-error");
            warn.setWrapText(true);
            volCard.getChildren().add(warn);
        }
        body.getChildren().add(volCard);

        // 2. Provider Bill & Reconciliation
        VBox recCard = new VBox(6);
        recCard.getStyleClass().add("details-card");
        Label recHeading = new Label("PROVIDER BILL & OWNER RECONCILIATION");
        recHeading.getStyleClass().add("settings-group-label");
        recCard.getChildren().addAll(
                recHeading,
                lineRow("Water Service Provider", cycle.providerBill().providerName(), false),
                lineRow("Basic Charges", "₱" + cycle.providerBill().basicCharges().toPlainString(), false),
                lineRow("Environmental Charges", "₱" + cycle.providerBill().environmentalCharges().toPlainString(), false),
                lineRow("Sewer Charge", "₱" + cycle.providerBill().sewerCharge().toPlainString(), false),
                lineRow("S.C. Discount", "−₱" + cycle.providerBill().seniorCitizenDiscount().toPlainString(), false),
                lineRow("VAT", "₱" + cycle.providerBill().vat().toPlainString(), false)
        );
        for (ProviderBillItem item : cycle.providerBill().customItems()) {
            String prefix = item.type() == ProviderBillItemType.DEDUCTION ? "−₱" : "+₱";
            recCard.getChildren().add(lineRow(
                    item.description() + " (" + formatProviderBillItemType(item.type()) + ")",
                    prefix + item.amount().toPlainString(),
                    false
            ));
        }
        recCard.getChildren().addAll(
                lineRow("Calculated Breakdown", "₱" + cycle.providerBill().calculatedBreakdownTotal().toPlainString(), false),
                lineRow("Provider Subtotal", "₱" + cycle.providerBill().providerSubtotal().toPlainString(), true)
        );
        if (cycle.providerBill().hasSubtotalDiscrepancy()) {
            BigDecimal diff = cycle.providerBill().subtotalDiscrepancy();
            String sign = diff.compareTo(BigDecimal.ZERO) > 0 ? "+" : "−";
            recCard.getChildren().add(lineRow(
                    "Subtotal Discrepancy (Entered vs. Breakdown)",
                    sign + "₱" + diff.abs().toPlainString(),
                    false
            ));
        }
        recCard.getChildren().addAll(
                new Separator(),
                lineRow("Total Household Collections", "₱" + cycle.reconciliation().totalHouseholdCollections().toPlainString(), false),
                lineRow("Owner's Remaining Responsibility", "₱" + cycle.reconciliation().ownerRemainingResponsibility().toPlainString(), true)
        );
        if (cycle.reconciliation().hasExcessCollections()) {
            recCard.getChildren().add(
                    lineRow("Excess Collections (Above Provider Subtotal)", "₱" + cycle.reconciliation().excessCollections().toPlainString(), true)
            );
        }
        body.getChildren().add(recCard);

        // 3. Additional Charges Snapshot
        VBox chargesCard = new VBox(6);
        chargesCard.getStyleClass().add("details-card");
        Label cHeading = new Label("ADDITIONAL CHARGE ALLOCATIONS");
        cHeading.getStyleClass().add("settings-group-label");
        chargesCard.getChildren().add(cHeading);
        if (cycle.additionalCharges().isEmpty()) {
            Label none = new Label("No additional charges were applied in this billing cycle.");
            none.getStyleClass().add("form-helper");
            chargesCard.getChildren().add(none);
        } else {
            for (AdditionalChargeAllocation alloc : cycle.additionalCharges()) {
                Label title = new Label(alloc.description() + " — ₱" + alloc.totalAmount().toPlainString()
                        + " (" + formatAllocationMethod(alloc.allocationMethod()) + ")");
                title.getStyleClass().add("details-value");
                StringBuilder shares = new StringBuilder();
                for (Map.Entry<String, BigDecimal> e : alloc.householdAllocations().entrySet()) {
                    if (!shares.isEmpty()) {
                        shares.append("   |   ");
                    }
                    shares.append(e.getKey()).append(": ₱").append(e.getValue().toPlainString());
                }
                Label detail = new Label(shares.toString());
                detail.getStyleClass().add("settings-path-text");
                detail.setWrapText(true);
                VBox box = new VBox(2, title, detail);
                box.getStyleClass().add("utility-row");
                chargesCard.getChildren().add(box);
            }
        }
        body.getChildren().add(chargesCard);

        // 4. Manual Previous-Reading Corrections (if any were recorded)
        if (readingCorrections != null && !readingCorrections.isEmpty()) {
            VBox corrCard = new VBox(6);
            corrCard.getStyleClass().add("details-card");
            Label corrHeading = new Label("MANUAL PREVIOUS-READING CORRECTIONS");
            corrHeading.getStyleClass().add("settings-group-label");
            corrCard.getChildren().add(corrHeading);
            for (MeterReadingCorrection c : readingCorrections) {
                Label title = new Label(c.meterLabel()
                        + ": Auto-filled " + c.originalAutoFilledReading().stripTrailingZeros().toPlainString()
                        + " m³ → Corrected " + c.correctedPreviousReading().stripTrailingZeros().toPlainString() + " m³");
                title.getStyleClass().add("details-value");
                title.setWrapText(true);
                String sourceInfo = c.sourceBillId().isEmpty() ? "" : " (from " + c.sourceBillId() + ")";
                Label reason = new Label("Reason: " + c.reason() + sourceInfo);
                reason.getStyleClass().add("settings-path-text");
                reason.setWrapText(true);
                VBox box = new VBox(2, title, reason);
                box.getStyleClass().add("utility-row");
                corrCard.getChildren().add(box);
            }
            body.getChildren().add(corrCard);
        }

        // 5. Household Statements Snapshot
        VBox stCard = new VBox(8);
        stCard.getStyleClass().add("details-card");
        Label stHeading = new Label("HOUSEHOLD STATEMENTS (SAVED SNAPSHOT)");
        stHeading.getStyleClass().add("settings-group-label");
        stCard.getChildren().add(stHeading);
        for (HouseholdWaterStatement s : cycle.householdStatements()) {
            Label title = new Label(s.householdNameSnapshot() + " (" + s.consumerId() + ")  —  ₱"
                    + s.totalAmountDue().toPlainString());
            title.getStyleClass().add("details-value");
            Label sub = new Label("Readings: "
                    + s.previousReading().stripTrailingZeros().toPlainString() + " → "
                    + s.currentReading().stripTrailingZeros().toPlainString()
                    + " (" + s.consumptionCubicMeters().stripTrailingZeros().toPlainString() + " m³)");
            sub.getStyleClass().add("settings-path-text");
            VBox leftBox = new VBox(2, title, sub);

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);
            Button viewBtn = new Button("View Statement");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setOnAction(e -> showHouseholdStatementDialog(dialog.getDialogPane().getScene().getWindow(), themeManager, s));
            HBox row = new HBox(10, leftBox, sp, viewBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            stCard.getChildren().add(row);
        }
        body.getChildren().add(stCard);

        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(500);
        scroll.getStyleClass().add("page-scroll");

        dialog.getDialogPane().setContent(scroll);
        dialog.showAndWait();
    }

    static String formatAllocationMethod(AllocationMethod method) {
        return switch (method) {
            case EQUAL -> "Equal Distribution";
            case CONSUMPTION_BASED -> "Consumption-Based";
        };
    }

    static String formatProviderBillItemType(ProviderBillItemType type) {
        return switch (type) {
            case CHARGE -> "Charge";
            case DEDUCTION -> "Deduction";
        };
    }

    private static HBox lineRow(String leftText, String rightText, boolean bold) {
        Label left = new Label(leftText);
        left.getStyleClass().add(bold ? "form-label" : "settings-path-text");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        Label right = new Label(rightText);
        right.getStyleClass().add(bold ? "statement-total" : "details-value");
        HBox row = new HBox(12, left, sp, right);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Label label(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("form-label");
        return l;
    }

    private static Label val(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("details-value");
        return l;
    }

    private static void showFeedback(Label label, String message, boolean isError) {
        label.setText(message);
        label.getStyleClass().removeAll("settings-status-success", "settings-status-error");
        label.getStyleClass().add(isError ? "settings-status-error" : "settings-status-success");
        label.setVisible(true);
        label.setManaged(true);
    }
}
