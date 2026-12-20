package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.backup.BackupException;
import com.consumo.backup.BackupRecord;
import com.consumo.backup.RestoreResult;
import com.consumo.model.AllocationMethod;
import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.Consumer;
import com.consumo.model.ElectricityBillStatus;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.ElectricityChargeInput;
import com.consumo.model.ElectricityProviderComponent;
import com.consumo.model.ElectricityRateEntry;
import com.consumo.model.HouseholdElectricityStatement;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.PdfExportResult;
import com.consumo.model.PdfOverwritePolicy;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderElectricityBill;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.StatementPdfLayoutMode;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillingCycle;
import com.consumo.storage.StorageConfig;
import com.consumo.storage.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElectricityBillingTest {

    @TempDir
    Path tempDir;

    @Test
    void validatesMeterReadingsCalculatesConsumptionUnaccountedAndFlagsDiscrepancy() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext ctx = AppContext.initialize(config);

        Consumer hhA = ctx.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.ELECTRICITY));
        Consumer hhB = ctx.getConsumerService().registerConsumer("Household B", "", "", List.of(UtilityType.ELECTRICITY));

        ProviderElectricityBill providerBill = simpleProviderBill("Meralco", new BigDecimal("2500.00"), new BigDecimal("200.00"));

        // 1. Valid consumption & unaccounted electricity (Main = 150 kWh, HH = 60 + 40 = 100 kWh -> Unaccounted = 50 kWh)
        ElectricityBillingCycle preview = ctx.getElectricityBillingService().previewBillingCycle(new ElectricityBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("1000"),
                new BigDecimal("1150"),
                List.of(
                        new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("100"), new BigDecimal("160")),
                        new SubmeterReadingInput(hhB.id(), hhB.name(), new BigDecimal("200"), new BigDecimal("240"))
                ),
                null,
                providerBill,
                List.of()
        ));

        assertEquals(0, new BigDecimal("150").compareTo(preview.mainConsumption()));
        assertEquals(0, new BigDecimal("100").compareTo(preview.combinedHouseholdConsumption()));
        assertEquals(0, new BigDecimal("50").compareTo(preview.unaccountedElectricity()));
        assertFalse(preview.householdConsumptionExceedsMain());

        // Agreed initial rate ₱15.77/kWh applied: 60 * 15.77 = 946.20, 40 * 15.77 = 630.80
        assertEquals(new BigDecimal("15.77"), preview.appliedRate());
        assertEquals(new BigDecimal("946.20"), preview.householdStatements().get(0).electricityCharge());
        assertEquals(new BigDecimal("630.80"), preview.householdStatements().get(1).electricityCharge());
        assertEquals(new BigDecimal("1577.00"), preview.reconciliation().totalHouseholdCollections());
        // Unaccounted 50 kWh is NOT charged to households!

        // 2. Household consumption exceeding main meter consumption is flagged
        ElectricityBillingCycle exceedsPreview = ctx.getElectricityBillingService().previewBillingCycle(new ElectricityBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("1000"),
                new BigDecimal("1080"), // Main = 80 kWh < 100 kWh combined
                List.of(
                        new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("100"), new BigDecimal("160")),
                        new SubmeterReadingInput(hhB.id(), hhB.name(), new BigDecimal("200"), new BigDecimal("240"))
                ),
                null,
                providerBill,
                List.of()
        ));
        assertTrue(exceedsPreview.householdConsumptionExceedsMain());
        assertEquals(0, new BigDecimal("-20").compareTo(exceedsPreview.unaccountedElectricity()));

        // 3. Negative readings rejected
        assertThrows(ValidationException.class, () -> ctx.getElectricityBillingService().previewBillingCycle(
                new ElectricityBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("-1"),
                        new BigDecimal("100"),
                        List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), BigDecimal.ZERO, new BigDecimal("10"))),
                        null,
                        providerBill,
                        List.of()
                )
        ));

        // 4. Current reading lower than previous reading rejected
        assertThrows(ValidationException.class, () -> ctx.getElectricityBillingService().previewBillingCycle(
                new ElectricityBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("100"),
                        new BigDecimal("150"),
                        List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("50"), new BigDecimal("49"))),
                        null,
                        providerBill,
                        List.of()
                )
        ));
    }

    @Test
    void managesAgreedElectricityRateHistoryAndPreservesFinalizedRate() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext ctx = AppContext.initialize(config);

        // Initial agreed rate is ₱15.77/kWh
        ElectricityRateEntry initial = ctx.getElectricityRateService().getCurrentDefaultRate();
        assertEquals("ER001", initial.id());
        assertEquals(new BigDecimal("15.77"), initial.ratePerKwh());

        Consumer hhA = ctx.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.ELECTRICITY));
        ElectricityBillingCycle bill1 = ctx.getElectricityBillingService().finalizeBillingCycle(
                new ElectricityBillingRequest(
                        "2026-11",
                        LocalDate.of(2026, 10, 10),
                        LocalDate.of(2026, 11, 10),
                        new BigDecimal("500"),
                        new BigDecimal("550"),
                        List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("10"), new BigDecimal("30"))),
                        null,
                        simpleProviderBill("Meralco", new BigDecimal("600.00"), BigDecimal.ZERO),
                        List.of()
                ),
                LocalDate.of(2026, 11, 12)
        );
        assertEquals(new BigDecimal("15.77"), bill1.appliedRate());
        assertEquals(new BigDecimal("315.40"), bill1.householdStatements().get(0).electricityCharge());

        // Update agreed rate to ₱16.50/kWh -> history grows, bill1 retains ₱15.77/kWh, future cycle uses ₱16.50/kWh
        ElectricityRateEntry updated = ctx.getElectricityRateService().updateDefaultRate(
                new BigDecimal("16.50"),
                LocalDate.of(2026, 12, 1),
                "New agreed kWh rate"
        );
        assertEquals("ER002", updated.id());
        assertEquals(2, ctx.getElectricityRateService().getRateHistory().size());

        ElectricityBillingCycle reloadedBill1 = ctx.getElectricityBillingService().getBillById(bill1.billId()).orElseThrow();
        assertEquals(new BigDecimal("15.77"), reloadedBill1.appliedRate());
        assertEquals(new BigDecimal("315.40"), reloadedBill1.householdStatements().get(0).electricityCharge());

        ElectricityBillingCycle bill2Preview = ctx.getElectricityBillingService().previewBillingCycle(
                new ElectricityBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("550"),
                        new BigDecimal("600"),
                        List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("30"), new BigDecimal("50"))),
                        null,
                        simpleProviderBill("Meralco", new BigDecimal("600.00"), BigDecimal.ZERO),
                        List.of()
                )
        );
        assertEquals(new BigDecimal("16.50"), bill2Preview.appliedRate());
        assertEquals(new BigDecimal("330.00"), bill2Preview.householdStatements().get(0).electricityCharge());
    }

    @Test
    void calculatesFullProviderBillBreakdownLifelineTreatmentCustomItemsAndDiscrepancy() {
        // Lifeline treated as CHARGE by default; S.C. Discount always reduces total; custom items add/subtract
        ProviderElectricityBill billAsCharge = new ProviderElectricityBill(
                "BATELEC II",
                new BigDecimal("1000.00"), // Generation
                new BigDecimal("200.00"),  // Transmission
                new BigDecimal("150.00"),  // System Loss
                new BigDecimal("300.00"),  // Distribution
                new BigDecimal("50.00"),   // S.C. Discount (Deduction)
                new BigDecimal("180.00"),  // Government Taxes
                new BigDecimal("40.00"),   // Universal Charges
                new BigDecimal("15.00"),   // FIT-ALL
                new BigDecimal("10.00"),   // GEA-ALL
                new BigDecimal("25.00"),   // Lifeline (CHARGE by default)
                ProviderBillItemType.CHARGE,
                new BigDecimal("30.00"),   // Other Charges
                List.of(
                        new ProviderBillItem("Metering Fee", new BigDecimal("45.00"), ProviderBillItemType.CHARGE),
                        new ProviderBillItem("Bill Deposit Credit", new BigDecimal("20.00"), ProviderBillItemType.DEDUCTION)
                ),
                new BigDecimal("1950.00")  // Entered provider subtotal (differs by +25.00 from 1925.00)
        );

        // 1000+200+150+300 - 50 + 180+40+15+10 + 25 + 30 + 45 - 20 = 1925.00
        assertEquals(new BigDecimal("1925.00"), billAsCharge.calculatedBreakdownTotal());
        assertEquals(new BigDecimal("1950.00"), billAsCharge.providerSubtotal());
        assertTrue(billAsCharge.hasSubtotalDiscrepancy());
        assertEquals(new BigDecimal("25.00"), billAsCharge.subtotalDiscrepancy());
        assertEquals("BATELEC II", billAsCharge.providerName());
        assertTrue(billAsCharge.isComponentShareableCharge(ElectricityProviderComponent.LIFELINE));
        assertFalse(billAsCharge.isComponentShareableCharge(ElectricityProviderComponent.SC_DISCOUNT));

        // Lifeline edited to DEDUCTION -> subtracts 25 instead of adding 25 (delta = -50 -> 1875.00)
        ProviderElectricityBill billAsDeduction = new ProviderElectricityBill(
                "BATELEC II",
                new BigDecimal("1000.00"),
                new BigDecimal("200.00"),
                new BigDecimal("150.00"),
                new BigDecimal("300.00"),
                new BigDecimal("50.00"),
                new BigDecimal("180.00"),
                new BigDecimal("40.00"),
                new BigDecimal("15.00"),
                new BigDecimal("10.00"),
                new BigDecimal("25.00"),
                ProviderBillItemType.DEDUCTION,
                new BigDecimal("30.00"),
                List.of(
                        new ProviderBillItem("Metering Fee", new BigDecimal("45.00"), ProviderBillItemType.CHARGE),
                        new ProviderBillItem("Bill Deposit Credit", new BigDecimal("20.00"), ProviderBillItemType.DEDUCTION)
                ),
                new BigDecimal("1875.00")
        );
        assertEquals(new BigDecimal("1875.00"), billAsDeduction.calculatedBreakdownTotal());
        assertFalse(billAsDeduction.hasSubtotalDiscrepancy());
        assertFalse(billAsDeduction.isComponentShareableCharge(ElectricityProviderComponent.LIFELINE));
    }

    @Test
    void supportsDefaultSystemLossSelectionExactCentavoAllocationDuplicatePreventionAndReconciliationOutcomes() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext ctx = AppContext.initialize(config);

        Consumer hhA = ctx.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.ELECTRICITY));
        Consumer hhB = ctx.getConsumerService().registerConsumer("Household B", "", "", List.of(UtilityType.ELECTRICITY));
        Consumer hhC = ctx.getConsumerService().registerConsumer("Household C", "", "", List.of(UtilityType.ELECTRICITY));

        // Form state defaults: System Loss selected by default; all others unselected; S.C. Discount not eligible
        ElectricityBillingFormState formState = new ElectricityBillingFormState();
        formState.syncEligibleConsumers(List.of(hhA.id(), hhB.id(), hhC.id()));
        assertTrue(formState.getComponentSelection(ElectricityProviderComponent.SYSTEM_LOSS).isSelected());
        assertFalse(formState.getComponentSelection(ElectricityProviderComponent.GENERATION).isSelected());
        assertFalse(formState.getComponentSelection(ElectricityProviderComponent.LIFELINE).isSelected());
        assertEquals(null, formState.getComponentSelection(ElectricityProviderComponent.SC_DISCOUNT));

        ProviderElectricityBill providerBill = new ProviderElectricityBill(
                "Meralco",
                new BigDecimal("2000.00"),
                new BigDecimal("300.00"),
                new BigDecimal("100.00"), // System Loss (to be shared consumption-based across 3 HHs)
                new BigDecimal("400.00"),
                new BigDecimal("50.00"),  // S.C. Discount
                new BigDecimal("200.00"),
                new BigDecimal("50.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                ProviderBillItemType.CHARGE,
                BigDecimal.ZERO,
                List.of(new ProviderBillItem("Meter Rental", new BigDecimal("90.00"), ProviderBillItemType.CHARGE)),
                new BigDecimal("3090.00")
        );

        // Allocate System Loss (100.00 consumption-based across 10, 10, 10 kWh -> exact centavos 33.34 + 33.33 + 33.33)
        // plus custom provider charge Meter Rental (90.00 EQUAL -> 30 + 30 + 30)
        // plus distinct household charge Hallway Bulb (10.00 EQUAL across A & B -> 5 + 5)
        ElectricityBillingCycle cycle = ctx.getElectricityBillingService().previewBillingCycle(new ElectricityBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("1000"),
                new BigDecimal("1050"),
                List.of(
                        new SubmeterReadingInput(hhA.id(), hhA.name(), BigDecimal.ZERO, new BigDecimal("10")),
                        new SubmeterReadingInput(hhB.id(), hhB.name(), BigDecimal.ZERO, new BigDecimal("10")),
                        new SubmeterReadingInput(hhC.id(), hhC.name(), BigDecimal.ZERO, new BigDecimal("10"))
                ),
                null,
                providerBill,
                List.of(
                        ElectricityChargeInput.fromProviderComponent(
                                ElectricityProviderComponent.SYSTEM_LOSS,
                                new BigDecimal("100.00"),
                                AllocationMethod.CONSUMPTION_BASED,
                                List.of(hhA.id(), hhB.id(), hhC.id())
                        ),
                        ElectricityChargeInput.fromCustomProviderCharge(
                                0,
                                "Meter Rental",
                                new BigDecimal("90.00"),
                                AllocationMethod.EQUAL,
                                List.of(hhA.id(), hhB.id(), hhC.id())
                        ),
                        ElectricityChargeInput.customHouseholdCharge(
                                "Hallway Bulb",
                                new BigDecimal("10.00"),
                                AllocationMethod.EQUAL,
                                List.of(hhA.id(), hhB.id())
                        )
                )
        ));

        // Exact centavo sum for System Loss = 100.00
        BigDecimal sysLossSum = cycle.additionalCharges().get(0).householdAllocations().values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(new BigDecimal("100.00"), sysLossSum);

        // Total collections = (30 * 15.77 = 473.10) + 100.00 + 90.00 + 10.00 = 673.10
        assertEquals(new BigDecimal("673.10"), cycle.reconciliation().totalHouseholdCollections());
        assertEquals(new BigDecimal("2416.90"), cycle.reconciliation().ownerRemainingResponsibility());
        assertFalse(cycle.reconciliation().hasExcessCollections());

        // Duplicate allocation of System Loss must be rejected!
        assertThrows(ValidationException.class, () -> ctx.getElectricityBillingService().previewBillingCycle(
                new ElectricityBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("1000"),
                        new BigDecimal("1050"),
                        List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), BigDecimal.ZERO, new BigDecimal("10"))),
                        null,
                        providerBill,
                        List.of(
                                ElectricityChargeInput.fromProviderComponent(
                                        ElectricityProviderComponent.SYSTEM_LOSS,
                                        new BigDecimal("100.00"),
                                        AllocationMethod.EQUAL,
                                        List.of(hhA.id())
                                ),
                                ElectricityChargeInput.fromProviderComponent(
                                        ElectricityProviderComponent.SYSTEM_LOSS,
                                        new BigDecimal("100.00"),
                                        AllocationMethod.EQUAL,
                                        List.of(hhA.id())
                                )
                        )
                )
        ));

        // Attempting to allocate S.C. Discount must be rejected!
        assertThrows(ValidationException.class, () -> ctx.getElectricityBillingService().previewBillingCycle(
                new ElectricityBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("1000"),
                        new BigDecimal("1050"),
                        List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), BigDecimal.ZERO, new BigDecimal("10"))),
                        null,
                        providerBill,
                        List.of(ElectricityChargeInput.fromProviderComponent(
                                ElectricityProviderComponent.SC_DISCOUNT,
                                new BigDecimal("50.00"),
                                AllocationMethod.EQUAL,
                                List.of(hhA.id())
                        ))
                )
        ));

        // Reconciliation outcome: exact zero balance
        ElectricityBillingCycle zeroBal = ctx.getElectricityBillingService().previewBillingCycle(new ElectricityBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("100"),
                new BigDecimal("110"),
                List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), BigDecimal.ZERO, new BigDecimal("10"))),
                null,
                simpleProviderBill("Meralco", new BigDecimal("157.70"), BigDecimal.ZERO),
                List.of()
        ));
        assertEquals(new BigDecimal("0.00"), zeroBal.reconciliation().ownerRemainingResponsibility());
        assertEquals(new BigDecimal("0.00"), zeroBal.reconciliation().excessCollections());
        assertFalse(zeroBal.reconciliation().hasExcessCollections());

        // Reconciliation outcome: surplus / excess collections (owner responsibility clamped to 0.00, surplus shown separately)
        ElectricityBillingCycle surplus = ctx.getElectricityBillingService().previewBillingCycle(new ElectricityBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("100"),
                new BigDecimal("110"),
                List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), BigDecimal.ZERO, new BigDecimal("10"))),
                null,
                simpleProviderBill("Meralco", new BigDecimal("120.00"), BigDecimal.ZERO),
                List.of()
        ));
        assertEquals(new BigDecimal("157.70"), surplus.reconciliation().totalHouseholdCollections());
        assertEquals(new BigDecimal("0.00"), surplus.reconciliation().ownerRemainingResponsibility());
        assertEquals(new BigDecimal("37.70"), surplus.reconciliation().excessCollections());
        assertTrue(surplus.reconciliation().hasExcessCollections());
    }

    @Test
    void preservesImmutableSnapshotsCarryForwardCorrectionsBackupRestoreAndCombinedPdf() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext ctx = AppContext.initialize(config);
        ctx.getAppSettingsService().setAutoFillPreviousReadingsEnabled(true);
        ctx.getAppSettingsService().setDefaultElectricityProviderName("VECO");

        Consumer hhA = ctx.getConsumerService().registerConsumer(
                "Santos Family", "", "", List.of(UtilityType.WATER, UtilityType.ELECTRICITY), LocalDate.of(2026, 1, 1)
        );
        Consumer hhB = ctx.getConsumerService().registerConsumer(
                "Reyes Family", "", "", List.of(UtilityType.ELECTRICITY), LocalDate.of(2026, 1, 1)
        );

        ProviderElectricityBill providerBill = new ProviderElectricityBill(
                "VECO",
                new BigDecimal("1500.00"),
                new BigDecimal("200.00"),
                new BigDecimal("120.00"),
                new BigDecimal("350.00"),
                new BigDecimal("40.00"),
                new BigDecimal("160.00"),
                new BigDecimal("30.00"),
                new BigDecimal("10.00"),
                new BigDecimal("5.00"),
                new BigDecimal("15.00"),
                ProviderBillItemType.CHARGE,
                new BigDecimal("25.00"),
                List.of(new ProviderBillItem("Power Factor Surcharge", new BigDecimal("60.00"), ProviderBillItemType.CHARGE)),
                new BigDecimal("2435.00")
        );

        ElectricityBillingCycle bill1 = ctx.getElectricityBillingService().finalizeBillingCycle(
                new ElectricityBillingRequest(
                        "2026-11",
                        LocalDate.of(2026, 10, 10),
                        LocalDate.of(2026, 11, 10),
                        new BigDecimal("2000"),
                        new BigDecimal("2120"),
                        List.of(
                                new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("100"), new BigDecimal("160")),
                                new SubmeterReadingInput(hhB.id(), hhB.name(), new BigDecimal("200"), new BigDecimal("240"))
                        ),
                        null,
                        providerBill,
                        List.of(ElectricityChargeInput.fromProviderComponent(
                                ElectricityProviderComponent.SYSTEM_LOSS,
                                new BigDecimal("120.00"),
                                AllocationMethod.CONSUMPTION_BASED,
                                List.of(hhA.id(), hhB.id())
                        ))
                ),
                LocalDate.of(2026, 11, 12)
        );
        assertEquals("EB001", bill1.billId());
        assertEquals(ElectricityBillStatus.FINALIZED, bill1.status());

        // Custom electricity provider item description remembered when enabled
        assertTrue(ctx.getAppSettingsService().getRememberedElectricityProviderItemDescriptions().contains("Power Factor Surcharge"));

        // Duplicate finalization for same period + reading dates must be rejected
        assertThrows(ValidationException.class, () -> ctx.getElectricityBillingService().finalizeBillingCycle(
                new ElectricityBillingRequest(
                        "2026-11",
                        LocalDate.of(2026, 10, 10),
                        LocalDate.of(2026, 11, 10),
                        new BigDecimal("2000"),
                        new BigDecimal("2120"),
                        List.of(new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("100"), new BigDecimal("160"))),
                        null,
                        providerBill,
                        List.of()
                )
        ));

        // Previous-reading and reading-date carry-forward for next cycle
        CarriedForwardReadings carried = ctx.getElectricityBillingService().resolveCarriedForwardReadings();
        assertTrue(carried.autoFillEnabled());
        assertEquals("EB001", carried.sourceBillId());
        assertEquals(LocalDate.of(2026, 11, 10), carried.previousReadingDate().orElseThrow());
        assertEquals(0, new BigDecimal("2120").compareTo(carried.mainMeterReading().orElseThrow()));
        assertEquals(0, new BigDecimal("160").compareTo(carried.readingForConsumer(hhA.id()).orElseThrow()));
        assertEquals(0, new BigDecimal("240").compareTo(carried.readingForConsumer(hhB.id()).orElseThrow()));

        // Finalize cycle 2 with a manual correction on hhA (160 -> 162) with reason
        ElectricityBillingCycle bill2 = ctx.getElectricityBillingService().finalizeBillingCycle(
                new ElectricityBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("2120"),
                        new BigDecimal("2220"),
                        List.of(
                                new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("162"), new BigDecimal("212")),
                                new SubmeterReadingInput(hhB.id(), hhB.name(), new BigDecimal("240"), new BigDecimal("280"))
                        ),
                        null,
                        simpleProviderBill("VECO", new BigDecimal("1800.00"), BigDecimal.ZERO),
                        List.of(),
                        List.of(new MeterReadingCorrectionInput(
                                bill1.billId(),
                                MeterReadingCorrectionInput.METER_SUBMETER,
                                hhA.id(),
                                hhA.name(),
                                new BigDecimal("160"),
                                new BigDecimal("162"),
                                "Verified physical submeter reading"
                        ))
                ),
                LocalDate.of(2026, 12, 12)
        );
        List<MeterReadingCorrection> corrs = ctx.getElectricityBillingService().getReadingCorrectionsForBill(bill2.billId());
        assertEquals(1, corrs.size());
        assertEquals("ERC001", corrs.get(0).correctionId());
        assertEquals(bill1.billId(), corrs.get(0).sourceBillId());

        // Take backup before mutating live data & archiving hhB
        BackupRecord backup = ctx.getBackupService().createBackup();
        assertTrue(Files.isRegularFile(backup.directory().resolve(StorageConfig.ELECTRICITY_BILLS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup.directory().resolve(StorageConfig.ELECTRICITY_BILL_STATEMENTS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup.directory().resolve(StorageConfig.ELECTRICITY_BILL_CHARGES_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup.directory().resolve(StorageConfig.ELECTRICITY_BILL_PROVIDER_ITEMS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup.directory().resolve(StorageConfig.ELECTRICITY_READING_CORRECTIONS_FILE_NAME)));

        // Rename hhA, archive hhB, change agreed rate and provider name -> historical bill1 stays immutable!
        ctx.getConsumerService().updateConsumerDetails(hhA.id(), "Santos Renamed", "", "");
        ctx.getConsumerService().archiveConsumer(hhB.id(), LocalDate.of(2026, 12, 15));
        ctx.getElectricityRateService().updateDefaultRate(new BigDecimal("19.99"), LocalDate.of(2026, 12, 16), "Future hike");
        ctx.getAppSettingsService().setDefaultElectricityProviderName("Other Power Co");

        // Fresh AppContext reload from disk verifies CSV persistence & immutability
        AppContext restarted = AppContext.initialize(config);
        ElectricityBillingCycle reloaded1 = restarted.getElectricityBillingService().getBillById(bill1.billId()).orElseThrow();
        assertEquals("VECO", reloaded1.providerBill().providerName());
        assertEquals(new BigDecimal("15.77"), reloaded1.appliedRate());
        assertEquals(1, reloaded1.providerBill().customItems().size());
        assertEquals("Power Factor Surcharge", reloaded1.providerBill().customItems().get(0).description());
        HouseholdElectricityStatement santosSnap = reloaded1.householdStatements().get(0);
        assertEquals("Santos Family", santosSnap.householdNameSnapshot());
        assertEquals("Reyes Family", reloaded1.householdStatements().get(1).householdNameSnapshot());
        assertThrows(StorageException.class, () -> restarted.getElectricityBillingRepository().save(reloaded1));

        // Historical Electricity PDF export retains original snapshot data (no Water or Room section)
        Path pdfDir = tempDir.resolve("pdfs");
        AppSettingsService pdfSettings = new AppSettingsService(restarted.getPreferencesStore(), pdfDir);
        StatementPdfExportService pdfService = new StatementPdfExportService(pdfSettings);
        PdfExportResult elecPdf = pdfService.exportElectricityBillingCycle(reloaded1, PdfOverwritePolicy.FAIL_IF_EXISTS);
        assertEquals(StatementPdfLayoutMode.COMPACT_THREE_PANEL, elecPdf.layoutMode());
        String elecPdfText = new String(Files.readAllBytes(elecPdf.filePath()), StandardCharsets.ISO_8859_1);
        assertTrue(elecPdfText.contains("(ELECTRICITY)"));
        assertTrue(elecPdfText.contains("(Santos Family)"));
        assertTrue(elecPdfText.contains("(Reyes Family)"));
        assertFalse(elecPdfText.contains("Santos Renamed"));
        assertTrue(elecPdfText.contains("PHP 15.77/kWh"));
        assertFalse(elecPdfText.contains("19.99"));
        assertFalse(elecPdfText.contains("(WATER)"));
        assertFalse(elecPdfText.contains("(ROOM)"));

        // Combined Water + Electricity PDF shows Water+Electricity for Santos, Electricity-only for Reyes!
        WaterBillingCycle waterBill = restarted.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-11",
                        LocalDate.of(2026, 10, 10),
                        LocalDate.of(2026, 11, 10),
                        new BigDecimal("100"),
                        new BigDecimal("110"),
                        List.of(new SubmeterReadingInput(hhA.id(), "Santos Family", BigDecimal.ZERO, new BigDecimal("5"))),
                        null,
                        new ProviderWaterBill(new BigDecimal("300.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("300.00")),
                        List.of()
                ),
                LocalDate.of(2026, 11, 12)
        );
        PdfExportResult combinedPdf = pdfService.exportCombinedCycles(waterBill, reloaded1, PdfOverwritePolicy.FAIL_IF_EXISTS);
        String combinedText = new String(Files.readAllBytes(combinedPdf.filePath()), StandardCharsets.ISO_8859_1);
        assertTrue(combinedText.contains("(WATER)"));
        assertTrue(combinedText.contains("(ELECTRICITY)"));
        assertFalse(combinedText.contains("(ROOM)"));

        // Restore backup -> restores pre-rename, pre-hike, pre-water-bill state cleanly
        RestoreResult restored = restarted.getBackupService().restoreBackup(backup.directory());
        assertEquals(15, restored.restoredFileCount()); // 14 CSVs + settings.properties
        assertEquals(new BigDecimal("15.77"), restarted.getElectricityRateService().getCurrentDefaultRate().ratePerKwh());
        assertEquals("Santos Family", restarted.getConsumerService().getConsumer(hhA.id()).orElseThrow().name());
        assertNotEquals(0, restarted.getElectricityBillingService().getAllFinalizedBills().size());

        // Backup validation rejects corrupted electricity correction referencing unknown source_bill_id
        Path badBackup = config.getBackupDirectory().resolve("2026-12-19").resolve("10-00-00");
        Files.createDirectories(badBackup);
        try (var stream = Files.list(backup.directory())) {
            for (Path f : stream.toList()) {
                if (Files.isRegularFile(f)) {
                    Files.copy(f, badBackup.resolve(f.getFileName()));
                }
            }
        }
        Files.writeString(
                badBackup.resolve(StorageConfig.ELECTRICITY_READING_CORRECTIONS_FILE_NAME),
                "correction_id,bill_id,source_bill_id,meter_type,consumer_id,meter_label,original_auto_filled_reading,corrected_previous_reading,reason,recorded_date\n"
                        + "ERC099,EB002,EB999,SUBMETER,C001,Santos Family,160,162,Bad source,2026-12-12\n",
                StandardCharsets.UTF_8
        );
        assertThrows(BackupException.class, () -> restarted.getBackupService().validateBackup(badBackup));
    }

    private static ProviderElectricityBill simpleProviderBill(String providerName, BigDecimal subtotal, BigDecimal systemLoss) {
        BigDecimal gen = subtotal.subtract(systemLoss).max(BigDecimal.ZERO);
        return new ProviderElectricityBill(
                providerName,
                gen,
                BigDecimal.ZERO,
                systemLoss,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                ProviderBillItemType.CHARGE,
                BigDecimal.ZERO,
                List.of(),
                subtotal
        );
    }
}
