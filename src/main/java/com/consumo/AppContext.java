package com.consumo;

import com.consumo.backup.BackupService;
import com.consumo.repository.ConsumerRepository;
import com.consumo.repository.UtilityAssignmentRepository;
import com.consumo.repository.WaterBillingRepository;
import com.consumo.repository.WaterRateRepository;
import com.consumo.service.ConsumerService;
import com.consumo.service.UtilityAssignmentService;
import com.consumo.service.WaterBillingService;
import com.consumo.service.WaterRateService;
import com.consumo.storage.AppPreferencesStore;
import com.consumo.storage.CsvConsumerRepository;
import com.consumo.storage.CsvUtilityAssignmentRepository;
import com.consumo.storage.CsvWaterBillingRepository;
import com.consumo.storage.CsvWaterRateRepository;
import com.consumo.storage.StorageConfig;
import com.consumo.storage.StorageInitializer;

import java.util.Objects;

/**
 * Lightweight composition root wiring Consumo's storage, repositories, services, and backup layer.
 */
public final class AppContext {

    private final StorageConfig storageConfig;
    private final AppPreferencesStore preferencesStore;
    private final ConsumerRepository consumerRepository;
    private final UtilityAssignmentRepository utilityAssignmentRepository;
    private final WaterRateRepository waterRateRepository;
    private final WaterBillingRepository waterBillingRepository;
    private final ConsumerService consumerService;
    private final UtilityAssignmentService utilityAssignmentService;
    private final WaterRateService waterRateService;
    private final WaterBillingService waterBillingService;
    private final BackupService backupService;

    private AppContext(StorageConfig storageConfig) {
        this.storageConfig = Objects.requireNonNull(storageConfig, "StorageConfig must not be null.");
        this.preferencesStore = new AppPreferencesStore(storageConfig);

        StorageInitializer initializer = new StorageInitializer(storageConfig);
        initializer.initialize();

        CsvConsumerRepository csvConsumerRepo = new CsvConsumerRepository(storageConfig);
        CsvUtilityAssignmentRepository csvUtilityRepo = new CsvUtilityAssignmentRepository(storageConfig);
        CsvWaterRateRepository csvWaterRateRepo = new CsvWaterRateRepository(storageConfig);
        CsvWaterBillingRepository csvWaterBillingRepo = new CsvWaterBillingRepository(storageConfig);

        // Ensure the initial ₱55.00 default rate is seeded on first run.
        csvWaterRateRepo.getCurrentDefaultRate();

        this.consumerRepository = csvConsumerRepo;
        this.utilityAssignmentRepository = csvUtilityRepo;
        this.waterRateRepository = csvWaterRateRepo;
        this.waterBillingRepository = csvWaterBillingRepo;

        this.utilityAssignmentService = new UtilityAssignmentService(consumerRepository, utilityAssignmentRepository);
        this.consumerService = new ConsumerService(consumerRepository, utilityAssignmentService);
        this.waterRateService = new WaterRateService(waterRateRepository);
        this.waterBillingService = new WaterBillingService(
                consumerService,
                utilityAssignmentService,
                waterRateService,
                waterBillingRepository
        );
        this.backupService = new BackupService(storageConfig, () -> {
            csvConsumerRepo.reload();
            csvUtilityRepo.reload();
            csvWaterRateRepo.reload();
            csvWaterBillingRepo.reload();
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

    public BackupService getBackupService() {
        return backupService;
    }
}
