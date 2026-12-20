package com.consumo.backup;

import com.consumo.AppContext;
import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillingCycle;
import com.consumo.service.WaterBillingRequest;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillingHistoryAndBackupTest {

    @TempDir
    Path tempDir;

    @Test
    void retrievesSortedHistoryStatementsAndEnforcesFinalizedImmutability() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        Consumer c1 = context.getConsumerService().registerConsumer(
                "Alpha Household", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        Consumer c2 = context.getConsumerService().registerConsumer(
                "Beta Household", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        WaterBillingCycle novBill = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-11",
                        LocalDate.of(2026, 10, 10),
                        LocalDate.of(2026, 11, 10),
                        new BigDecimal("100"),
                        new BigDecimal("115"),
                        List.of(
                                new SubmeterReadingInput(c1.id(), c1.name(), new BigDecimal("10"), new BigDecimal("16")),
                                new SubmeterReadingInput(c2.id(), c2.name(), new BigDecimal("20"), new BigDecimal("24"))
                        ),
                        null,
                        new ProviderWaterBill(new BigDecimal("600.00"), new BigDecimal("100.00"), BigDecimal.ZERO, new BigDecimal("750.00")),
                        List.of(new AdditionalChargeInput(
                                "Environmental Charges",
                                new BigDecimal("100.00"),
                                AllocationMethod.CONSUMPTION_BASED,
                                List.of(c1.id(), c2.id()),
                                true
                        ))
                ),
                LocalDate.of(2026, 11, 12)
        );

        WaterBillingCycle decBill = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("115"),
                        new BigDecimal("130"),
                        List.of(
                                new SubmeterReadingInput(c1.id(), c1.name(), new BigDecimal("16"), new BigDecimal("21")),
                                new SubmeterReadingInput(c2.id(), c2.name(), new BigDecimal("24"), new BigDecimal("29"))
                        ),
                        null,
                        new ProviderWaterBill(new BigDecimal("620.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("700.00")),
                        List.of()
                ),
                LocalDate.of(2026, 12, 12)
        );

        // Newest-first search retrieval
        List<WaterBillingCycle> ordered = context.getWaterBillingService().searchFinalizedBills("");
        assertEquals(2, ordered.size());
        assertEquals(decBill.billId(), ordered.get(0).billId());
        assertEquals(novBill.billId(), ordered.get(1).billId());

        // Search by billing period and by household snapshot name
        assertEquals(1, context.getWaterBillingService().searchFinalizedBills("2026-11").size());
        assertEquals(2, context.getWaterBillingService().searchFinalizedBills("alpha").size());

        // Update consumer name and water rate -> historical statements must remain untouched
        context.getConsumerService().updateConsumerDetails(c1.id(), "Alpha Renamed", "", "");
        context.getWaterRateService().updateDefaultRate(new BigDecimal("70.00"), LocalDate.of(2026, 12, 20), "Rate hike");

        WaterBillingCycle retrievedNov = context.getWaterBillingService().getBillById(novBill.billId()).orElseThrow();
        HouseholdWaterStatement alphaStmt = retrievedNov.householdStatements().get(0);
        assertEquals("Alpha Household", alphaStmt.householdNameSnapshot());
        assertEquals(new BigDecimal("55.00"), alphaStmt.appliedRate());
        assertEquals(new BigDecimal("330.00"), alphaStmt.waterCharge());
        assertEquals(1, alphaStmt.additionalCharges().size());
        assertEquals("Environmental Charges", alphaStmt.additionalCharges().get(0).description());
        assertEquals(new BigDecimal("60.00"), alphaStmt.additionalCharges().get(0).amount());
        assertEquals(new BigDecimal("390.00"), alphaStmt.totalAmountDue());

        // Attempting to overwrite a finalized billing cycle must be rejected
        assertThrows(StorageException.class, () -> context.getWaterBillingRepository().save(retrievedNov));
    }

    @Test
    void backsUpAndRestoresCompleteBillingHistoryConsistently() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        Consumer c1 = context.getConsumerService().registerConsumer(
                "Dela Cruz Household", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        WaterBillingCycle bill1 = context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-11",
                        LocalDate.of(2026, 10, 10),
                        LocalDate.of(2026, 11, 10),
                        new BigDecimal("50"),
                        new BigDecimal("60"),
                        List.of(new SubmeterReadingInput(c1.id(), c1.name(), new BigDecimal("10"), new BigDecimal("18"))),
                        null,
                        new ProviderWaterBill(new BigDecimal("400.00"), new BigDecimal("80.00"), BigDecimal.ZERO, new BigDecimal("550.00")),
                        List.of(new AdditionalChargeInput(
                                "Environmental Charges",
                                new BigDecimal("80.00"),
                                AllocationMethod.CONSUMPTION_BASED,
                                List.of(c1.id()),
                                true
                        ))
                ),
                LocalDate.of(2026, 11, 12)
        );

        // Take Backup #1 (contains 1 finalized bill, 1 statement, 1 charge allocation, default ₱55 rate)
        BackupRecord backup1 = context.getBackupService().createBackup();
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.CONSUMERS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.CONSUMER_UTILITIES_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.WATER_RATES_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.WATER_BILLS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.WATER_BILL_STATEMENTS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.WATER_BILL_CHARGES_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.WATER_BILL_PROVIDER_ITEMS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.WATER_READING_CORRECTIONS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.ELECTRICITY_RATES_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.ELECTRICITY_BILLS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.ELECTRICITY_BILL_STATEMENTS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.ELECTRICITY_BILL_CHARGES_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.ELECTRICITY_BILL_PROVIDER_ITEMS_FILE_NAME)));
        assertTrue(Files.isRegularFile(backup1.directory().resolve(StorageConfig.ELECTRICITY_READING_CORRECTIONS_FILE_NAME)));

        // Mutate state after Backup #1: update rate to ₱65 and finalize Bill #2
        context.getWaterRateService().updateDefaultRate(new BigDecimal("65.00"), LocalDate.of(2026, 12, 1), "Dec increase");
        context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-12",
                        LocalDate.of(2026, 11, 10),
                        LocalDate.of(2026, 12, 10),
                        new BigDecimal("60"),
                        new BigDecimal("72"),
                        List.of(new SubmeterReadingInput(c1.id(), c1.name(), new BigDecimal("18"), new BigDecimal("28"))),
                        null,
                        new ProviderWaterBill(new BigDecimal("600.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("700.00")),
                        List.of()
                ),
                LocalDate.of(2026, 12, 12)
        );
        assertEquals(2, context.getWaterBillingService().getAllFinalizedBills().size());
        assertEquals(new BigDecimal("65.00"), context.getWaterRateService().getCurrentDefaultRate().ratePerCubicMeter());

        // Restore Backup #1 -> must create safety backup and restore exact Bill #1 history + ₱55 rate
        RestoreResult restoreResult = context.getBackupService().restoreBackup(backup1.directory());
        assertEquals(14, restoreResult.restoredFileCount());
        assertTrue(Files.isDirectory(restoreResult.safetyBackupDirectory()));

        assertEquals(1, context.getWaterBillingService().getAllFinalizedBills().size());
        WaterBillingCycle restoredBill = context.getWaterBillingService().getBillById(bill1.billId()).orElseThrow();
        assertEquals("2026-11", restoredBill.billingPeriodLabel());
        assertEquals(1, restoredBill.householdStatements().size());
        assertEquals(new BigDecimal("520.00"), restoredBill.householdStatements().get(0).totalAmountDue()); // 8*55 + 80
        assertEquals(new BigDecimal("55.00"), context.getWaterRateService().getCurrentDefaultRate().ratePerCubicMeter());

        // Corrupt a billing file inside a backup copy -> restore must fail without modifying live data
        Path corruptedBackup = config.getBackupDirectory().resolve("2026-12-10").resolve("09-00-00");
        Files.createDirectories(corruptedBackup);
        for (String name : List.of(
                StorageConfig.CONSUMERS_FILE_NAME,
                StorageConfig.CONSUMER_UTILITIES_FILE_NAME,
                StorageConfig.WATER_RATES_FILE_NAME,
                StorageConfig.WATER_BILLS_FILE_NAME,
                StorageConfig.WATER_BILL_STATEMENTS_FILE_NAME,
                StorageConfig.WATER_BILL_CHARGES_FILE_NAME,
                StorageConfig.WATER_BILL_PROVIDER_ITEMS_FILE_NAME,
                StorageConfig.WATER_READING_CORRECTIONS_FILE_NAME,
                StorageConfig.ELECTRICITY_RATES_FILE_NAME,
                StorageConfig.ELECTRICITY_BILLS_FILE_NAME,
                StorageConfig.ELECTRICITY_BILL_STATEMENTS_FILE_NAME,
                StorageConfig.ELECTRICITY_BILL_CHARGES_FILE_NAME,
                StorageConfig.ELECTRICITY_BILL_PROVIDER_ITEMS_FILE_NAME,
                StorageConfig.ELECTRICITY_READING_CORRECTIONS_FILE_NAME
        )) {
            Files.copy(backup1.directory().resolve(name), corruptedBackup.resolve(name));
        }
        // Inject orphan statement referencing unknown WB999
        Files.writeString(
                corruptedBackup.resolve(StorageConfig.WATER_BILL_STATEMENTS_FILE_NAME),
                "statement_id,bill_id,consumer_id,household_name_snapshot,previous_reading,current_reading,consumption,applied_rate,water_charge,additional_charges_total,total_amount_due\n"
                        + "WS999,WB999,C001,Ghost,0,10,10,55.00,550.00,0.00,550.00\n",
                StandardCharsets.UTF_8
        );

        assertThrows(BackupException.class, () -> context.getBackupService().restoreBackup(corruptedBackup));

        // Live data remains completely intact after failed restore
        assertEquals(1, context.getWaterBillingService().getAllFinalizedBills().size());
        assertEquals(bill1.billId(), context.getWaterBillingService().getAllFinalizedBills().get(0).billId());
    }
}
