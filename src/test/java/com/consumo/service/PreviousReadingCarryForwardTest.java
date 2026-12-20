package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.backup.BackupRecord;
import com.consumo.backup.RestoreResult;
import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.model.WaterReconciliation;
import com.consumo.storage.StorageConfig;
import com.consumo.theme.ThemeManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviousReadingCarryForwardTest {

    @TempDir
    Path tempDir;

    @Test
    void settingDefaultsToOffAndPersistsOnAndOffAcrossRestarts() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext firstRun = AppContext.initialize(config);

        // Default must be OFF
        assertFalse(firstRun.getAppSettingsService().isAutoFillPreviousReadingsEnabled());

        // Turn ON alongside theme change -> both persist across restart
        ThemeManager themeManager = new ThemeManager(firstRun.getPreferencesStore());
        themeManager.setTheme(ThemeManager.DARK_MODE);
        firstRun.getAppSettingsService().setAutoFillPreviousReadingsEnabled(true);

        AppContext secondRun = AppContext.initialize(config);
        assertTrue(secondRun.getAppSettingsService().isAutoFillPreviousReadingsEnabled());
        assertEquals(ThemeManager.DARK_MODE, new ThemeManager(secondRun.getPreferencesStore()).getActiveTheme());

        // Turn OFF -> remains OFF after restart while keeping theme
        secondRun.getAppSettingsService().setAutoFillPreviousReadingsEnabled(false);
        AppContext thirdRun = AppContext.initialize(config);
        assertFalse(thirdRun.getAppSettingsService().isAutoFillPreviousReadingsEnabled());
        assertEquals(ThemeManager.DARK_MODE, new ThemeManager(thirdRun.getPreferencesStore()).getActiveTheme());
    }

    @Test
    void carriesForwardMainAndMultipleSubmetersHandlesNewHouseholdsSkippedMonthsAndExcludesDraftCancelled() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        Consumer b = context.getConsumerService().registerConsumer("Household B", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        Consumer c = context.getConsumerService().registerConsumer("Household C", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        // Finalize January cycle (matching prompt example: A 0->5, B 2->8, C 1->6, Main 100->125)
        WaterBillingCycle janBill = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-01",
                        LocalDate.of(2025, 12, 10),
                        LocalDate.of(2026, 1, 10),
                        new BigDecimal("100"),
                        new BigDecimal("125"),
                        List.of(
                                new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("5")),
                                new SubmeterReadingInput(b.id(), b.name(), new BigDecimal("2"), new BigDecimal("8")),
                                new SubmeterReadingInput(c.id(), c.name(), new BigDecimal("1"), new BigDecimal("6"))
                        ),
                        null,
                        new ProviderWaterBill(new BigDecimal("1100.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("1200.00")),
                        List.of()
                ),
                LocalDate.of(2026, 1, 12)
        );

        // When OFF, no automatic carry-forward occurs (manual entry)
        CarriedForwardReadings disabled = context.getWaterBillingService().resolveCarriedForwardReadings();
        assertFalse(disabled.autoFillEnabled());
        assertTrue(disabled.mainMeterReading().isEmpty());
        assertTrue(disabled.readingForConsumer(a.id()).isEmpty());

        // Inject newer DRAFT and CANCELLED cycles directly into repository -> must be excluded!
        ProviderWaterBill dummyProvider = new ProviderWaterBill(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        WaterReconciliation dummyRec = new WaterReconciliation(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        WaterBillingCycle draftCycle = new WaterBillingCycle(
                context.getWaterBillingRepository().nextBillId(),
                "2026-02",
                LocalDate.of(2026, 1, 10),
                LocalDate.of(2026, 2, 10),
                new BigDecimal("125"),
                new BigDecimal("999"),
                new BigDecimal("874"),
                new BigDecimal("90"),
                new BigDecimal("784"),
                false,
                new BigDecimal("55.00"),
                false,
                dummyProvider,
                List.of(),
                List.of(new HouseholdWaterStatement(
                        context.getWaterBillingRepository().nextStatementId(),
                        "WB002", a.id(), a.name(), "2026-02",
                        LocalDate.of(2026, 1, 10), LocalDate.of(2026, 2, 10),
                        new BigDecimal("5"), new BigDecimal("95"), new BigDecimal("90"),
                        new BigDecimal("55.00"), new BigDecimal("4950.00"), List.of(), BigDecimal.ZERO, new BigDecimal("4950.00")
                )),
                dummyRec,
                WaterBillStatus.DRAFT,
                null
        );
        context.getWaterBillingRepository().save(draftCycle);

        WaterBillingCycle cancelledCycle = new WaterBillingCycle(
                context.getWaterBillingRepository().nextBillId(),
                "2026-03",
                LocalDate.of(2026, 2, 10),
                LocalDate.of(2026, 3, 10),
                new BigDecimal("125"),
                new BigDecimal("888"),
                new BigDecimal("763"),
                new BigDecimal("50"),
                new BigDecimal("713"),
                false,
                new BigDecimal("55.00"),
                false,
                dummyProvider,
                List.of(),
                List.of(new HouseholdWaterStatement(
                        context.getWaterBillingRepository().nextStatementId(),
                        "WB003", b.id(), b.name(), "2026-03",
                        LocalDate.of(2026, 2, 10), LocalDate.of(2026, 3, 10),
                        new BigDecimal("8"), new BigDecimal("58"), new BigDecimal("50"),
                        new BigDecimal("55.00"), new BigDecimal("2750.00"), List.of(), BigDecimal.ZERO, new BigDecimal("2750.00")
                )),
                dummyRec,
                WaterBillStatus.CANCELLED,
                LocalDate.of(2026, 3, 11)
        );
        context.getWaterBillingRepository().save(cancelledCycle);

        // Add a brand-new Household D (no reading history) and rename Household B (identity preserved by consumerId!)
        Consumer d = context.getConsumerService().registerConsumer("Household D", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 4, 1));
        context.getConsumerService().updateConsumerDetails(b.id(), "Household B Renamed", "", "");

        // Enable auto-fill (even after skipping Feb & Mar, must retrieve Jan's finalized readings!)
        context.getAppSettingsService().setAutoFillPreviousReadingsEnabled(true);
        CarriedForwardReadings carried = context.getWaterBillingService().resolveCarriedForwardReadings();

        assertTrue(carried.autoFillEnabled());
        assertEquals(janBill.billId(), carried.sourceBillId());
        assertEquals(0, new BigDecimal("125").compareTo(carried.mainMeterReading().orElseThrow()));
        assertEquals(0, new BigDecimal("5").compareTo(carried.readingForConsumer(a.id()).orElseThrow()));
        assertEquals(0, new BigDecimal("8").compareTo(carried.readingForConsumer(b.id()).orElseThrow()));
        assertEquals(0, new BigDecimal("6").compareTo(carried.readingForConsumer(c.id()).orElseThrow()));
        // Newly added household has NO carried-forward reading -> must enter initial reading manually
        assertTrue(carried.readingForConsumer(d.id()).isEmpty());
    }

    @Test
    void recordsManualCorrectionWithReasonWithoutModifyingOriginalCycleAndSurvivesBackupRestore() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);
        context.getAppSettingsService().setAutoFillPreviousReadingsEnabled(true);

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        WaterBillingCycle bill1 = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-01",
                        LocalDate.of(2025, 12, 10),
                        LocalDate.of(2026, 1, 10),
                        new BigDecimal("100"),
                        new BigDecimal("110"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("5"))),
                        null,
                        new ProviderWaterBill(new BigDecimal("500.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("550.00")),
                        List.of()
                ),
                LocalDate.of(2026, 1, 12)
        );

        // User corrects auto-filled Household A previous reading from 5 -> 6 without a reason => must fail validation
        WaterBillingRequest missingReasonReq = new WaterBillingRequest(
                "2026-02",
                LocalDate.of(2026, 1, 10),
                LocalDate.of(2026, 2, 10),
                new BigDecimal("110"),
                new BigDecimal("122"),
                List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("6"), new BigDecimal("14"))),
                null,
                new ProviderWaterBill(new BigDecimal("550.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("600.00")),
                List.of(),
                List.of(new MeterReadingCorrectionInput(
                        bill1.billId(),
                        MeterReadingCorrectionInput.METER_SUBMETER,
                        a.id(),
                        a.name(),
                        new BigDecimal("5"),
                        new BigDecimal("6"),
                        "   "
                ))
        );
        assertThrows(ValidationException.class, () -> context.getWaterBillingService().finalizeBillingCycle(missingReasonReq));

        // Now provide a valid correction reason -> must succeed, compute consumption as 14 - 6 = 8 m³, record audit entry, and leave bill1 untouched!
        WaterBillingRequest validCorrectedReq = new WaterBillingRequest(
                "2026-02",
                LocalDate.of(2026, 1, 10),
                LocalDate.of(2026, 2, 10),
                new BigDecimal("110"),
                new BigDecimal("122"),
                List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("6"), new BigDecimal("14"))),
                null,
                new ProviderWaterBill(new BigDecimal("550.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("600.00")),
                List.of(),
                List.of(new MeterReadingCorrectionInput(
                        bill1.billId(),
                        MeterReadingCorrectionInput.METER_SUBMETER,
                        a.id(),
                        a.name(),
                        new BigDecimal("5"),
                        new BigDecimal("6"),
                        "Submeter recalibrated after replacement"
                ))
        );

        WaterBillingCycle bill2 = context.getWaterBillingService().finalizeBillingCycle(validCorrectedReq, LocalDate.of(2026, 2, 12));

        // Calculation uses corrected previous reading (14 - 6 = 8 m³ * ₱55 = ₱440.00)
        assertEquals(0, new BigDecimal("8").compareTo(bill2.householdStatements().get(0).consumptionCubicMeters()));
        assertEquals(new BigDecimal("440.00"), bill2.householdStatements().get(0).waterCharge());

        // Original bill1 remains completely unchanged (still Current = 5)
        WaterBillingCycle reloadedBill1 = context.getWaterBillingService().getBillById(bill1.billId()).orElseThrow();
        assertEquals(0, new BigDecimal("5").compareTo(reloadedBill1.householdStatements().get(0).currentReading()));

        // Correction audit entry persisted and retrievable
        List<MeterReadingCorrection> corrections = context.getWaterBillingService().getReadingCorrectionsForBill(bill2.billId());
        assertEquals(1, corrections.size());
        assertEquals("RC001", corrections.get(0).correctionId());
        assertEquals(bill1.billId(), corrections.get(0).sourceBillId());
        assertEquals(0, new BigDecimal("5").compareTo(corrections.get(0).originalAutoFilledReading()));
        assertEquals(0, new BigDecimal("6").compareTo(corrections.get(0).correctedPreviousReading()));
        assertEquals("Submeter recalibrated after replacement", corrections.get(0).reason());

        // Backup & restore preserves all 14 CSV files + settings.properties (15 files total)
        BackupRecord backup = context.getBackupService().createBackup();
        RestoreResult restored = context.getBackupService().restoreBackup(backup.directory());
        assertEquals(15, restored.restoredFileCount());
        assertEquals(1, context.getWaterBillingService().getReadingCorrectionsForBill(bill2.billId()).size());
    }
}
