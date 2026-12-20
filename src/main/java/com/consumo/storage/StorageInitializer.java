package com.consumo.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Ensures the configured data and backup directories and initial CSV files exist on startup.
 */
public final class StorageInitializer {

    private final StorageConfig config;

    public StorageInitializer(StorageConfig config) {
        this.config = Objects.requireNonNull(config, "StorageConfig must not be null.");
    }

    /**
     * Creates data and backup directories if missing, generates initial empty CSV files
     * with valid headers if absent, and validates existing CSV files.
     */
    public void initialize() {
        try {
            Files.createDirectories(config.getDataDirectory());
            Files.createDirectories(config.getBackupDirectory());
        } catch (IOException ex) {
            throw new StorageException(
                    "Unable to create storage directories at " + config.getDataDirectory()
                            + " / " + config.getBackupDirectory(),
                    ex
            );
        }

        ensureCsvFile(config.getConsumersFile(), CsvConsumerRepository.HEADER);
        ensureCsvFile(config.getConsumerUtilitiesFile(), CsvUtilityAssignmentRepository.HEADER);
        ensureCsvFile(config.getWaterRatesFile(), CsvWaterRateRepository.HEADER);
        ensureCsvFile(config.getWaterBillsFile(), CsvWaterBillingRepository.BILLS_HEADER);
        ensureCsvFile(config.getWaterBillStatementsFile(), CsvWaterBillingRepository.STATEMENTS_HEADER);
        ensureCsvFile(config.getWaterBillChargesFile(), CsvWaterBillingRepository.CHARGES_HEADER);
        ensureCsvFile(config.getWaterBillProviderItemsFile(), CsvWaterBillingRepository.PROVIDER_ITEMS_HEADER);
        ensureCsvFile(config.getWaterReadingCorrectionsFile(), CsvWaterReadingCorrectionRepository.HEADER);
        ensureCsvFile(config.getElectricityRatesFile(), CsvElectricityRateRepository.HEADER);
        ensureCsvFile(config.getElectricityBillsFile(), CsvElectricityBillingRepository.BILLS_HEADER);
        ensureCsvFile(config.getElectricityBillStatementsFile(), CsvElectricityBillingRepository.STATEMENTS_HEADER);
        ensureCsvFile(config.getElectricityBillChargesFile(), CsvElectricityBillingRepository.CHARGES_HEADER);
        ensureCsvFile(config.getElectricityBillProviderItemsFile(), CsvElectricityBillingRepository.PROVIDER_ITEMS_HEADER);
        ensureCsvFile(config.getElectricityReadingCorrectionsFile(), CsvElectricityReadingCorrectionRepository.HEADER);

        // Validate existing files immediately on startup so corruption is caught early.
        CsvConsumerRepository.loadAndValidateFile(config.getConsumersFile());
        CsvUtilityAssignmentRepository.loadAndValidateFile(config.getConsumerUtilitiesFile());
        CsvWaterRateRepository.loadAndValidateFile(config.getWaterRatesFile());
        CsvWaterBillingRepository.loadAndValidateFiles(
                config.getWaterBillsFile(),
                config.getWaterBillStatementsFile(),
                config.getWaterBillChargesFile(),
                config.getWaterBillProviderItemsFile()
        );
        CsvWaterReadingCorrectionRepository.loadAndValidateFile(config.getWaterReadingCorrectionsFile());
        CsvElectricityRateRepository.loadAndValidateFile(config.getElectricityRatesFile());
        CsvElectricityBillingRepository.loadAndValidateFiles(
                config.getElectricityBillsFile(),
                config.getElectricityBillStatementsFile(),
                config.getElectricityBillChargesFile(),
                config.getElectricityBillProviderItemsFile()
        );
        CsvElectricityReadingCorrectionRepository.loadAndValidateFile(config.getElectricityReadingCorrectionsFile());
    }

    private void ensureCsvFile(Path file, List<String> header) {
        if (!Files.exists(file)) {
            String initialContent = CsvCodec.formatDocument(header, List.of());
            CsvFileSupport.writeAtomically(file, initialContent);
        }
    }
}
