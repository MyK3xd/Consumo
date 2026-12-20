package com.consumo.storage;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Configurable storage locations for Consumo's data and backup directories.
 *
 * <p>Default layout (outside the source repository, suitable for a portable app):
 * <pre>
 * &lt;consumo.home&gt;/
 * ├── data/
 * │   ├── consumers.csv
 * │   └── consumer_utilities.csv
 * └── backup-data/
 *     └── YYYY-MM-DD/
 *         └── HH-mm-ss/
 * </pre>
 *
 * <p>Locations may be overridden via JVM system properties ({@code consumo.home},
 * {@code consumo.data.dir}, {@code consumo.backup.dir}) or environment variables
 * ({@code CONSUMO_HOME}, {@code CONSUMO_DATA_DIR}, {@code CONSUMO_BACKUP_DIR}).</p>
 */
public final class StorageConfig {

    public static final String CONSUMERS_FILE_NAME = "consumers.csv";
    public static final String CONSUMER_UTILITIES_FILE_NAME = "consumer_utilities.csv";
    public static final String WATER_RATES_FILE_NAME = "water_rates.csv";
    public static final String WATER_BILLS_FILE_NAME = "water_bills.csv";
    public static final String WATER_BILL_STATEMENTS_FILE_NAME = "water_bill_statements.csv";
    public static final String WATER_BILL_CHARGES_FILE_NAME = "water_bill_charges.csv";
    public static final String WATER_BILL_PROVIDER_ITEMS_FILE_NAME = "water_bill_provider_items.csv";
    public static final String WATER_READING_CORRECTIONS_FILE_NAME = "water_reading_corrections.csv";
    public static final String ELECTRICITY_RATES_FILE_NAME = "electricity_rates.csv";
    public static final String ELECTRICITY_BILLS_FILE_NAME = "electricity_bills.csv";
    public static final String ELECTRICITY_BILL_STATEMENTS_FILE_NAME = "electricity_bill_statements.csv";
    public static final String ELECTRICITY_BILL_CHARGES_FILE_NAME = "electricity_bill_charges.csv";
    public static final String ELECTRICITY_BILL_PROVIDER_ITEMS_FILE_NAME = "electricity_bill_provider_items.csv";
    public static final String ELECTRICITY_READING_CORRECTIONS_FILE_NAME = "electricity_reading_corrections.csv";
    public static final String SETTINGS_FILE_NAME = "settings.properties";

    public static final String PROP_HOME = "consumo.home";
    public static final String PROP_DATA_DIR = "consumo.data.dir";
    public static final String PROP_BACKUP_DIR = "consumo.backup.dir";
    public static final String PROP_STATEMENTS_DIR = "consumo.statements.dir";

    public static final String ENV_HOME = "CONSUMO_HOME";
    public static final String ENV_DATA_DIR = "CONSUMO_DATA_DIR";
    public static final String ENV_BACKUP_DIR = "CONSUMO_BACKUP_DIR";
    public static final String ENV_STATEMENTS_DIR = "CONSUMO_STATEMENTS_DIR";

    private final Path dataDirectory;
    private final Path backupDirectory;

    private StorageConfig(Path dataDirectory, Path backupDirectory) {
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "Data directory must not be null.")
                .toAbsolutePath()
                .normalize();
        this.backupDirectory = Objects.requireNonNull(backupDirectory, "Backup directory must not be null.")
                .toAbsolutePath()
                .normalize();
    }

    public static StorageConfig of(Path dataDirectory, Path backupDirectory) {
        return new StorageConfig(dataDirectory, backupDirectory);
    }

    public static StorageConfig fromRoot(Path rootDirectory) {
        Objects.requireNonNull(rootDirectory, "Root directory must not be null.");
        Path normalizedRoot = rootDirectory.toAbsolutePath().normalize();
        return new StorageConfig(
                normalizedRoot.resolve("data"),
                normalizedRoot.resolve("backup-data")
        );
    }

    /**
     * Resolves storage paths from system properties, environment variables, or the
     * default user-home portable folder ({@code <user.home>/Consumo}).
     */
    public static StorageConfig resolveDefault() {
        String configuredHome = firstNonBlank(System.getProperty(PROP_HOME), System.getenv(ENV_HOME));
        Path baseRoot = configuredHome != null
                ? Path.of(configuredHome)
                : Path.of(System.getProperty("user.home"), "Consumo");

        String configuredData = firstNonBlank(System.getProperty(PROP_DATA_DIR), System.getenv(ENV_DATA_DIR));
        String configuredBackup = firstNonBlank(System.getProperty(PROP_BACKUP_DIR), System.getenv(ENV_BACKUP_DIR));

        Path dataDir = configuredData != null ? Path.of(configuredData) : baseRoot.resolve("data");
        Path backupDir = configuredBackup != null ? Path.of(configuredBackup) : baseRoot.resolve("backup-data");

        return new StorageConfig(dataDir, backupDir);
    }

    public Path getDataDirectory() {
        return dataDirectory;
    }

    public Path getBackupDirectory() {
        return backupDirectory;
    }

    public Path getConsumersFile() {
        return dataDirectory.resolve(CONSUMERS_FILE_NAME);
    }

    public Path getConsumerUtilitiesFile() {
        return dataDirectory.resolve(CONSUMER_UTILITIES_FILE_NAME);
    }

    public Path getWaterRatesFile() {
        return dataDirectory.resolve(WATER_RATES_FILE_NAME);
    }

    public Path getWaterBillsFile() {
        return dataDirectory.resolve(WATER_BILLS_FILE_NAME);
    }

    public Path getWaterBillStatementsFile() {
        return dataDirectory.resolve(WATER_BILL_STATEMENTS_FILE_NAME);
    }

    public Path getWaterBillChargesFile() {
        return dataDirectory.resolve(WATER_BILL_CHARGES_FILE_NAME);
    }

    public Path getWaterBillProviderItemsFile() {
        return dataDirectory.resolve(WATER_BILL_PROVIDER_ITEMS_FILE_NAME);
    }

    public Path getWaterReadingCorrectionsFile() {
        return dataDirectory.resolve(WATER_READING_CORRECTIONS_FILE_NAME);
    }

    public Path getElectricityRatesFile() {
        return dataDirectory.resolve(ELECTRICITY_RATES_FILE_NAME);
    }

    public Path getElectricityBillsFile() {
        return dataDirectory.resolve(ELECTRICITY_BILLS_FILE_NAME);
    }

    public Path getElectricityBillStatementsFile() {
        return dataDirectory.resolve(ELECTRICITY_BILL_STATEMENTS_FILE_NAME);
    }

    public Path getElectricityBillChargesFile() {
        return dataDirectory.resolve(ELECTRICITY_BILL_CHARGES_FILE_NAME);
    }

    public Path getElectricityBillProviderItemsFile() {
        return dataDirectory.resolve(ELECTRICITY_BILL_PROVIDER_ITEMS_FILE_NAME);
    }

    public Path getElectricityReadingCorrectionsFile() {
        return dataDirectory.resolve(ELECTRICITY_READING_CORRECTIONS_FILE_NAME);
    }

    public Path getSettingsFile() {
        Path parent = dataDirectory.getParent();
        return parent != null ? parent.resolve(SETTINGS_FILE_NAME) : dataDirectory.resolve(SETTINGS_FILE_NAME);
    }

    /**
     * Resolves the default ready-to-print PDF statements directory
     * ({@code %USERPROFILE%\Documents\Consumo\Statements} on Windows).
     */
    public static Path defaultPdfStatementsDirectory() {
        String configured = firstNonBlank(System.getProperty(PROP_STATEMENTS_DIR), System.getenv(ENV_STATEMENTS_DIR));
        Path path = configured != null
                ? Path.of(configured)
                : Path.of(System.getProperty("user.home"), "Documents", "Consumo", "Statements");
        return path.toAbsolutePath().normalize();
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback.trim();
        }
        return null;
    }
}
