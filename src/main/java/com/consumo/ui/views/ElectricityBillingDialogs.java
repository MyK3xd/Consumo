package com.consumo.ui.views;

import com.consumo.model.AllocationMethod;
import com.consumo.model.Consumer;
import com.consumo.model.ElectricityBillStatus;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.ElectricityChargeAllocation;
import com.consumo.model.ElectricityChargeInput;
import com.consumo.model.ElectricityRateEntry;
import com.consumo.model.HouseholdElectricityChargeLine;
import com.consumo.model.HouseholdElectricityStatement;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderElectricityBill;
import com.consumo.service.ElectricityRateService;
import com.consumo.service.ValidationException;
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
 * Modal dialogs for Electricity Billing: agreed rate management & history,
 * custom household additional charge entry, concise household electricity statement view,
 * and immutable finalized electricity billing snapshot inspection.
 */
final class ElectricityBillingDialogs {

    private ElectricityBillingDialogs() {
    }

    static boolean showElectricityRateDialog(
            Window owner,
            ThemeManager themeManager,
            ElectricityRateService electricityRateService
    ) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Electricity Rate Settings & History");
        dialog.setHeaderText("Manage agreed electricity rate per kWh (initial reference: ₱15.77/kWh)");
        themeManager.applyToDialog(dialog);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        VBox content = new VBox(14);
        content.setPrefWidth(480);
        content.setPadding(new Insets(10, 4, 4, 4));

        Label feedback = new Label();
        feedback.setWrapText(true);
        feedback.setVisible(false);
        feedback.setManaged(false);

        TextField rateField = new TextField(electricityRateService.getCurrentDefaultRate().ratePerKwh().toPlainString());
        rateField.getStyleClass().add("form-input");
        DatePicker datePicker = new DatePicker(LocalDate.now());
        datePicker.setEditable(false);
        TextField notesField = new TextField();
        notesField.setPromptText("Optional reason (e.g., Updated agreed kWh rate)");
        notesField.getStyleClass().add("form-input");

        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(8);
        form.add(label("New Agreed Rate (₱/kWh) *"), 0, 0);
        form.add(rateField, 1, 0);
        form.add(label("Effective Date *"), 0, 1);
        form.add(datePicker, 1, 1);
        form.add(label("Notes"), 0, 2);
        form.add(notesField, 1, 2);

        Button updateBtn = new Button("Save New Agreed Rate");
        updateBtn.getStyleClass().add("settings-button-primary");

        VBox historyBox = new VBox(6);
        historyBox.getStyleClass().add("details-card");

        final boolean[] updated = {false};

        Runnable renderHistory = () -> {
            historyBox.getChildren().clear();
            Label heading = new Label("RATE HISTORY");
            heading.getStyleClass().add("settings-group-label");
            historyBox.getChildren().add(heading);

            List<ElectricityRateEntry> entries = electricityRateService.getRateHistory();
            for (int i = entries.size() - 1; i >= 0; i--) {
                ElectricityRateEntry entry = entries.get(i);
                Label left = new Label(entry.id() + "  •  ₱" + entry.ratePerKwh().toPlainString() + " / kWh");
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
                electricityRateService.updateDefaultRate(parsed, datePicker.getValue(), notesField.getText());
                updated[0] = true;
                notesField.clear();
                showFeedback(
                        feedback,
                        "Agreed electricity rate updated to ₱"
                                + parsed.setScale(2, java.math.RoundingMode.HALF_UP)
                                + "/kWh. Existing finalized bills remain unchanged.",
                        false
                );
                renderHistory.run();
            } catch (NumberFormatException ex) {
                showFeedback(feedback, "Enter a valid positive number for the electricity rate.", true);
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

    static Optional<ElectricityChargeInput> showAddHouseholdChargeDialog(
            Window owner,
            ThemeManager themeManager,
            List<Consumer> eligibleHouseholds
    ) {
        Dialog<ElectricityChargeInput> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Add Household Electricity Additional Charge");
        dialog.setHeaderText("Configure an additional household charge distinct from provider bill items");
        themeManager.applyToDialog(dialog);

        ButtonType addType = new ButtonType("Add Charge", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addType, ButtonType.CANCEL);

        TextField descField = new TextField();
        descField.setPromptText("e.g., Shared Hallway Lighting");
        descField.getStyleClass().add("form-input");

        TextField amountField = new TextField();
        amountField.setPromptText("e.g., 150.00");
        amountField.getStyleClass().add("form-input");

        ComboBox<AllocationMethod> methodCombo = new ComboBox<>();
        methodCombo.getItems().setAll(AllocationMethod.CONSUMPTION_BASED, AllocationMethod.EQUAL);
        methodCombo.getSelectionModel().select(AllocationMethod.CONSUMPTION_BASED);
        methodCombo.getStyleClass().add("settings-combo");
        methodCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(AllocationMethod method) {
                return method == null ? "" : WaterBillingDialogs.formatAllocationMethod(method);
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

        final ElectricityChargeInput[] holder = new ElectricityChargeInput[1];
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
            holder[0] = ElectricityChargeInput.customHouseholdCharge(
                    desc,
                    amount,
                    methodCombo.getValue(),
                    selectedIds
            );
        });

        dialog.setResultConverter(btn -> btn == addType ? holder[0] : null);
        return dialog.showAndWait();
    }

    /**
     * Displays a concise household electricity billing statement slip containing ONLY
     * household-relevant information (no provider breakdown, no unaccounted electricity, no owner reconciliation).
     */
    static void showHouseholdStatementDialog(
            Window owner,
            ThemeManager themeManager,
            HouseholdElectricityStatement statement
    ) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Household Electricity Statement — " + statement.householdNameSnapshot());
        dialog.setHeaderText(null);
        themeManager.applyToDialog(dialog);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        VBox slip = new VBox(10);
        slip.getStyleClass().add("statement-slip");
        slip.setPrefWidth(390);

        Label brand = new Label("CONSUMO  •  ELECTRICITY BILLING STATEMENT");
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
        readingsGrid.add(val(statement.previousReading().stripTrailingZeros().toPlainString() + " kWh"), 1, 0);
        readingsGrid.add(label("Current Reading"), 0, 1);
        readingsGrid.add(val(statement.currentReading().stripTrailingZeros().toPlainString() + " kWh"), 1, 1);
        readingsGrid.add(label("Consumption"), 0, 2);
        readingsGrid.add(val(statement.consumptionKwh().stripTrailingZeros().toPlainString() + " kWh"), 1, 2);
        readingsGrid.add(label("Applied Agreed Rate"), 0, 3);
        readingsGrid.add(val("₱" + statement.appliedRate().toPlainString() + " / kWh"), 1, 3);

        VBox chargesBox = new VBox(6);
        chargesBox.getChildren().add(lineRow("Electricity Base Charge", "₱" + statement.electricityCharge().toPlainString(), false));

        for (HouseholdElectricityChargeLine line : statement.additionalCharges()) {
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
            ElectricityBillingCycle cycle,
            List<MeterReadingCorrection> readingCorrections,
            java.util.function.Consumer<Window> onGeneratePdf
    ) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Electricity Bill Snapshot — " + cycle.billId());
        dialog.setHeaderText(cycle.billId() + "  •  Period " + cycle.billingPeriodLabel()
                + "  (" + cycle.previousReadingDate() + " to " + cycle.currentReadingDate() + ")");
        themeManager.applyToDialog(dialog);

        if (onGeneratePdf != null && cycle.status() == ElectricityBillStatus.FINALIZED) {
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
        body.setPrefWidth(580);
        body.setPadding(new Insets(8, 4, 8, 4));

        // 1. Meter Consumption & Rate
        VBox volCard = new VBox(6);
        volCard.getStyleClass().add("details-card");
        Label volHeading = new Label("METER CONSUMPTION (kWh), STATUS & APPLIED RATE");
        volHeading.getStyleClass().add("settings-group-label");
        volCard.getChildren().addAll(
                volHeading,
                lineRow("Billing Status", cycle.status().name()
                        + (cycle.finalizedDate() == null ? "" : " (Finalized " + cycle.finalizedDate() + ")"), false),
                lineRow("Main Meter Reading", cycle.mainPreviousReading().stripTrailingZeros().toPlainString()
                        + " → " + cycle.mainCurrentReading().stripTrailingZeros().toPlainString()
                        + " (" + cycle.mainConsumption().stripTrailingZeros().toPlainString() + " kWh)", false),
                lineRow("Combined Household Submeters", cycle.combinedHouseholdConsumption().stripTrailingZeros().toPlainString() + " kWh", false),
                lineRow("Unaccounted Electricity (kWh Difference)", cycle.unaccountedElectricity().stripTrailingZeros().toPlainString() + " kWh", false),
                lineRow("Applied Agreed Rate", "₱" + cycle.appliedRate().toPlainString() + " / kWh"
                        + (cycle.rateOverridden() ? " (Cycle Override)" : " (Agreed Default)"), false)
        );
        if (cycle.householdConsumptionExceedsMain()) {
            Label warn = new Label("Note: Combined household submeter consumption exceeded main meter consumption in this cycle.");
            warn.getStyleClass().add("settings-status-error");
            warn.setWrapText(true);
            volCard.getChildren().add(warn);
        }
        body.getChildren().add(volCard);

        // 2. Provider Bill Breakdown & Owner Reconciliation
        ProviderElectricityBill pb = cycle.providerBill();
        VBox recCard = new VBox(6);
        recCard.getStyleClass().add("details-card");
        Label recHeading = new Label("ELECTRICITY PROVIDER BILL & OWNER RECONCILIATION");
        recHeading.getStyleClass().add("settings-group-label");

        String lifelinePrefix = pb.lifelineType() == ProviderBillItemType.DEDUCTION ? "−₱" : "₱";
        String lifelineLabel = "Lifeline (" + WaterBillingDialogs.formatProviderBillItemType(pb.lifelineType()) + ")";

        recCard.getChildren().addAll(
                recHeading,
                lineRow("Electricity Service Provider", pb.providerName(), false),
                lineRow("Generation", "₱" + pb.generation().toPlainString(), false),
                lineRow("Transmission", "₱" + pb.transmission().toPlainString(), false),
                lineRow("System Loss", "₱" + pb.systemLoss().toPlainString(), false),
                lineRow("Distribution", "₱" + pb.distribution().toPlainString(), false),
                lineRow("S.C. Discount (Deduction)", "−₱" + pb.seniorCitizenDiscount().toPlainString(), false),
                lineRow("Government Taxes", "₱" + pb.governmentTaxes().toPlainString(), false),
                lineRow("Universal Charges", "₱" + pb.universalCharges().toPlainString(), false),
                lineRow("FIT-ALL", "₱" + pb.fitAll().toPlainString(), false),
                lineRow("GEA-ALL", "₱" + pb.geaAll().toPlainString(), false),
                lineRow(lifelineLabel, lifelinePrefix + pb.lifeline().toPlainString(), false),
                lineRow("Other Charges", "₱" + pb.otherCharges().toPlainString(), false)
        );
        for (ProviderBillItem item : pb.customItems()) {
            String prefix = item.type() == ProviderBillItemType.DEDUCTION ? "−₱" : "+₱";
            recCard.getChildren().add(lineRow(
                    item.description() + " (" + WaterBillingDialogs.formatProviderBillItemType(item.type()) + ")",
                    prefix + item.amount().toPlainString(),
                    false
            ));
        }
        recCard.getChildren().addAll(
                lineRow("Calculated Breakdown", "₱" + pb.calculatedBreakdownTotal().toPlainString(), false),
                lineRow("Provider Subtotal", "₱" + pb.providerSubtotal().toPlainString(), true)
        );
        if (pb.hasSubtotalDiscrepancy()) {
            BigDecimal diff = pb.subtotalDiscrepancy();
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
                    lineRow("Surplus / Excess Collections (Above Provider Subtotal)", "₱" + cycle.reconciliation().excessCollections().toPlainString(), true)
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
            for (ElectricityChargeAllocation alloc : cycle.additionalCharges()) {
                String sourceBadge = alloc.providerComponentSource() ? "Provider Component" : "Household Charge";
                Label title = new Label(alloc.description() + " — ₱" + alloc.totalAmount().toPlainString()
                        + " (" + WaterBillingDialogs.formatAllocationMethod(alloc.allocationMethod())
                        + " • " + sourceBadge + ")");
                title.getStyleClass().add("details-value");
                title.setWrapText(true);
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

        // 4. Manual Previous-Reading Corrections (if any)
        if (readingCorrections != null && !readingCorrections.isEmpty()) {
            VBox corrCard = new VBox(6);
            corrCard.getStyleClass().add("details-card");
            Label corrHeading = new Label("MANUAL PREVIOUS-READING CORRECTIONS");
            corrHeading.getStyleClass().add("settings-group-label");
            corrCard.getChildren().add(corrHeading);
            for (MeterReadingCorrection c : readingCorrections) {
                Label title = new Label(c.meterLabel()
                        + ": Auto-filled " + c.originalAutoFilledReading().stripTrailingZeros().toPlainString()
                        + " kWh → Corrected " + c.correctedPreviousReading().stripTrailingZeros().toPlainString() + " kWh");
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
        for (HouseholdElectricityStatement s : cycle.householdStatements()) {
            Label title = new Label(s.householdNameSnapshot() + " (" + s.consumerId() + ")  —  ₱"
                    + s.totalAmountDue().toPlainString());
            title.getStyleClass().add("details-value");
            Label sub = new Label("Readings: "
                    + s.previousReading().stripTrailingZeros().toPlainString() + " → "
                    + s.currentReading().stripTrailingZeros().toPlainString()
                    + " (" + s.consumptionKwh().stripTrailingZeros().toPlainString() + " kWh)"
                    + "  •  Base ₱" + s.electricityCharge().toPlainString()
                    + (s.additionalCharges().isEmpty() ? "" : " + ₱" + s.additionalChargesTotal().toPlainString() + " add'l"));
            sub.getStyleClass().add("settings-path-text");
            sub.setWrapText(true);
            VBox leftBox = new VBox(2, title, sub);
            HBox.setHgrow(leftBox, Priority.ALWAYS);

            Button viewBtn = new Button("View Statement");
            viewBtn.getStyleClass().add("table-action-button");
            viewBtn.setMinWidth(Region.USE_PREF_SIZE);
            viewBtn.setOnAction(e -> showHouseholdStatementDialog(dialog.getDialogPane().getScene().getWindow(), themeManager, s));
            HBox row = new HBox(10, leftBox, viewBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("utility-row");
            stCard.getChildren().add(row);
        }
        body.getChildren().add(stCard);

        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(520);
        scroll.getStyleClass().add("page-scroll");

        dialog.getDialogPane().setContent(scroll);
        dialog.showAndWait();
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
