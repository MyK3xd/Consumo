package com.consumo.storage;

import com.consumo.model.WaterRateEntry;
import com.consumo.repository.WaterRateRepository;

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
 * CSV-backed implementation of {@link WaterRateRepository} storing rate history in {@code water_rates.csv}.
 */
public final class CsvWaterRateRepository implements WaterRateRepository {

    public static final List<String> HEADER = List.of(
            "rate_id",
            "rate_per_cubic_meter",
            "effective_date",
            "notes"
    );

    private static final Pattern ID_PATTERN = Pattern.compile("^WR(\\d+)$");

    private final Path csvFile;
    private List<WaterRateEntry> cachedRates = List.of();
    private int highestIssuedSequence;

    public CsvWaterRateRepository(StorageConfig config) {
        this(Objects.requireNonNull(config, "StorageConfig must not be null.").getWaterRatesFile());
    }

    public CsvWaterRateRepository(Path csvFile) {
        this.csvFile = Objects.requireNonNull(csvFile, "Water rates CSV path must not be null.");
        this.highestIssuedSequence = 0;
        reload();
    }

    public synchronized void reload() {
        List<WaterRateEntry> loaded = loadAndValidateFile(csvFile);
        this.cachedRates = List.copyOf(loaded);
        this.highestIssuedSequence = Math.max(this.highestIssuedSequence, maxSequenceIn(loaded));
    }

    @Override
    public synchronized List<WaterRateEntry> findAll() {
        return cachedRates;
    }

    @Override
    public synchronized WaterRateEntry getCurrentDefaultRate() {
        if (cachedRates.isEmpty()) {
            WaterRateEntry initial = new WaterRateEntry(
                    nextId(),
                    WaterRateEntry.INITIAL_DEFAULT_RATE,
                    LocalDate.now(),
                    "Initial default water rate"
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
        return String.format("WR%03d", nextSequence);
    }

    @Override
    public synchronized WaterRateEntry save(WaterRateEntry entry) {
        Objects.requireNonNull(entry, "WaterRateEntry must not be null.");
        int numericId = parseNumericId(entry.id(), StorageConfig.WATER_RATES_FILE_NAME, -1);

        List<WaterRateEntry> existing = new ArrayList<>(cachedRates);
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

        List<WaterRateEntry> updated = List.copyOf(existing);
        writeAll(updated);
        cachedRates = updated;
        highestIssuedSequence = Math.max(highestIssuedSequence, numericId);
        return entry;
    }

    public static List<WaterRateEntry> loadAndValidateFile(Path file) {
        List<List<String>> rows = CsvFileSupport.readAndValidateDataRows(file, HEADER);
        List<WaterRateEntry> entries = new ArrayList<>(rows.size());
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
                        "Duplicate water rate ID '" + id + "' found in " + file.getFileName()
                                + " at record " + recordNumber + "."
                );
            }

            BigDecimal rate;
            try {
                rate = new BigDecimal(rateRaw);
            } catch (NumberFormatException ex) {
                throw new StorageException(
                        "Invalid water rate '" + rateRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }
            if (rate.compareTo(BigDecimal.ZERO) <= 0) {
                throw new StorageException(
                        "Water rate must be positive in " + file.getFileName() + " at record " + recordNumber + "."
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

            entries.add(new WaterRateEntry(id, rate, effectiveDate, notes));
        }
        return entries;
    }

    private void writeAll(List<WaterRateEntry> entries) {
        List<List<String>> rows = new ArrayList<>(entries.size());
        for (WaterRateEntry entry : entries) {
            rows.add(List.of(
                    entry.id(),
                    entry.ratePerCubicMeter().toPlainString(),
                    entry.effectiveDate().toString(),
                    entry.notes()
            ));
        }
        CsvFileSupport.writeAtomically(csvFile, CsvCodec.formatDocument(HEADER, rows));
    }

    private static int maxSequenceIn(List<WaterRateEntry> entries) {
        int max = 0;
        for (WaterRateEntry entry : entries) {
            max = Math.max(max, parseNumericId(entry.id(), StorageConfig.WATER_RATES_FILE_NAME, -1));
        }
        return max;
    }

    private static int parseNumericId(String id, String fileName, int recordNumber) {
        Matcher matcher = ID_PATTERN.matcher(id);
        if (!matcher.matches()) {
            String location = recordNumber > 0 ? " in " + fileName + " at record " + recordNumber : "";
            throw new StorageException(
                    "Invalid water rate ID format '" + id + "'" + location + ". Expected format like WR001."
            );
        }
        int number = Integer.parseInt(matcher.group(1));
        if (number <= 0) {
            throw new StorageException("Water rate ID numeric sequence must be positive: " + id);
        }
        return number;
    }
}
