package com.consumo;

import com.consumo.backup.BackupService;
import com.consumo.repository.ConsumerRepository;
import com.consumo.repository.ElectricityBillingRepository;
import com.consumo.repository.ElectricityRateRepository;
import com.consumo.repository.ElectricityReadingCorrectionRepository;
import com.consumo.repository.UtilityAssignmentRepository;
import com.consumo.repository.WaterBillingRepository;
import com.consumo.repository.WaterRateRepository;
import com.consumo.repository.WaterReadingCorrectionRepository;
import com.consumo.service.AppSettingsService;
import com.consumo.service.ConsumerService;
import com.consumo.service.ElectricityBillingService;
import com.consumo.service.ElectricityRateService;
import com.consumo.service.StatementPdfExportService;
import com.consumo.service.UtilityAssignmentService;
import com.consumo.service.WaterBillingService;
import com.consumo.service.WaterRateService;
import com.consumo.storage.AppPreferencesStore;
import com.consumo.storage.CsvConsumerRepository;
import com.consumo.storage.CsvElectricityBillingRepository;
import com.consumo.storage.CsvElectricityRateRepository;
import com.consumo.storage.CsvElectricityReadingCorrectionRepository;
import com.consumo.storage.CsvUtilityAssignmentRepository;
import com.consumo.storage.CsvWaterBillingRepository;
import com.consumo.storage.CsvWaterRateRepository;
import com.consumo.storage.CsvWaterReadingCorrectionRepository;
import com.consumo.storage.MultiFileTransaction;
import com.consumo.storage.StorageConfig;
import com.consumo.storage.StorageInitializer;

import java.util.List;
import java.util.Objects;

/**
 * Lightweight composition root wiring Consumo's storage, repositories, services, and backup layer.
 */
public final class AppContext {

    private final StorageConfig storageConfig;
    private final AppPreferencesStore preferencesStore;
    private final AppSettingsService appSettingsService;
    private final ConsumerRepository consumerRepository;
    private final UtilityAssignmentRepository utilityAssignmentRepository;
    private final WaterRateRepository waterRateRepository;
    private final WaterBillingRepository waterBillingRepository;
    private final WaterReadingCorrectionRepository waterReadingCorrectionRepository;
    private final ElectricityRateRepository electricityRateRepository;
    private final ElectricityBillingRepository electricityBillingRepository;
    private final ElectricityReadingCorrectionRepository electricityReadingCorrectionRepository;
    private final ConsumerService consumerService;
    private final UtilityAssignmentService utilityAssignmentService;
    private final WaterRateService waterRateService;
    private final WaterBillingService waterBillingService;
    private final ElectricityRateService electricityRateService;
    private final ElectricityBillingService electricityBillingService;
    private final StatementPdfExportService statementPdfExportService;
    private final BackupService backupService;

    private AppContext(StorageConfig storageConfig) {
        this.storageConfig = Objects.requireNonNull(storageConfig, "StorageConfig must not be null.");
        this.preferencesStore = new AppPreferencesStore(storageConfig);
        this.appSettingsService = new AppSettingsService(preferencesStore);

        StorageInitializer initializer = new StorageInitializer(storageConfig);
        initializer.initialize();

        CsvConsumerRepository csvConsumerRepo = new CsvConsumerRepository(storageConfig);
        CsvUtilityAssignmentRepository csvUtilityRepo = new CsvUtilityAssignmentRepository(storageConfig);
        CsvWaterRateRepository csvWaterRateRepo = new CsvWaterRateRepository(storageConfig);
        CsvWaterBillingRepository csvWaterBillingRepo = new CsvWaterBillingRepository(storageConfig);
        CsvWaterReadingCorrectionRepository csvCorrectionRepo = new CsvWaterReadingCorrectionRepository(storageConfig);
        CsvElectricityRateRepository csvElectricityRateRepo = new CsvElectricityRateRepository(storageConfig);
        CsvElectricityBillingRepository csvElectricityBillingRepo = new CsvElectricityBillingRepository(storageConfig);
        CsvElectricityReadingCorrectionRepository csvElectricityCorrectionRepo = new CsvElectricityReadingCorrectionRepository(storageConfig);

        // Ensure initial default rates (₱55.00/m³ water, ₱15.77/kWh electricity) are seeded on first run.
        csvWaterRateRepo.getCurrentDefaultRate();
        csvElectricityRateRepo.getCurrentDefaultRate();

        this.consumerRepository = csvConsumerRepo;
        this.utilityAssignmentRepository = csvUtilityRepo;
        this.waterRateRepository = csvWaterRateRepo;
        this.waterBillingRepository = csvWaterBillingRepo;
        this.waterReadingCorrectionRepository = csvCorrectionRepo;
        this.electricityRateRepository = csvElectricityRateRepo;
        this.electricityBillingRepository = csvElectricityBillingRepo;
        this.electricityReadingCorrectionRepository = csvElectricityCorrectionRepo;

        this.utilityAssignmentService = new UtilityAssignmentService(consumerRepository, utilityAssignmentRepository);
        this.consumerService = new ConsumerService(consumerRepository, utilityAssignmentService);
        this.waterRateService = new WaterRateService(waterRateRepository);
        this.electricityRateService = new ElectricityRateService(electricityRateRepository);

        MultiFileTransaction billingTransaction = new MultiFileTransaction(
                List.of(
                        storageConfig.getWaterBillsFile(),
                        storageConfig.getWaterBillStatementsFile(),
                        storageConfig.getWaterBillChargesFile(),
                        storageConfig.getWaterBillProviderItemsFile(),
                        storageConfig.getWaterReadingCorrectionsFile()
                ),
                () -> {
                    csvWaterBillingRepo.reload();
                    csvCorrectionRepo.reload();
                }
        );

        MultiFileTransaction electricityTransaction = new MultiFileTransaction(
                List.of(
                        storageConfig.getElectricityBillsFile(),
                        storageConfig.getElectricityBillStatementsFile(),
                        storageConfig.getElectricityBillChargesFile(),
                        storageConfig.getElectricityBillProviderItemsFile(),
                        storageConfig.getElectricityReadingCorrectionsFile()
                ),
                () -> {
                    csvElectricityBillingRepo.reload();
                    csvElectricityCorrectionRepo.reload();
                }
        );

        this.waterBillingService = new WaterBillingService(
                consumerService,
                utilityAssignmentService,
                waterRateService,
                waterBillingRepository,
                waterReadingCorrectionRepository,
                appSettingsService,
                billingTransaction
        );
        this.electricityBillingService = new ElectricityBillingService(
                consumerService,
                utilityAssignmentService,
                electricityRateService,
                electricityBillingRepository,
                electricityReadingCorrectionRepository,
                appSettingsService,
                electricityTransaction
        );
        this.statementPdfExportService = new StatementPdfExportService(appSettingsService);
        this.backupService = new BackupService(storageConfig, () -> {
            csvConsumerRepo.reload();
            csvUtilityRepo.reload();
            csvWaterRateRepo.reload();
            csvWaterBillingRepo.reload();
            csvCorrectionRepo.reload();
            csvElectricityRateRepo.reload();
            csvElectricityBillingRepo.reload();
            csvElectricityCorrectionRepo.reload();
        });
    }

    public static AppContext initializeDefault() {
        return new AppContext(StorageConfig.resolveDefault());
    }

    public static AppContext initialize(StorageConfig storageConfig) {
        return new AppContext(storageConfig);
    }

    public StorageConfig getStorageConfig() {
        return storageConfig;
    }

    public AppPreferencesStore getPreferencesStore() {
        return preferencesStore;
    }

    public AppSettingsService getAppSettingsService() {
        return appSettingsService;
    }

    public ConsumerRepository getConsumerRepository() {
        return consumerRepository;
    }

    public UtilityAssignmentRepository getUtilityAssignmentRepository() {
        return utilityAssignmentRepository;
    }

    public WaterRateRepository getWaterRateRepository() {
        return waterRateRepository;
    }

    public WaterBillingRepository getWaterBillingRepository() {
        return waterBillingRepository;
    }

    public WaterReadingCorrectionRepository getWaterReadingCorrectionRepository() {
        return waterReadingCorrectionRepository;
    }

    public ConsumerService getConsumerService() {
        return consumerService;
    }

    public UtilityAssignmentService getUtilityAssignmentService() {
        return utilityAssignmentService;
    }

    public WaterRateService getWaterRateService() {
        return waterRateService;
    }

    public WaterBillingService getWaterBillingService() {
        return waterBillingService;
    }

    public ElectricityRateRepository getElectricityRateRepository() {
        return electricityRateRepository;
    }

    public ElectricityBillingRepository getElectricityBillingRepository() {
        return electricityBillingRepository;
    }

    public ElectricityReadingCorrectionRepository getElectricityReadingCorrectionRepository() {
        return electricityReadingCorrectionRepository;
    }

    public ElectricityRateService getElectricityRateService() {
        return electricityRateService;
    }

    public ElectricityBillingService getElectricityBillingService() {
        return electricityBillingService;
    }

    public StatementPdfExportService getStatementPdfExportService() {
        return statementPdfExportService;
    }

    public BackupService getBackupService() {
        return backupService;
    }
}
