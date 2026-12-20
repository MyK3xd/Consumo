package com.consumo.backup;

import com.consumo.model.AdditionalChargeAllocation;
import com.consumo.model.Consumer;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.ElectricityChargeAllocation;
import com.consumo.model.HouseholdElectricityStatement;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.WaterBillingCycle;
import com.consumo.storage.AppPreferencesStore;
import com.consumo.storage.CsvConsumerRepository;
import com.consumo.storage.CsvElectricityBillingRepository;
import com.consumo.storage.CsvElectricityRateRepository;
import com.consumo.storage.CsvElectricityReadingCorrectionRepository;
import com.consumo.storage.CsvUtilityAssignmentRepository;
import com.consumo.storage.CsvWaterBillingRepository;
import com.consumo.storage.CsvWaterRateRepository;
import com.consumo.storage.CsvWaterReadingCorrectionRepository;
import com.consumo.storage.StorageConfig;
import com.consumo.storage.StorageException;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Manages timestamped full-directory backups and validated restorations of Consumo's data folder.
 *
 * <p>Directory layout:
 * <pre>
 * backup-data/
 * └── YYYY-MM-DD/
 *     └── HH-mm-ss/
 *         ├── consumers.csv
 *         └── consumer_utilities.csv
 * </pre>
 *
 * <p>Old backups are never automatically deleted. Before restoring any backup, the target
 * backup is validated and a safety backup of the current data directory is created first.</p>
 */
public final class BackupService {

    private static final DateTimeFormatter DATE_DIR_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_DIR_FORMAT = DateTimeFormatter.ofPattern("HH-mm-ss");
    private static final DateTimeFormatter DISPLAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern CONSUMER_ID_PATTERN = Pattern.compile("^C\\d+$");
    private static final String TEMP_PREFIX = ".tmp-";

    private static final List<String> REQUIRED_DATA_FILES = List.of(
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
    );

    private final StorageConfig storageConfig;
    private final Clock clock;
    private final Runnable afterRestoreHook;

    public BackupService(StorageConfig storageConfig) {
        this(storageConfig, Clock.systemDefaultZone(), () -> {});
    }

    public BackupService(StorageConfig storageConfig, Runnable afterRestoreHook) {
        this(storageConfig, Clock.systemDefaultZone(), afterRestoreHook);
    }

    public BackupService(StorageConfig storageConfig, Clock clock, Runnable afterRestoreHook) {
        this.storageConfig = Objects.requireNonNull(storageConfig, "StorageConfig must not be null.");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null.");
        this.afterRestoreHook = afterRestoreHook == null ? () -> {} : afterRestoreHook;
    }

    /**
     * Creates a timestamped backup of all regular files in the configured data directory.
     * Uses a staging directory so failed operations never leave partial backups behind.
     */
    public synchronized BackupRecord createBackup() {
        Path dataDir = storageConfig.getDataDirectory();
        if (!Files.exists(dataDir) || !Files.isDirectory(dataDir)) {
            throw new BackupException("Data directory does not exist: " + dataDir);
        }

        List<Path> sourceFiles = listRegularFiles(dataDir);
        for (String requiredFile : REQUIRED_DATA_FILES) {
            if (!Files.isRegularFile(dataDir.resolve(requiredFile))) {
                throw new BackupException(
                        "Cannot create backup because required file is missing from data directory: " + requiredFile
                );
            }
        }

        LocalDateTime now = LocalDateTime.now(clock);
        Path dateFolder = storageConfig.getBackupDirectory().resolve(now.format(DATE_DIR_FORMAT));
        Path stagingDir = null;
        boolean moved = false;

        try {
            Files.createDirectories(dateFolder);
            stagingDir = dateFolder.resolve(TEMP_PREFIX + "backup-" + UUID.randomUUID());
            Files.createDirectories(stagingDir);

            List<String> copiedNames = new ArrayList<>();
            for (Path sourceFile : sourceFiles) {
                String fileName = sourceFile.getFileName().toString();
                if (fileName.startsWith(".")) {
                    continue;
                }
                Files.copy(sourceFile, stagingDir.resolve(fileName), StandardCopyOption.COPY_ATTRIBUTES);
                copiedNames.add(fileName);
            }
            // Include settings.properties in the backup snapshot when present
            Path settingsFile = storageConfig.getSettingsFile();
            if (Files.isRegularFile(settingsFile)) {
                String settingsName = settingsFile.getFileName().toString();
                if (!copiedNames.contains(settingsName)) {
                    Files.copy(settingsFile, stagingDir.resolve(settingsName), StandardCopyOption.COPY_ATTRIBUTES);
                    copiedNames.add(settingsName);
                }
            }
            copiedNames.sort(String::compareTo);

            Path targetBackupDir = resolveUniqueBackupDir(dateFolder, now.format(TIME_DIR_FORMAT));
            moveDirectory(stagingDir, targetBackupDir);
            moved = true;

            String label = buildDisplayLabel(now, targetBackupDir.getFileName().toString());
            return new BackupRecord(targetBackupDir, now, label, List.copyOf(copiedNames));
        } catch (IOException ex) {
            throw new BackupException("Failed to create backup in " + dateFolder, ex);
        } finally {
            if (stagingDir != null && !moved) {
                deleteDirectoryQuietly(stagingDir);
            }
        }
    }

    /**
     * Lists all available timestamped backups sorted newest-first.
     */
    public synchronized List<BackupRecord> listBackups() {
        Path backupRoot = storageConfig.getBackupDirectory();
        if (!Files.exists(backupRoot) || !Files.isDirectory(backupRoot)) {
            return List.of();
        }

        List<BackupRecord> records = new ArrayList<>();
        try (Stream<Path> dateDirs = Files.list(backupRoot)) {
            for (Path dateDir : dateDirs.toList()) {
                if (!Files.isDirectory(dateDir)) {
                    continue;
                }
                String dateName = dateDir.getFileName().toString();
                if (dateName.startsWith(".")) {
                    continue;
                }
                LocalDate parsedDate = tryParseDate(dateName);
                if (parsedDate == null) {
                    continue;
                }

                try (Stream<Path> timeDirs = Files.list(dateDir)) {
                    for (Path timeDir : timeDirs.toList()) {
                        if (!Files.isDirectory(timeDir)) {
                            continue;
                        }
                        String timeName = timeDir.getFileName().toString();
                        if (timeName.startsWith(".")) {
                            continue;
                        }
                        LocalTime parsedTime = tryParseTime(timeName);
                        if (parsedTime == null) {
                            continue;
                        }

                        LocalDateTime timestamp = LocalDateTime.of(parsedDate, parsedTime);
                        List<String> files = listRegularFiles(timeDir).stream()
                                .map(p -> p.getFileName().toString())
                                .filter(name -> !name.startsWith("."))
                                .sorted()
                                .toList();
                        String label = buildDisplayLabel(timestamp, timeName);
                        records.add(new BackupRecord(timeDir, timestamp, label, files));
                    }
                }
            }
        } catch (IOException ex) {
            throw new BackupException("Failed to list backups in " + backupRoot, ex);
        }

        records.sort(Comparator
                .comparing(BackupRecord::timestamp)
                .thenComparing(r -> r.directory().getFileName().toString())
                .reversed());
        return List.copyOf(records);
    }

    /**
     * Validates that a backup directory exists, contains all required CSV files,
     * has valid CSV headers/rows/unique IDs, and satisfies consumer-to-utility referential integrity.
     */
    public void validateBackup(Path backupDir) {
        if (backupDir == null || !Files.exists(backupDir) || !Files.isDirectory(backupDir)) {
            throw new BackupException("Selected backup directory does not exist: " + backupDir);
        }

        Path consumersFile = backupDir.resolve(StorageConfig.CONSUMERS_FILE_NAME);
        Path utilitiesFile = backupDir.resolve(StorageConfig.CONSUMER_UTILITIES_FILE_NAME);
        Path waterRatesFile = backupDir.resolve(StorageConfig.WATER_RATES_FILE_NAME);
        Path waterBillsFile = backupDir.resolve(StorageConfig.WATER_BILLS_FILE_NAME);
        Path waterStatementsFile = backupDir.resolve(StorageConfig.WATER_BILL_STATEMENTS_FILE_NAME);
        Path waterChargesFile = backupDir.resolve(StorageConfig.WATER_BILL_CHARGES_FILE_NAME);
        Path waterProviderItemsFile = backupDir.resolve(StorageConfig.WATER_BILL_PROVIDER_ITEMS_FILE_NAME);
        Path waterCorrectionsFile = backupDir.resolve(StorageConfig.WATER_READING_CORRECTIONS_FILE_NAME);
        Path elecRatesFile = backupDir.resolve(StorageConfig.ELECTRICITY_RATES_FILE_NAME);
        Path elecBillsFile = backupDir.resolve(StorageConfig.ELECTRICITY_BILLS_FILE_NAME);
        Path elecStatementsFile = backupDir.resolve(StorageConfig.ELECTRICITY_BILL_STATEMENTS_FILE_NAME);
        Path elecChargesFile = backupDir.resolve(StorageConfig.ELECTRICITY_BILL_CHARGES_FILE_NAME);
        Path elecProviderItemsFile = backupDir.resolve(StorageConfig.ELECTRICITY_BILL_PROVIDER_ITEMS_FILE_NAME);
        Path elecCorrectionsFile = backupDir.resolve(StorageConfig.ELECTRICITY_READING_CORRECTIONS_FILE_NAME);
        Path backupSettingsFile = backupDir.resolve(StorageConfig.SETTINGS_FILE_NAME);

        for (String required : REQUIRED_DATA_FILES) {
            Path candidate = backupDir.resolve(required);
            if (!Files.exists(candidate) || !Files.isRegularFile(candidate) || !Files.isReadable(candidate)) {
                throw new BackupException(
                        "Backup validation failed: missing or unreadable required file '" + required
                                + "' in " + backupDir
                );
            }
        }

        List<Consumer> consumers;
        List<UtilityAssignment> assignments;
        List<WaterBillingCycle> bills;
        List<MeterReadingCorrection> corrections;
        List<ElectricityBillingCycle> electricityBills;
        List<MeterReadingCorrection> electricityCorrections;
        try {
            consumers = CsvConsumerRepository.loadAndValidateFile(consumersFile);
            assignments = CsvUtilityAssignmentRepository.loadAndValidateFile(utilitiesFile);
            CsvWaterRateRepository.loadAndValidateFile(waterRatesFile);
            bills = CsvWaterBillingRepository.loadAndValidateFiles(
                    waterBillsFile,
                    waterStatementsFile,
                    waterChargesFile,
                    waterProviderItemsFile
            );
            corrections = CsvWaterReadingCorrectionRepository.loadAndValidateFile(waterCorrectionsFile);
            CsvElectricityRateRepository.loadAndValidateFile(elecRatesFile);
            electricityBills = CsvElectricityBillingRepository.loadAndValidateFiles(
                    elecBillsFile,
                    elecStatementsFile,
                    elecChargesFile,
                    elecProviderItemsFile
            );
            electricityCorrections = CsvElectricityReadingCorrectionRepository.loadAndValidateFile(elecCorrectionsFile);
            AppPreferencesStore.validateSettingsFileIfPresent(backupSettingsFile);
        } catch (StorageException ex) {
            throw new BackupException("Backup validation failed: " + ex.getMessage(), ex);
        }

        Set<String> validBillIds = bills.stream()
                .map(WaterBillingCycle::billId)
                .collect(Collectors.toSet());

        Set<String> validElectricityBillIds = electricityBills.stream()
                .map(ElectricityBillingCycle::billId)
                .collect(Collectors.toSet());

        Set<String> validConsumerIds = consumers.stream()
                .map(Consumer::id)
                .collect(Collectors.toSet());

        for (UtilityAssignment assignment : assignments) {
            if (!validConsumerIds.contains(assignment.consumerId())) {
                throw new BackupException(
                        "Backup validation failed: assignment '" + assignment.id()
                                + "' references unknown consumer ID '" + assignment.consumerId() + "'."
                );
            }
        }

        for (WaterBillingCycle bill : bills) {
            for (HouseholdWaterStatement statement : bill.householdStatements()) {
                validateConsumerReference(
                        "water statement '" + statement.statementId() + "'",
                        statement.consumerId(),
                        validConsumerIds
                );
            }
            for (AdditionalChargeAllocation charge : bill.additionalCharges()) {
                for (String consumerId : charge.householdAllocations().keySet()) {
                    validateConsumerReference(
                            "water charge '" + charge.chargeId() + "'",
                            consumerId,
                            validConsumerIds
                    );
                }
            }
        }

        for (MeterReadingCorrection correction : corrections) {
            if (!validBillIds.contains(correction.billId())) {
                throw new BackupException(
                        "Backup validation failed: reading correction '" + correction.correctionId()
                                + "' references unknown bill ID '" + correction.billId() + "'."
                );
            }
            if (!correction.sourceBillId().isBlank() && !validBillIds.contains(correction.sourceBillId())) {
                throw new BackupException(
                        "Backup validation failed: reading correction '" + correction.correctionId()
                                + "' references unknown source bill ID '" + correction.sourceBillId() + "'."
                );
            }
            if (MeterReadingCorrectionInput.METER_SUBMETER.equals(correction.meterType())) {
                validateConsumerReference(
                        "reading correction '" + correction.correctionId() + "'",
                        correction.consumerId(),
                        validConsumerIds
                );
            }
        }

        for (ElectricityBillingCycle bill : electricityBills) {
            for (HouseholdElectricityStatement statement : bill.householdStatements()) {
                validateConsumerReference(
                        "electricity statement '" + statement.statementId() + "'",
                        statement.consumerId(),
                        validConsumerIds
                );
            }
            for (ElectricityChargeAllocation charge : bill.additionalCharges()) {
                for (String consumerId : charge.householdAllocations().keySet()) {
                    validateConsumerReference(
                            "electricity charge '" + charge.chargeId() + "'",
                            consumerId,
                            validConsumerIds
                    );
                }
            }
        }

        for (MeterReadingCorrection correction : electricityCorrections) {
            if (!validElectricityBillIds.contains(correction.billId())) {
                throw new BackupException(
                        "Backup validation failed: electricity reading correction '" + correction.correctionId()
                                + "' references unknown bill ID '" + correction.billId() + "'."
                );
            }
            if (!correction.sourceBillId().isBlank() && !validElectricityBillIds.contains(correction.sourceBillId())) {
                throw new BackupException(
                        "Backup validation failed: electricity reading correction '" + correction.correctionId()
                                + "' references unknown source bill ID '" + correction.sourceBillId() + "'."
                );
            }
            if (MeterReadingCorrectionInput.METER_SUBMETER.equals(correction.meterType())) {
                validateConsumerReference(
                        "electricity reading correction '" + correction.correctionId() + "'",
                        correction.consumerId(),
                        validConsumerIds
                );
            }
        }
    }

    private static void validateConsumerReference(
            String recordLabel,
            String consumerId,
            Set<String> validConsumerIds
    ) {
        if (consumerId == null || !CONSUMER_ID_PATTERN.matcher(consumerId).matches()) {
            throw new BackupException(
                    "Backup validation failed: " + recordLabel
                            + " has malformed consumer ID '" + consumerId + "'."
            );
        }
        if (!validConsumerIds.contains(consumerId)) {
            throw new BackupException(
                    "Backup validation failed: " + recordLabel
                            + " references unknown consumer ID '" + consumerId + "'."
            );
        }
    }

    /**
     * Restores data from {@code backupDir} after:
     * <ol>
     *   <li>Validating the selected backup contents thoroughly.</li>
     *   <li>Creating a safety backup of the current data directory.</li>
     *   <li>Staging and applying restored files with automatic rollback on failure.</li>
     * </ol>
     */
    public synchronized RestoreResult restoreBackup(Path backupDir) {
        validateBackup(backupDir);

        BackupRecord safetyBackup = createBackup();
        Path dataDir = storageConfig.getDataDirectory();
        Path stagingDir = dataDir.getParent() != null
                ? dataDir.getParent().resolve(TEMP_PREFIX + "restore-" + UUID.randomUUID())
                : dataDir.resolve(TEMP_PREFIX + "restore-" + UUID.randomUUID());

        try {
            Files.createDirectories(stagingDir);
            List<Path> backupFiles = listRegularFiles(backupDir).stream()
                    .filter(p -> !p.getFileName().toString().startsWith("."))
                    .toList();

            for (Path source : backupFiles) {
                Files.copy(source, stagingDir.resolve(source.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            }

            // Apply staged files and reload repositories; roll back from safetyBackup if either fails.
            Path liveSettingsFile = storageConfig.getSettingsFile();
            String settingsFileName = StorageConfig.SETTINGS_FILE_NAME;
            try {
                for (Path staged : listRegularFiles(stagingDir)) {
                    String name = staged.getFileName().toString();
                    Path destination = settingsFileName.equals(name)
                            ? liveSettingsFile
                            : dataDir.resolve(name);
                    moveFile(staged, destination);
                }
                afterRestoreHook.run();
            } catch (IOException | RuntimeException applyOrReloadEx) {
                rollbackFromSafetyBackup(safetyBackup.directory(), dataDir);
                throw new BackupException(
                        "Failed while applying restored files or reloading repositories. "
                                + "Original data was rolled back from safety backup: "
                                + safetyBackup.directory(),
                        applyOrReloadEx
                );
            }

            return new RestoreResult(backupDir, safetyBackup.directory(), backupFiles.size());
        } catch (IOException ex) {
            throw new BackupException("Failed to prepare restoration from " + backupDir, ex);
        } finally {
            deleteDirectoryQuietly(stagingDir);
        }
    }

    private void rollbackFromSafetyBackup(Path safetyBackupDir, Path dataDir) {
        Path liveSettingsFile = storageConfig.getSettingsFile();
        try {
            for (Path safetyFile : listRegularFiles(safetyBackupDir)) {
                String name = safetyFile.getFileName().toString();
                if (name.startsWith(".")) {
                    continue;
                }
                Path target = StorageConfig.SETTINGS_FILE_NAME.equals(name)
                        ? liveSettingsFile
                        : dataDir.resolve(name);
                Files.copy(safetyFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // Original failure is rethrown with safety backup path so the user can still recover manually.
        }
        try {
            afterRestoreHook.run();
        } catch (RuntimeException ignored) {
            // Best-effort in-memory refresh after rollback without masking the original restore exception.
        }
    }

    private static Path resolveUniqueBackupDir(Path dateFolder, String baseTimeName) {
        Path candidate = dateFolder.resolve(baseTimeName);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        int suffix = 1;
        while (true) {
            Path numbered = dateFolder.resolve(String.format("%s-%02d", baseTimeName, suffix));
            if (!Files.exists(numbered)) {
                return numbered;
            }
            suffix++;
        }
    }

    private static String buildDisplayLabel(LocalDateTime timestamp, String folderName) {
        String base = timestamp.format(DISPLAY_FORMAT);
        if (folderName.length() > 8) {
            return base + " (" + folderName.substring(9) + ")";
        }
        return base;
    }

    private static LocalDate tryParseDate(String folderName) {
        try {
            return LocalDate.parse(folderName, DATE_DIR_FORMAT);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static LocalTime tryParseTime(String folderName) {
        String timePart = folderName.length() >= 8 ? folderName.substring(0, 8) : folderName;
        try {
            return LocalTime.parse(timePart, TIME_DIR_FORMAT);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static List<Path> listRegularFiles(Path directory) {
        try (Stream<Path> stream = Files.list(directory)) {
            return stream.filter(Files::isRegularFile).toList();
        } catch (IOException ex) {
            throw new BackupException("Failed to list files in " + directory, ex);
        }
    }

    private static void moveDirectory(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target);
        }
    }

    private static void moveFile(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }
}
