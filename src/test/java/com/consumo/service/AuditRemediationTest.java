package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.backup.BackupException;
import com.consumo.backup.BackupRecord;
import com.consumo.backup.BackupService;
import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.Consumer;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityAssignment;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verification tests covering audit remediation findings:
 * H1, H2, M1, M2, M3, M4, and L1.
 */
class AuditRemediationTest {

    @TempDir
    Path tempDir;

    @Test
    void h1PreventsDuplicateFinalizationForSamePeriodAndReadingDates() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoH1"));
        AppContext context = AppContext.initialize(config);

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        WaterBillingRequest req = new WaterBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("100"),
                new BigDecimal("115"),
                List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("10"), new BigDecimal("20"))),
                null,
                new ProviderWaterBill(new BigDecimal("600.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("650.00")),
                List.of()
        );

        WaterBillingCycle saved = context.getWaterBillingService().finalizeBillingCycle(req, LocalDate.of(2026, 12, 12));
        assertEquals("WB001", saved.billId());

        // Second attempt with identical period & reading dates must be rejected
        ValidationException ex = assertThrows(
                ValidationException.class,
                () -> context.getWaterBillingService().finalizeBillingCycle(req, LocalDate.of(2026, 12, 12))
        );
        assertTrue(ex.getMessage().contains("WB001"));
        assertEquals(1, context.getWaterBillingService().getAllFinalizedBills().size());
    }

    @Test
    void h2RollsBackLiveDataWhenRepositoryReloadFailsDuringRestore() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoH2Reload"));
        AppContext context = AppContext.initialize(config);

        context.getConsumerService().registerConsumer("Before Backup", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        BackupRecord initialBackup = context.getBackupService().createBackup();

        // Mutate live data after backup
        context.getConsumerService().registerConsumer("After Backup", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 2, 1));
        assertEquals(2, context.getConsumerService().getAllConsumers().size());

        // Simulate reload failure on first invocation (during restore), then allow rollback reload
        AtomicBoolean failFirstReload = new AtomicBoolean(true);
        BackupService faultyReloadBackupService = new BackupService(config, () -> {
            if (failFirstReload.compareAndSet(true, false)) {
                throw new StorageException("Simulated repository reload failure");
            }
        });

        assertThrows(BackupException.class, () -> faultyReloadBackupService.restoreBackup(initialBackup.directory()));

        // Live data on disk must have been rolled back to the 2-consumer state!
        AppContext reloaded = AppContext.initialize(config);
        assertEquals(2, reloaded.getConsumerService().getAllConsumers().size());
        assertTrue(reloaded.getConsumerService().getConsumer("C002").isPresent());
    }

    @Test
    void h2RejectsInvalidSourceBillIdAndUnknownOrMalformedConsumerIdsInBackup() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoH2Val"));
        AppContext context = AppContext.initialize(config);

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        context.getWaterBillingService().finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-01", LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1),
                        new BigDecimal("100"), new BigDecimal("110"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("5"))),
                        null,
                        new ProviderWaterBill(new BigDecimal("300.00"), new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("350.00")),
                        List.of(new AdditionalChargeInput("Environmental Charges", new BigDecimal("50.00"), AllocationMethod.CONSUMPTION_BASED, List.of(a.id()), true))
                ),
                LocalDate.of(2026, 1, 2)
        );
        BackupRecord validBackup = context.getBackupService().createBackup();

        // 1. Invalid source_bill_id in water_reading_corrections.csv
        Path badSourceDir = copyBackupTo(validBackup.directory(), config.getBackupDirectory().resolve("2026-03-01/10-00-00"));
        Files.writeString(
                badSourceDir.resolve(StorageConfig.WATER_READING_CORRECTIONS_FILE_NAME),
                "correction_id,bill_id,source_bill_id,meter_type,consumer_id,meter_label,original_auto_filled_reading,corrected_previous_reading,reason,recorded_date\n"
                        + "RC001,WB001,WB999,SUBMETER,C001,Household A,0,1,Bad source bill,2026-01-02\n",
                StandardCharsets.UTF_8
        );
        assertThrows(BackupException.class, () -> context.getBackupService().validateBackup(badSourceDir));

        // 2. Unknown consumer_id in water_bill_statements.csv
        Path badStmtConsumerDir = copyBackupTo(validBackup.directory(), config.getBackupDirectory().resolve("2026-03-01/10-00-01"));
        Files.writeString(
                badStmtConsumerDir.resolve(StorageConfig.WATER_BILL_STATEMENTS_FILE_NAME),
                "statement_id,bill_id,consumer_id,household_name_snapshot,previous_reading,current_reading,consumption,applied_rate,water_charge,additional_charges_total,total_amount_due\n"
                        + "WS001,WB001,C999,Ghost,0,5,5,55.00,275.00,50.00,325.00\n",
                StandardCharsets.UTF_8
        );
        assertThrows(BackupException.class, () -> context.getBackupService().validateBackup(badStmtConsumerDir));

        // 3. Malformed consumer_id in water_bill_charges.csv
        Path badChargeConsumerDir = copyBackupTo(validBackup.directory(), config.getBackupDirectory().resolve("2026-03-01/10-00-02"));
        Files.writeString(
                badChargeConsumerDir.resolve(StorageConfig.WATER_BILL_CHARGES_FILE_NAME),
                "allocation_row_id,charge_id,bill_id,description,total_charge_amount,allocation_method,is_environmental_charge,consumer_id,allocated_amount\n"
                        + "CA0001,AC001,WB001,Environmental Charges,50.00,CONSUMPTION_BASED,true,INVALID_ID,50.00\n",
                StandardCharsets.UTF_8
        );
        assertThrows(BackupException.class, () -> context.getBackupService().validateBackup(badChargeConsumerDir));
    }

    @Test
    void m1HandlesRepeatingDecimalsThreeDecimalInputsVerySmallChargesAndUnevenSplits() {
        List<String> three = List.of("C001", "C002", "C003");

        // 1. Repeating decimals (7:3:3 on ₱100.00)
        Map<String, BigDecimal> uneven = WaterBillingCalculator.allocateCharge(
                "Uneven", new BigDecimal("100.00"), AllocationMethod.CONSUMPTION_BASED, three,
                Map.of("C001", new BigDecimal("7"), "C002", new BigDecimal("3"), "C003", new BigDecimal("3"))
        );
        BigDecimal unevenSum = uneven.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(new BigDecimal("100.00"), unevenSum);
        uneven.values().forEach(v -> assertTrue(v.compareTo(BigDecimal.ZERO) >= 0));

        // 2. Three-decimal input (₱10.005 -> normalized to ₱10.01)
        Map<String, BigDecimal> threeDec = WaterBillingCalculator.allocateCharge(
                "ThreeDec", new BigDecimal("10.005"), AllocationMethod.CONSUMPTION_BASED, three,
                Map.of("C001", new BigDecimal("1"), "C002", new BigDecimal("1"), "C003", new BigDecimal("1"))
        );
        assertEquals(new BigDecimal("10.01"), threeDec.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));

        // 3. Very small charge (₱0.01 across 3 households -> 0.01 + 0.00 + 0.00)
        Map<String, BigDecimal> tiny = WaterBillingCalculator.allocateCharge(
                "Tiny", new BigDecimal("0.01"), AllocationMethod.CONSUMPTION_BASED, three,
                Map.of("C001", new BigDecimal("2"), "C002", new BigDecimal("5"), "C003", new BigDecimal("3"))
        );
        assertEquals(new BigDecimal("0.01"), tiny.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(new BigDecimal("0.01"), tiny.get("C002"));
        assertEquals(new BigDecimal("0.00"), tiny.get("C001"));
        assertEquals(new BigDecimal("0.00"), tiny.get("C003"));

        // 4. Zero-consumption validation still rejects
        assertThrows(ValidationException.class, () -> WaterBillingCalculator.allocateCharge(
                "Zero", new BigDecimal("50.00"), AllocationMethod.CONSUMPTION_BASED, three,
                Map.of("C001", BigDecimal.ZERO, "C002", BigDecimal.ZERO, "C003", BigDecimal.ZERO)
        ));
    }

    @Test
    void m2TracksDistinctSourceBillIdPerHouseholdWhenOneSkipsACycle() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoM2"));
        AppContext context = AppContext.initialize(config);
        context.getAppSettingsService().setAutoFillPreviousReadingsEnabled(true);

        Consumer a = context.getConsumerService().registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        Consumer b = context.getConsumerService().registerConsumer("Household B", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        // WB001 (Jan): includes both A and B
        WaterBillingCycle jan = context.getWaterBillingService().finalizeBillingCycle(new WaterBillingRequest(
                "2026-01", LocalDate.of(2025, 12, 10), LocalDate.of(2026, 1, 10),
                new BigDecimal("100"), new BigDecimal("120"),
                List.of(
                        new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("10")),
                        new SubmeterReadingInput(b.id(), b.name(), new BigDecimal("0"), new BigDecimal("8"))
                ),
                null,
                new ProviderWaterBill(new BigDecimal("1000.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("1000.00")),
                List.of()
        ), LocalDate.of(2026, 1, 12));

        // WB002 (Feb): includes only A (B skipped Feb)
        WaterBillingCycle feb = context.getWaterBillingService().finalizeBillingCycle(new WaterBillingRequest(
                "2026-02", LocalDate.of(2026, 1, 10), LocalDate.of(2026, 2, 10),
                new BigDecimal("120"), new BigDecimal("135"),
                List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("10"), new BigDecimal("18"))),
                null,
                new ProviderWaterBill(new BigDecimal("600.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("600.00")),
                List.of()
        ), LocalDate.of(2026, 2, 12));

        CarriedForwardReadings carried = context.getWaterBillingService().resolveCarriedForwardReadings();
        assertEquals(feb.billId(), carried.sourceBillId()); // Main meter from WB002
        assertEquals(feb.billId(), carried.sourceBillIdForConsumer(a.id()).orElseThrow());
        assertEquals(jan.billId(), carried.sourceBillIdForConsumer(b.id()).orElseThrow()); // B came from WB001!
        assertEquals(0, new BigDecimal("18").compareTo(carried.readingForConsumer(a.id()).orElseThrow()));
        assertEquals(0, new BigDecimal("8").compareTo(carried.readingForConsumer(b.id()).orElseThrow()));

        // Recording a manual correction on B uses B's true sourceBillId (WB001)
        WaterBillingCycle mar = context.getWaterBillingService().finalizeBillingCycle(new WaterBillingRequest(
                "2026-03", LocalDate.of(2026, 2, 10), LocalDate.of(2026, 3, 10),
                new BigDecimal("135"), new BigDecimal("155"),
                List.of(
                        new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("18"), new BigDecimal("25")),
                        new SubmeterReadingInput(b.id(), b.name(), new BigDecimal("9"), new BigDecimal("15"))
                ),
                null,
                new ProviderWaterBill(new BigDecimal("900.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("900.00")),
                List.of(),
                List.of(new MeterReadingCorrectionInput(
                        carried.sourceBillIdForConsumer(b.id()).orElseThrow(),
                        MeterReadingCorrectionInput.METER_SUBMETER,
                        b.id(),
                        b.name(),
                        new BigDecimal("8"),
                        new BigDecimal("9"),
                        "Verified submeter after skipped month"
                ))
        ), LocalDate.of(2026, 3, 12));

        List<MeterReadingCorrection> corrs = context.getWaterBillingService().getReadingCorrectionsForBill(mar.billId());
        assertEquals(1, corrs.size());
        assertEquals(jan.billId(), corrs.get(0).sourceBillId());
    }

    @Test
    void m3AndM4FlagStaleChargeParticipantsWithoutRedistributionAndPreserveEnvSelections() {
        WaterBillingFormState state = new WaterBillingFormState();
        state.syncEligibleConsumers(List.of("C001", "C002", "C003"));

        // M4: User unchecks C002 for Environmental Charges
        state.setEnvParticipantSelected("C002", false);
        assertTrue(state.isEnvParticipantSelected("C001"));
        assertFalse(state.isEnvParticipantSelected("C002"));
        assertTrue(state.isEnvParticipantSelected("C003"));

        // User adds a custom charge targeting C001 & C002
        AdditionalChargeInput custom = new AdditionalChargeInput(
                "Shared Pump", new BigDecimal("100.00"), AllocationMethod.EQUAL, List.of("C001", "C002"), false
        );
        state.addCustomCharge(custom);

        // Simulate navigating away: C003 is archived/water-deactivated, C004 is newly added
        state.syncEligibleConsumers(List.of("C001", "C002", "C004"));
        // C002 must REMAIN unchecked (M4), C004 defaults to checked, C003 removed
        assertFalse(state.isEnvParticipantSelected("C002"));
        assertTrue(state.isEnvParticipantSelected("C004"));
        assertFalse(state.isEnvParticipantSelected("C003"));

        // Now C002 is archived or its Water utility is deactivated -> C002 becomes stale in custom charge (M3)
        Set<String> afterArchive = Set.of("C001", "C004");
        state.syncEligibleConsumers(afterArchive);
        assertEquals(List.of("C002"), state.findIneligibleParticipants(custom, afterArchive));
        // Custom charge MUST NOT be silently modified to redistribute 100% to C001
        assertEquals(List.of("C001", "C002"), state.getCustomCharges().get(0).participatingConsumerIds());
        // Validation MUST block preview/finalization with a clear error
        ValidationException ex = assertThrows(ValidationException.class, () -> state.validateCustomCharges(afterArchive));
        assertTrue(ex.getMessage().contains("C002"));
    }

    @Test
    void l1GroupedActiveAssignmentsAndCachedRepositoriesStayConsistent() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoL1"));
        AppContext context = AppContext.initialize(config);

        Consumer a = context.getConsumerService().registerConsumer("A", "", "", List.of(UtilityType.WATER, UtilityType.ELECTRICITY), LocalDate.of(2026, 1, 1));
        Consumer b = context.getConsumerService().registerConsumer("B", "", "", List.of(UtilityType.ROOM), LocalDate.of(2026, 1, 1));

        Map<String, List<UtilityAssignment>> grouped = context.getUtilityAssignmentService().getActiveAssignmentsGroupedByConsumer();
        assertEquals(2, grouped.get(a.id()).size());
        assertEquals(1, grouped.get(b.id()).size());

        // Deactivate WATER on A -> cache updates immediately and eligible water list reflects change
        UtilityAssignment aWater = grouped.get(a.id()).stream()
                .filter(u -> u.utilityType() == UtilityType.WATER).findFirst().orElseThrow();
        context.getUtilityAssignmentService().deactivateUtility(aWater.id(), LocalDate.of(2026, 2, 1));

        assertEquals(1, context.getUtilityAssignmentService().getActiveAssignmentsGroupedByConsumer().get(a.id()).size());
        assertTrue(context.getWaterBillingService().getEligibleWaterConsumers().isEmpty());
    }

    private static Path copyBackupTo(Path sourceDir, Path targetDir) throws IOException {
        Files.createDirectories(targetDir);
        try (var stream = Files.list(sourceDir)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                Files.copy(file, targetDir.resolve(file.getFileName()));
            }
        }
        return targetDir;
    }
}
