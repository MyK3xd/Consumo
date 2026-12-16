package com.consumo.storage;

import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.Consumer;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillingCycle;
import com.consumo.service.AppSettingsService;
import com.consumo.service.ConsumerService;
import com.consumo.service.UtilityAssignmentService;
import com.consumo.service.WaterBillingRequest;
import com.consumo.service.WaterBillingService;
import com.consumo.service.WaterRateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Failure-injection and consistency tests for H3 (multi-file billing atomicity)
 * and M5 (allocation row reload consistency).
 */
class MultiFileTransactionTest {

    @TempDir
    Path tempDir;

    @Test
    void rollsBackAllFourBillingCsvFilesWhenCorrectionsWriteFails() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        new StorageInitializer(config).initialize();

        CsvConsumerRepository consumerRepo = new CsvConsumerRepository(config);
        CsvUtilityAssignmentRepository utilRepo = new CsvUtilityAssignmentRepository(config);
        CsvWaterRateRepository rateRepo = new CsvWaterRateRepository(config);
        rateRepo.getCurrentDefaultRate();

        AtomicBoolean failOnCorrectionsWrite = new AtomicBoolean(false);
        CsvWaterBillingRepository billingRepo = new CsvWaterBillingRepository(config);
        CsvWaterReadingCorrectionRepository correctionRepo = new CsvWaterReadingCorrectionRepository(
                config.getWaterReadingCorrectionsFile(),
                (path, content) -> {
                    if (failOnCorrectionsWrite.get()) {
                        throw new StorageException("Simulated disk error on water_reading_corrections.csv");
                    }
                    CsvFileSupport.writeAtomically(path, content);
                }
        );

        MultiFileTransaction tx = new MultiFileTransaction(
                List.of(
                        config.getWaterBillsFile(),
                        config.getWaterBillStatementsFile(),
                        config.getWaterBillChargesFile(),
                        config.getWaterReadingCorrectionsFile()
                ),
                () -> {
                    billingRepo.reload();
                    correctionRepo.reload();
                }
        );

        UtilityAssignmentService utilService = new UtilityAssignmentService(consumerRepo, utilRepo);
        ConsumerService consumerService = new ConsumerService(consumerRepo, utilService);
        AppSettingsService settingsService = new AppSettingsService(new AppPreferencesStore(config));
        WaterRateService rateService = new WaterRateService(rateRepo);
        WaterBillingService billingService = new WaterBillingService(
                consumerService, utilService, rateService, billingRepo, correctionRepo, settingsService, tx
        );

        Consumer a = consumerService.registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        // Finalize Bill #1 cleanly
        WaterBillingCycle bill1 = billingService.finalizeBillingCycle(
                new WaterBillingRequest(
                        "2026-01",
                        LocalDate.of(2025, 12, 10),
                        LocalDate.of(2026, 1, 10),
                        new BigDecimal("100"),
                        new BigDecimal("110"),
                        List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("5"))),
                        null,
                        new ProviderWaterBill(new BigDecimal("500.00"), new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("550.00")),
                        List.of(new AdditionalChargeInput("Environmental Charges", new BigDecimal("50.00"), AllocationMethod.CONSUMPTION_BASED, List.of(a.id()), true))
                ),
                LocalDate.of(2026, 1, 12)
        );

        String billsBefore = Files.readString(config.getWaterBillsFile(), StandardCharsets.UTF_8);
        String statementsBefore = Files.readString(config.getWaterBillStatementsFile(), StandardCharsets.UTF_8);
        String chargesBefore = Files.readString(config.getWaterBillChargesFile(), StandardCharsets.UTF_8);
        String correctionsBefore = Files.readString(config.getWaterReadingCorrectionsFile(), StandardCharsets.UTF_8);

        // Inject failure on 4th file (water_reading_corrections.csv) during Bill #2 finalization
        failOnCorrectionsWrite.set(true);
        WaterBillingRequest bill2Req = new WaterBillingRequest(
                "2026-02",
                LocalDate.of(2026, 1, 10),
                LocalDate.of(2026, 2, 10),
                new BigDecimal("110"),
                new BigDecimal("125"),
                List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("6"), new BigDecimal("12"))),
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
                        "Recalibrated"
                ))
        );

        assertThrows(StorageException.class, () -> billingService.finalizeBillingCycle(bill2Req, LocalDate.of(2026, 2, 12)));

        // Every one of the 4 CSV files must match its exact pre-operation contents
        assertEquals(billsBefore, Files.readString(config.getWaterBillsFile(), StandardCharsets.UTF_8));
        assertEquals(statementsBefore, Files.readString(config.getWaterBillStatementsFile(), StandardCharsets.UTF_8));
        assertEquals(chargesBefore, Files.readString(config.getWaterBillChargesFile(), StandardCharsets.UTF_8));
        assertEquals(correctionsBefore, Files.readString(config.getWaterReadingCorrectionsFile(), StandardCharsets.UTF_8));

        // In-memory repository caches must also be rolled back
        assertEquals(1, billingService.getAllFinalizedBills().size());
        assertTrue(billingService.getAllReadingCorrections().isEmpty());
    }

    @Test
    void rollsBackInternalThreeFileWriteWhenStatementsFileFails() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoInternal"));
        new StorageInitializer(config).initialize();

        AtomicBoolean failStatements = new AtomicBoolean(false);
        CsvWaterBillingRepository billingRepo = new CsvWaterBillingRepository(
                config,
                (path, content) -> {
                    if (failStatements.get() && path.equals(config.getWaterBillStatementsFile())) {
                        throw new StorageException("Simulated error writing water_bill_statements.csv");
                    }
                    CsvFileSupport.writeAtomically(path, content);
                }
        );

        CsvConsumerRepository consumerRepo = new CsvConsumerRepository(config);
        CsvUtilityAssignmentRepository utilRepo = new CsvUtilityAssignmentRepository(config);
        CsvWaterRateRepository rateRepo = new CsvWaterRateRepository(config);
        rateRepo.getCurrentDefaultRate();
        CsvWaterReadingCorrectionRepository corrRepo = new CsvWaterReadingCorrectionRepository(config);
        UtilityAssignmentService utilService = new UtilityAssignmentService(consumerRepo, utilRepo);
        ConsumerService consumerService = new ConsumerService(consumerRepo, utilService);
        WaterBillingService billingService = new WaterBillingService(
                consumerService, utilService, new WaterRateService(rateRepo),
                billingRepo, corrRepo, new AppSettingsService(new AppPreferencesStore(config))
        );

        Consumer a = consumerService.registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        String billsBefore = Files.readString(config.getWaterBillsFile(), StandardCharsets.UTF_8);

        failStatements.set(true);
        WaterBillingRequest req = new WaterBillingRequest(
                "2026-01", LocalDate.of(2025, 12, 10), LocalDate.of(2026, 1, 10),
                new BigDecimal("100"), new BigDecimal("110"),
                List.of(new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("5"))),
                null,
                new ProviderWaterBill(new BigDecimal("400.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("450.00")),
                List.of()
        );

        assertThrows(StorageException.class, () -> billingService.finalizeBillingCycle(req, LocalDate.of(2026, 1, 12)));

        assertEquals(billsBefore, Files.readString(config.getWaterBillsFile(), StandardCharsets.UTF_8));
        assertTrue(billingRepo.findAll().isEmpty());
    }

    @Test
    void removesNewlyCreatedFilesWhenMultiFileTransactionRollsBack() {
        Path existingFile = tempDir.resolve("existing.csv");
        Path newFile = tempDir.resolve("newly_created.csv");
        CsvFileSupport.writeAtomically(existingFile, "original-content\n");
        assertFalse(Files.exists(newFile));

        MultiFileTransaction tx = new MultiFileTransaction(List.of(existingFile, newFile), () -> {});

        assertThrows(StorageException.class, () -> tx.execute(() -> {
            CsvFileSupport.writeAtomically(existingFile, "mutated\n");
            CsvFileSupport.writeAtomically(newFile, "partial-new\n");
            throw new StorageException("Simulated mid-write crash");
        }));

        assertFalse(Files.exists(newFile), "Newly created file must be deleted on rollback");
        assertEquals("original-content\n", assertReadString(existingFile));
    }

    @Test
    void preservesChargeAllocationsConsistentlyAcrossMultipleSavesAndReloads() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("ConsumoM5"));
        new StorageInitializer(config).initialize();

        CsvConsumerRepository consumerRepo = new CsvConsumerRepository(config);
        CsvUtilityAssignmentRepository utilRepo = new CsvUtilityAssignmentRepository(config);
        CsvWaterRateRepository rateRepo = new CsvWaterRateRepository(config);
        rateRepo.getCurrentDefaultRate();
        CsvWaterBillingRepository billingRepo = new CsvWaterBillingRepository(config);
        CsvWaterReadingCorrectionRepository corrRepo = new CsvWaterReadingCorrectionRepository(config);
        UtilityAssignmentService utilService = new UtilityAssignmentService(consumerRepo, utilRepo);
        ConsumerService consumerService = new ConsumerService(consumerRepo, utilService);
        WaterBillingService billingService = new WaterBillingService(
                consumerService, utilService, new WaterRateService(rateRepo),
                billingRepo, corrRepo, new AppSettingsService(new AppPreferencesStore(config))
        );

        Consumer a = consumerService.registerConsumer("Household A", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        Consumer b = consumerService.registerConsumer("Household B", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        billingService.finalizeBillingCycle(new WaterBillingRequest(
                "2026-01", LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1),
                new BigDecimal("100"), new BigDecimal("120"),
                List.of(
                        new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("0"), new BigDecimal("6")),
                        new SubmeterReadingInput(b.id(), b.name(), new BigDecimal("0"), new BigDecimal("3"))
                ),
                null,
                new ProviderWaterBill(new BigDecimal("600.00"), new BigDecimal("120.00"), BigDecimal.ZERO, new BigDecimal("720.00")),
                List.of(new AdditionalChargeInput("Environmental Charges", new BigDecimal("120.00"), AllocationMethod.CONSUMPTION_BASED, List.of(a.id(), b.id()), true))
        ), LocalDate.of(2026, 1, 2));

        billingService.finalizeBillingCycle(new WaterBillingRequest(
                "2026-02", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1),
                new BigDecimal("120"), new BigDecimal("140"),
                List.of(
                        new SubmeterReadingInput(a.id(), a.name(), new BigDecimal("6"), new BigDecimal("12")),
                        new SubmeterReadingInput(b.id(), b.name(), new BigDecimal("3"), new BigDecimal("9"))
                ),
                null,
                new ProviderWaterBill(new BigDecimal("700.00"), new BigDecimal("90.00"), BigDecimal.ZERO, new BigDecimal("790.00")),
                List.of(new AdditionalChargeInput("Environmental Charges", new BigDecimal("90.00"), AllocationMethod.EQUAL, List.of(a.id(), b.id()), true))
        ), LocalDate.of(2026, 2, 2));

        // Reload fresh repository from disk and verify both bills and charge allocations match
        CsvWaterBillingRepository reloaded = new CsvWaterBillingRepository(config);
        List<WaterBillingCycle> all = reloaded.findAll();
        assertEquals(2, all.size());
        assertEquals(new BigDecimal("80.00"), all.get(0).additionalCharges().get(0).householdAllocations().get(a.id()));
        assertEquals(new BigDecimal("40.00"), all.get(0).additionalCharges().get(0).householdAllocations().get(b.id()));
        assertEquals(new BigDecimal("45.00"), all.get(1).additionalCharges().get(0).householdAllocations().get(a.id()));
        assertEquals(new BigDecimal("45.00"), all.get(1).additionalCharges().get(0).householdAllocations().get(b.id()));
    }

    private static String assertReadString(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
    }
}
