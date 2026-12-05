package com.consumo;

import com.consumo.backup.BackupService;
import com.consumo.repository.ConsumerRepository;
import com.consumo.repository.UtilityAssignmentRepository;
import com.consumo.service.ConsumerService;
import com.consumo.service.UtilityAssignmentService;
import com.consumo.storage.CsvConsumerRepository;
import com.consumo.storage.CsvUtilityAssignmentRepository;
import com.consumo.storage.StorageConfig;
import com.consumo.storage.StorageInitializer;

import java.util.Objects;

/**
 * Lightweight composition root wiring Consumo's storage, repositories, services, and backup layer.
 */
public final class AppContext {

    private final StorageConfig storageConfig;
    private final ConsumerRepository consumerRepository;
    private final UtilityAssignmentRepository utilityAssignmentRepository;
    private final ConsumerService consumerService;
    private final UtilityAssignmentService utilityAssignmentService;
    private final BackupService backupService;

    private AppContext(StorageConfig storageConfig) {
        this.storageConfig = Objects.requireNonNull(storageConfig, "StorageConfig must not be null.");

        StorageInitializer initializer = new StorageInitializer(storageConfig);
        initializer.initialize();

        CsvConsumerRepository csvConsumerRepo = new CsvConsumerRepository(storageConfig);
        CsvUtilityAssignmentRepository csvUtilityRepo = new CsvUtilityAssignmentRepository(storageConfig);

        this.consumerRepository = csvConsumerRepo;
        this.utilityAssignmentRepository = csvUtilityRepo;
        this.utilityAssignmentService = new UtilityAssignmentService(consumerRepository, utilityAssignmentRepository);
        this.consumerService = new ConsumerService(consumerRepository, utilityAssignmentService);
        this.backupService = new BackupService(storageConfig, () -> {
            csvConsumerRepo.reload();
            csvUtilityRepo.reload();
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

    public ConsumerRepository getConsumerRepository() {
        return consumerRepository;
    }

    public UtilityAssignmentRepository getUtilityAssignmentRepository() {
        return utilityAssignmentRepository;
    }

    public ConsumerService getConsumerService() {
        return consumerService;
    }

    public UtilityAssignmentService getUtilityAssignmentService() {
        return utilityAssignmentService;
    }

    public BackupService getBackupService() {
        return backupService;
    }
}
