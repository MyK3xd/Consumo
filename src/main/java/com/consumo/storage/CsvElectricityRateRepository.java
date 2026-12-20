package com.consumo.storage;

import com.consumo.model.ElectricityRateEntry;
import com.consumo.repository.ElectricityRateRepository;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CSV-backed implementation of {@link ElectricityRateRepository} storing rate history in
 * {@code electricity_rates.csv}. Seeds the initial agreed electricity rate (₱15.77/kWh).
 */
public final class CsvElectricityRateRepository implements ElectricityRateRepository {

    public static final List<String> HEADER = List.of(
            "rate_id",
            "rate_per_kwh",
            "effective_date",
            "notes"
    );

    private static final Pattern ID_PATTERN = Pattern.compile("^ER(\\d+)$");

    private final Path csvFile;
    private List<ElectricityRateEntry> cachedRates = List.of();
    private int highestIssuedSequence;

    public CsvElectricityRateRepository(StorageConfig config) {
        this(Objects.requireNonNull(config, "StorageConfig must not be null.").getElectricityRatesFile());
    }

    public CsvElectricityRateRepository(Path csvFile) {
        this.csvFile = Objects.requireNonNull(csvFile, "Electricity rates CSV path must not be null.");
        this.highestIssuedSequence = 0;
        reload();
    }

    public synchronized void reload() {
        List<ElectricityRateEntry> loaded = loadAndValidateFile(csvFile);
        this.cachedRates = List.copyOf(loaded);
        this.highestIssuedSequence = Math.max(this.highestIssuedSequence, maxSequenceIn(loaded));
    }

    @Override
    public synchronized List<ElectricityRateEntry> findAll() {
        return cachedRates;
    }

    @Override
    public synchronized ElectricityRateEntry getCurrentDefaultRate() {
        if (cachedRates.isEmpty()) {
            ElectricityRateEntry initial = new ElectricityRateEntry(
                    nextId(),
                    ElectricityRateEntry.INITIAL_DEFAULT_RATE,
                    LocalDate.now(),
                    "Initial agreed electricity rate"
            );
            return save(initial);
        }
        return cachedRates.get(cachedRates.size() - 1);
    }

    @Override
    public synchronized String nextId() {
        int fileMax = maxSequenceIn(cachedRates);
        int nextSequence = Math.max(highestIssuedSequence, fileMax) + 1;
        highestIssuedSequence = nextSequence;
        return String.format("ER%03d", nextSequence);
    }

    @Override
    public synchronized ElectricityRateEntry save(ElectricityRateEntry entry) {
        Objects.requireNonNull(entry, "ElectricityRateEntry must not be null.");
        int numericId = parseNumericId(entry.id(), StorageConfig.ELECTRICITY_RATES_FILE_NAME, -1);

        List<ElectricityRateEntry> existing = new ArrayList<>(cachedRates);
        boolean replaced = false;
        for (int i = 0; i < existing.size(); i++) {
            if (existing.get(i).id().equals(entry.id())) {
                existing.set(i, entry);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            existing.add(entry);
        }

        List<ElectricityRateEntry> updated = List.copyOf(existing);
        writeAll(updated);
        cachedRates = updated;
        highestIssuedSequence = Math.max(highestIssuedSequence, numericId);
        return entry;
    }

    public static List<ElectricityRateEntry> loadAndValidateFile(Path file) {
        List<List<String>> rows = CsvFileSupport.readAndValidateDataRows(file, HEADER);
        List<ElectricityRateEntry> entries = new ArrayList<>(rows.size());
        Set<String> seenIds = new HashSet<>();

        for (int i = 0; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            int recordNumber = i + 2;

            String id = row.get(0).trim();
            String rateRaw = row.get(1).trim();
            String dateRaw = row.get(2).trim();
            String notes = row.get(3).trim();

            parseNumericId(id, file.getFileName().toString(), recordNumber);
            if (!seenIds.add(id)) {
                throw new StorageException(
                        "Duplicate electricity rate ID '" + id + "' found in " + file.getFileName()
                                + " at record " + recordNumber + "."
                );
            }

            BigDecimal rate;
            try {
                rate = new BigDecimal(rateRaw);
            } catch (NumberFormatException ex) {
                throw new StorageException(
                        "Invalid electricity rate '" + rateRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }
            if (rate.compareTo(BigDecimal.ZERO) <= 0) {
                throw new StorageException(
                        "Electricity rate must be positive in " + file.getFileName()
                                + " at record " + recordNumber + "."
                );
            }

            LocalDate effectiveDate;
            try {
                effectiveDate = LocalDate.parse(dateRaw);
            } catch (DateTimeParseException ex) {
                throw new StorageException(
                        "Invalid effective_date '" + dateRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }

            entries.add(new ElectricityRateEntry(id, rate, effectiveDate, notes));
        }
        return entries;
    }

    private void writeAll(List<ElectricityRateEntry> entries) {
        List<List<String>> rows = new ArrayList<>(entries.size());
        for (ElectricityRateEntry entry : entries) {
            rows.add(List.of(
                    entry.id(),
                    entry.ratePerKwh().toPlainString(),
                    entry.effectiveDate().toString(),
                    entry.notes()
            ));
        }
        CsvFileSupport.writeAtomically(csvFile, CsvCodec.formatDocument(HEADER, rows));
    }

    private static int maxSequenceIn(List<ElectricityRateEntry> entries) {
        int max = 0;
        for (ElectricityRateEntry entry : entries) {
            max = Math.max(max, parseNumericId(entry.id(), StorageConfig.ELECTRICITY_RATES_FILE_NAME, -1));
        }
        return max;
    }

    private static int parseNumericId(String id, String fileName, int recordNumber) {
        Matcher matcher = ID_PATTERN.matcher(id);
        if (!matcher.matches()) {
            String location = recordNumber > 0 ? " in " + fileName + " at record " + recordNumber : "";
            throw new StorageException(
                    "Invalid electricity rate ID format '" + id + "'" + location + ". Expected format like ER001."
            );
        }
        int number = Integer.parseInt(matcher.group(1));
        if (number <= 0) {
            throw new StorageException("Electricity rate ID numeric sequence must be positive: " + id);
        }
        return number;
    }
}
