package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.backup.BackupException;
import com.consumo.backup.BackupRecord;
import com.consumo.backup.RestoreResult;
import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.model.WaterReconciliation;
import com.consumo.storage.CsvWaterBillingRepository;
import com.consumo.storage.StorageConfig;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests covering configurable water provider name, expanded provider bill breakdown
 * (Sewer Charge, VAT, custom Charges & Deductions, discrepancy tracking), custom item
 * description memory, automatic previous reading date carry-forward, legacy CSV
 * compatibility, and backup/restore coverage.
 */
class ProviderBillAndPreferencesTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultsProviderNameToLagunaWaterPersistsChangesAndPreservesHistoricalSnapshots() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoProvider"));
        AppContext first = AppContext.initialize(config);

        assertEquals("Laguna Water", first.getAppSettingsService().getDefaultWaterProviderName());
        assertThrows(ValidationException.class, () -> first.getAppSettingsService().setDefaultWaterProviderName("   "));

        Consumer a = first.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        // Finalize Bill #1 with Laguna Water
        WaterBillingCycle bill1 = first.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-01",
                        LocalDate.of(2025, 12, 10),
                        LocalDate.of(2026, 1, 10),
                        new BigDecimal("100"),
                        new BigDecimal("115"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("10"), new BigDecimal("18"))),
                        null,
                        new ProviderWaterBill(
                                "Laguna Water",
                                new BigDecimal("700.00"),
                                new BigDecimal("140.00"),
                                new BigDecimal("0.00"),
                                new BigDecimal("50.00"),
                                new BigDecimal("94.80"),
                                List.of(),
                                new BigDecimal("884.80")
                        ),
                        List.of()
                ),
                LocalDate.of(2026, 1, 12)
        );
        assertEquals("Laguna Water", bill1.providerBill().providerName());

        // Change default provider to Manila Water and restart
        first.getAppSettingsService().setDefaultWaterProviderName("Manila Water");
        AppContext restarted = AppContext.initialize(config);

        assertEquals("Manila Water", restarted.getAppSettingsService().getDefaultWaterProviderName());
        // Previously finalized bill MUST retain "Laguna Water"
        WaterBillingCycle reloadedBill1 = restarted.getWaterBillingService().getBillById(bill1.billId()).orElseThrow();
        assertEquals("Laguna Water", reloadedBill1.providerBill().providerName());
    }

    @Test
    void calculatesExpandedProviderBreakdownDetectsDiscrepancyAndIsolatesHouseholdStatements() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoBreakdown"));
        AppContext context = AppContext.initialize(config);

        // Invalid custom item amounts rejected
        assertThrows(IllegalArgumentException.class, () ->
                new ProviderBillItem("Maintenance Fee", BigDecimal.ZERO, ProviderBillItemType.CHARGE));
        assertThrows(IllegalArgumentException.class, () ->
                new ProviderBillItem("Adjustment", new BigDecimal("-10.00"), ProviderBillItemType.DEDUCTION));
        assertThrows(IllegalArgumentException.class, () ->
                new ProviderWaterBill("Maynilad", new BigDecimal("500"), BigDecimal.ZERO, new BigDecimal("-1"),
                        BigDecimal.ZERO, BigDecimal.ZERO, List.of(), new BigDecimal("500")));

        // Standard + VAT + multiple custom items (Charges & Deductions):
        // 800.00 (Basic) + 160.00 (Env) + 50.00 (Sewer) + 121.20 (VAT) - 40.00 (SC)
        // + 75.00 (Maintenance Fee) + 25.00 (Meter Fee) - 30.00 (Billing Adjustment)
        // = 1161.20
        List<ProviderBillItem> customItems = List.of(
                new ProviderBillItem("Maintenance Fee", new BigDecimal("75.00"), ProviderBillItemType.CHARGE),
                new ProviderBillItem("Meter Service Fee", new BigDecimal("25.00"), ProviderBillItemType.CHARGE),
                new ProviderBillItem("Billing Adjustment", new BigDecimal("30.00"), ProviderBillItemType.DEDUCTION)
        );
        ProviderWaterBill matchingBill = new ProviderWaterBill(
                "Maynilad",
                new BigDecimal("800.00"),
                new BigDecimal("160.00"),
                new BigDecimal("50.00"),
                new BigDecimal("40.00"),
                new BigDecimal("121.20"),
                customItems,
                new BigDecimal("1161.20")
        );

        assertEquals(new BigDecimal("100.00"), matchingBill.customChargesTotal());
        assertEquals(new BigDecimal("30.00"), matchingBill.customDeductionsTotal());
        assertEquals(new BigDecimal("1161.20"), matchingBill.calculatedBreakdownTotal());
        assertFalse(matchingBill.hasSubtotalDiscrepancy());

        // Provider bill with discrepancy (printed subtotal 1165.00 vs calculated 1161.20 => +3.80)
        ProviderWaterBill discrepantBill = new ProviderWaterBill(
                "Maynilad",
                new BigDecimal("800.00"),
                new BigDecimal("160.00"),
                new BigDecimal("50.00"),
                new BigDecimal("40.00"),
                new BigDecimal("121.20"),
                customItems,
                new BigDecimal("1165.00")
        );
        assertTrue(discrepantBill.hasSubtotalDiscrepancy());
        assertEquals(new BigDecimal("3.80"), discrepantBill.subtotalDiscrepancy());
        // Entered providerSubtotal is preserved, NEVER overwritten
        assertEquals(new BigDecimal("1165.00"), discrepantBill.providerSubtotal());

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        WaterBillingCycle finalized = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-02",
                        LocalDate.of(2026, 1, 10),
                        LocalDate.of(2026, 2, 10),
                        new BigDecimal("200"),
                        new BigDecimal("220"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("10"), new BigDecimal("20"))),
                        null,
                        discrepantBill,
                        List.of()
                ),
                LocalDate.of(2026, 2, 12)
        );

        // Household statement must NOT automatically receive VAT, Sewer Charge, or custom provider items
        HouseholdWaterStatement stmt = finalized.householdStatements().get(0);
        assertEquals(new BigDecimal("550.00"), stmt.waterCharge());
        assertTrue(stmt.additionalCharges().isEmpty());
        assertEquals(new BigDecimal("0.00"), stmt.additionalChargesTotal());
        assertEquals(new BigDecimal("550.00"), stmt.totalAmountDue());

        // Owner reconciliation uses the entered providerSubtotal (1165.00 - 550.00 = 615.00)
        assertEquals(new BigDecimal("615.00"), finalized.reconciliation().ownerRemainingResponsibility());

        // Verify persistence across full restart
        AppContext restarted = AppContext.initialize(config);
        WaterBillingCycle reloaded = restarted.getWaterBillingService().getBillById(finalized.billId()).orElseThrow();
        assertEquals("Maynilad", reloaded.providerBill().providerName());
        assertEquals(new BigDecimal("50.00"), reloaded.providerBill().sewerCharge());
        assertEquals(new BigDecimal("121.20"), reloaded.providerBill().vat());
        assertEquals(3, reloaded.providerBill().customItems().size());
        assertEquals("Maintenance Fee", reloaded.providerBill().customItems().get(0).description());
        assertEquals(ProviderBillItemType.DEDUCTION, reloaded.providerBill().customItems().get(2).type());
    }

    @Test
    void remembersCustomProviderItemDescriptionsWhenEnabledAndHidesThemWhenDisabled() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoMemory"));
        AppContext context = AppContext.initialize(config);

        // Sensible default: Remember Custom Provider Bill Items is ON (true)
        assertTrue(context.getAppSettingsService().isRememberCustomProviderItemsEnabled());

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        WaterBillingCycle bill1 = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-01",
                        LocalDate.of(2025, 12, 10),
                        LocalDate.of(2026, 1, 10),
                        new BigDecimal("100"),
                        new BigDecimal("110"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("6"))),
                        null,
                        new ProviderWaterBill(
                                "Laguna Water",
                                new BigDecimal("400.00"),
                                BigDecimal.ZERO,
                                BigDecimal.ZERO,
                                BigDecimal.ZERO,
                                new BigDecimal("48.00"),
                                List.of(
                                        new ProviderBillItem("Maintenance Fee", new BigDecimal("50.00"), ProviderBillItemType.CHARGE),
                                        new ProviderBillItem("Promo Credit, Early Pay", new BigDecimal("20.00"), ProviderBillItemType.DEDUCTION)
                                ),
                                new BigDecimal("478.00")
                        ),
                        List.of()
                ),
                LocalDate.of(2026, 1, 12)
        );

        // Descriptions persist across restart (descriptions only, never amounts)
        AppContext restarted = AppContext.initialize(config);
        List<String> remembered = restarted.getAppSettingsService().getRememberedProviderItemDescriptions();
        assertEquals(List.of("Maintenance Fee", "Promo Credit, Early Pay"), remembered);

        // Disable preference -> descriptions are no longer offered, persists across restart, historical bill remains intact!
        restarted.getAppSettingsService().setRememberCustomProviderItemsEnabled(false);
        AppContext thirdRun = AppContext.initialize(config);
        assertFalse(thirdRun.getAppSettingsService().isRememberCustomProviderItemsEnabled());
        assertTrue(thirdRun.getAppSettingsService().getRememberedProviderItemDescriptions().isEmpty());

        WaterBillingCycle historicalBill = thirdRun.getWaterBillingService().getBillById(bill1.billId()).orElseThrow();
        assertEquals(2, historicalBill.providerBill().customItems().size());
        assertEquals(new BigDecimal("50.00"), historicalBill.providerBill().customItems().get(0).amount());
    }

    @Test
    void carriesForwardPreviousReadingDateUsingExistingSettingAndExcludesDraftCancelledCycles() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoPrevDate"));
        AppContext context = AppContext.initialize(config);

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        // Finalize Jan cycle ending 2026-01-15
        WaterBillingCycle jan = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-01",
                        LocalDate.of(2025, 12, 15),
                        LocalDate.of(2026, 1, 15),
                        new BigDecimal("100"),
                        new BigDecimal("112"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("5"), new BigDecimal("11"))),
                        null,
                        new ProviderWaterBill(new BigDecimal("500.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("500.00")),
                        List.of()
                ),
                LocalDate.of(2026, 1, 16)
        );

        // Insert newer DRAFT and CANCELLED cycles -> must be ignored for both reading and date carry-forward!
        ProviderWaterBill dummy = new ProviderWaterBill(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        WaterReconciliation rec = new WaterReconciliation(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        context.getWaterBillingRepository().save(new WaterBillingCycle(
                context.getWaterBillingRepository().nextBillId(), "2026-02",
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 15),
                new BigDecimal("112"), new BigDecimal("999"), new BigDecimal("887"), BigDecimal.ZERO, new BigDecimal("887"),
                false, new BigDecimal("55.00"), false, dummy, List.of(), List.of(), rec, WaterBillStatus.DRAFT, null
        ));
        context.getWaterBillingRepository().save(new WaterBillingCycle(
                context.getWaterBillingRepository().nextBillId(), "2026-03",
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 15),
                new BigDecimal("112"), new BigDecimal("888"), new BigDecimal("776"), BigDecimal.ZERO, new BigDecimal("776"),
                false, new BigDecimal("55.00"), false, dummy, List.of(), List.of(), rec, WaterBillStatus.CANCELLED, LocalDate.of(2026, 3, 16)
        ));

        // When OFF (default manual mode), previousReadingDate is empty
        CarriedForwardReadings offResult = context.getWaterBillingService().resolveCarriedForwardReadings();
        assertFalse(offResult.autoFillEnabled());
        assertTrue(offResult.previousReadingDate().isEmpty());

        // Turn ON existing auto-fill setting -> carries forward Jan's current reading date (2026-01-15) even across skipped months!
        context.getAppSettingsService().setAutoFillPreviousReadingsEnabled(true);
        CarriedForwardReadings onResult = context.getWaterBillingService().resolveCarriedForwardReadings();
        assertTrue(onResult.autoFillEnabled());
        assertEquals(jan.billId(), onResult.sourceBillId());
        assertEquals(LocalDate.of(2026, 1, 15), onResult.previousReadingDate().orElseThrow());
        assertEquals(0, new BigDecimal("112").compareTo(onResult.mainMeterReading().orElseThrow()));
        assertEquals(0, new BigDecimal("11").compareTo(onResult.readingForConsumer(a.id()).orElseThrow()));
    }

    @Test
    void readsLegacy21ColumnWaterBillsCsvSafelyAndBacksUpRestoresProviderItemsAndSettings() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoLegacy"));
        AppContext context = AppContext.initialize(config);

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        // Write a legacy 21-column water_bills.csv directly and delete water_bill_provider_items.csv
        String legacyBills = String.join(",", CsvWaterBillingRepository.LEGACY_BILLS_HEADER) + "\n"
                + "WB001,2026-01,2025-12-10,2026-01-10,100,110,10,6,4,false,55.00,false,400.00,50.00,0.00,450.00,330.00,120.00,0.00,FINALIZED,2026-01-12\n";
        String legacyStmts = String.join(",", CsvWaterBillingRepository.STATEMENTS_HEADER) + "\n"
                + "WS001,WB001," + a.id() + ",Household A,0,6,6,55.00,330.00,0.00,330.00\n";
        Files.writeString(config.getWaterBillsFile(), legacyBills, StandardCharsets.UTF_8);
        Files.writeString(config.getWaterBillStatementsFile(), legacyStmts, StandardCharsets.UTF_8);
        Files.deleteIfExists(config.getWaterBillProviderItemsFile());

        // AppContext.initialize must load legacy 21-column data safely with Laguna Water / 0.00 defaults
        AppContext loadedLegacy = AppContext.initialize(config);
        WaterBillingCycle legacyBill = loadedLegacy.getWaterBillingService().getBillById("WB001").orElseThrow();
        assertEquals("Laguna Water", legacyBill.providerBill().providerName());
        assertEquals(new BigDecimal("0.00"), legacyBill.providerBill().sewerCharge());
        assertEquals(new BigDecimal("0.00"), legacyBill.providerBill().vat());
        assertTrue(legacyBill.providerBill().customItems().isEmpty());

        // Set provider name to Maynilad, finalize Bill #2 with custom item, create backup, then mutate & restore
        loadedLegacy.getAppSettingsService().setDefaultWaterProviderName("Maynilad");
        loadedLegacy.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-02", LocalDate.of(2026, 1, 10), LocalDate.of(2026, 2, 10),
                        new BigDecimal("110"), new BigDecimal("125"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("6"), new BigDecimal("14"))),
                        null,
                        new ProviderWaterBill(
                                "Maynilad", new BigDecimal("500.00"), BigDecimal.ZERO, new BigDecimal("20.00"),
                                BigDecimal.ZERO, new BigDecimal("62.40"),
                                List.of(new ProviderBillItem("Maintenance Fee", new BigDecimal("40.00"), ProviderBillItemType.CHARGE)),
                                new BigDecimal("622.40")
                        ),
                        List.of()
                ),
                LocalDate.of(2026, 2, 12)
        );

        BackupRecord backup = loadedLegacy.getBackupService().createBackup();
        assertTrue(Files.isRegularFile(backup.directory().resolve(StorageConfig.WATER_BILL_PROVIDER_ITEMS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup.directory().resolve(StorageConfig.SETTINGS_FILE_NAME)));

        // Mutate provider setting after backup
        loadedLegacy.getAppSettingsService().setDefaultWaterProviderName("Other Provider");
        assertEquals("Other Provider", loadedLegacy.getAppSettingsService().getDefaultWaterProviderName());

        // Restore backup -> restores all 14 CSVs and settings.properties ("Maynilad")
        RestoreResult restored = loadedLegacy.getBackupService().restoreBackup(backup.directory());
        assertEquals(15, restored.restoredFileCount());
        assertEquals("Maynilad", loadedLegacy.getAppSettingsService().getDefaultWaterProviderName());
        assertEquals(2, loadedLegacy.getWaterBillingService().getAllFinalizedBills().size());
        assertEquals(1, loadedLegacy.getWaterBillingService().getBillById("WB002").orElseThrow().providerBill().customItems().size());

        // Corrupt water_bill_provider_items.csv in a backup copy -> validation must reject it!
        Path badBackup = config.getBackupDirectory().resolve("2026-04-01").resolve("10-00-00");
        Files.createDirectories(badBackup);
        try (var stream = Files.list(backup.directory())) {
            for (Path f : stream.filter(Files::isRegularFile).toList()) {
                Files.copy(f, badBackup.resolve(f.getFileName()));
            }
        }
        Files.writeString(
                badBackup.resolve(StorageConfig.WATER_BILL_PROVIDER_ITEMS_FILE_NAME),
                "provider_item_id,bill_id,description,item_type,amount\nPI0001,WB999,Ghost Fee,CHARGE,10.00\n",
                StandardCharsets.UTF_8
        );
        assertThrows(BackupException.class, () -> loadedLegacy.getBackupService().validateBackup(badBackup));
    }
}
