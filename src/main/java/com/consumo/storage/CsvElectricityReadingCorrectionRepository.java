package com.consumo.storage;

import com.consumo.model.MeterReadingCorrection;
import com.consumo.repository.ElectricityReadingCorrectionRepository;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CSV-backed implementation of {@link ElectricityReadingCorrectionRepository} storing manual
 * previous-reading correction audit entries in {@code electricity_reading_corrections.csv}.
 */
public final class CsvElectricityReadingCorrectionRepository implements ElectricityReadingCorrectionRepository {

    public static final List<String> HEADER = List.of(
            "correction_id",
            "bill_id",
            "source_bill_id",
            "meter_type",
            "consumer_id",
            "meter_label",
            "original_auto_filled_reading",
            "corrected_previous_reading",
            "reason",
            "recorded_date"
    );

    private static final Pattern ID_PATTERN = Pattern.compile("^ERC(\\d+)$");

    private final Path csvFile;
    private final BiConsumer<Path, String> fileWriter;
    private List<MeterReadingCorrection> cachedCorrections = List.of();
    private int highestIssuedSequence;

    public CsvElectricityReadingCorrectionRepository(StorageConfig config) {
        this(Objects.requireNonNull(config, "StorageConfig must not be null.").getElectricityReadingCorrectionsFile());
    }

    public CsvElectricityReadingCorrectionRepository(Path csvFile) {
        this(csvFile, CsvFileSupport::writeAtomically);
    }

    CsvElectricityReadingCorrectionRepository(Path csvFile, BiConsumer<Path, String> fileWriter) {
        this.csvFile = Objects.requireNonNull(csvFile, "Electricity reading corrections CSV path must not be null.");
        this.fileWriter = Objects.requireNonNull(fileWriter, "File writer must not be null.");
        this.highestIssuedSequence = 0;
        reload();
    }

    public synchronized void reload() {
        List<MeterReadingCorrection> loaded = loadAndValidateFile(csvFile);
        this.cachedCorrections = List.copyOf(loaded);
        this.highestIssuedSequence = Math.max(this.highestIssuedSequence, maxSequenceIn(loaded));
    }

    @Override
    public synchronized List<MeterReadingCorrection> findAll() {
        return cachedCorrections;
    }

    @Override
    public synchronized List<MeterReadingCorrection> findByBillId(String billId) {
        if (billId == null || billId.isBlank()) {
            return List.of();
        }
        String normalized = billId.trim();
        return cachedCorrections.stream()
                .filter(c -> c.billId().equals(normalized))
                .toList();
    }

    @Override
    public synchronized String nextId() {
        int fileMax = maxSequenceIn(cachedCorrections);
        int nextSeq = Math.max(highestIssuedSequence, fileMax) + 1;
        highestIssuedSequence = nextSeq;
        return String.format("ERC%03d", nextSeq);
    }

    @Override
    public synchronized List<MeterReadingCorrection> saveAll(List<MeterReadingCorrection> corrections) {
        Objects.requireNonNull(corrections, "Corrections list must not be null.");
        if (corrections.isEmpty()) {
            return List.of();
        }

        Map<String, MeterReadingCorrection> byId = new LinkedHashMap<>();
        for (MeterReadingCorrection item : cachedCorrections) {
            byId.put(item.correctionId(), item);
        }

        int maxSeq = highestIssuedSequence;
        for (MeterReadingCorrection entry : corrections) {
            Objects.requireNonNull(entry, "MeterReadingCorrection entry must not be null.");
            int seq = parseNumericId(entry.correctionId(), StorageConfig.ELECTRICITY_READING_CORRECTIONS_FILE_NAME, -1);
            if (byId.containsKey(entry.correctionId())) {
                throw new StorageException(
                        "Electricity reading correction '" + entry.correctionId() + "' already exists and is immutable."
                );
            }
            byId.put(entry.correctionId(), entry);
            maxSeq = Math.max(maxSeq, seq);
        }

        List<MeterReadingCorrection> updated = List.copyOf(byId.values());
        writeAll(updated);
        cachedCorrections = updated;
        highestIssuedSequence = maxSeq;
        return List.copyOf(corrections);
    }

    public static List<MeterReadingCorrection> loadAndValidateFile(Path file) {
        List<List<String>> rows = CsvFileSupport.readAndValidateDataRows(file, HEADER);
        List<MeterReadingCorrection> list = new ArrayList<>(rows.size());
        Set<String> seenIds = new HashSet<>();
        String fileName = file.getFileName().toString();

        for (int i = 0; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            int rec = i + 2;

            String id = row.get(0).trim();
            parseNumericId(id, fileName, rec);
            if (!seenIds.add(id)) {
                throw new StorageException("Duplicate correction_id '" + id + "' in " + fileName + " at record " + rec + ".");
            }

            String billId = row.get(1).trim();
            String sourceBillId = row.get(2).trim();
            String meterType = row.get(3).trim();
            String consumerId = row.get(4).trim();
            String meterLabel = row.get(5).trim();
            BigDecimal original = parseDecimal(row.get(6), "original_auto_filled_reading", fileName, rec);
            BigDecimal corrected = parseDecimal(row.get(7), "corrected_previous_reading", fileName, rec);
            String reason = row.get(8).trim();
            LocalDate recordedDate = parseDate(row.get(9), "recorded_date", fileName, rec);

            try {
                list.add(new MeterReadingCorrection(
                        id, billId, sourceBillId, meterType, consumerId, meterLabel,
                        original, corrected, reason, recordedDate
                ));
            } catch (IllegalArgumentException ex) {
                throw new StorageException(
                        "Invalid electricity reading correction record in " + fileName + " at record " + rec + ": " + ex.getMessage(),
                        ex
                );
            }
        }
        return list;
    }

    private void writeAll(List<MeterReadingCorrection> corrections) {
        List<List<String>> rows = new ArrayList<>(corrections.size());
        for (MeterReadingCorrection c : corrections) {
            rows.add(List.of(
                    c.correctionId(),
                    c.billId(),
                    c.sourceBillId(),
                    c.meterType(),
                    c.consumerId(),
                    c.meterLabel(),
                    c.originalAutoFilledReading().toPlainString(),
                    c.correctedPreviousReading().toPlainString(),
                    c.reason(),
                    c.recordedDate().toString()
            ));
        }
        fileWriter.accept(csvFile, CsvCodec.formatDocument(HEADER, rows));
    }

    private static int maxSequenceIn(List<MeterReadingCorrection> list) {
        int max = 0;
        for (MeterReadingCorrection c : list) {
            max = Math.max(max, parseNumericId(c.correctionId(), StorageConfig.ELECTRICITY_READING_CORRECTIONS_FILE_NAME, -1));
        }
        return max;
    }

    private static int parseNumericId(String id, String fileName, int rec) {
        Matcher m = ID_PATTERN.matcher(id);
        if (!m.matches()) {
            String loc = rec > 0 ? " in " + fileName + " at record " + rec : "";
            throw new StorageException("Invalid electricity correction ID format '" + id + "'" + loc + ". Expected format like ERC001.");
        }
        int num = Integer.parseInt(m.group(1));
        if (num <= 0) {
            throw new StorageException("Electricity correction ID numeric sequence must be positive: " + id);
        }
        return num;
    }

    private static BigDecimal parseDecimal(String raw, String field, String fileName, int rec) {
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new StorageException("Invalid " + field + " '" + raw + "' in " + fileName + " at record " + rec + ".", ex);
        }
    }

    private static LocalDate parseDate(String raw, String field, String fileName, int rec) {
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new StorageException("Invalid " + field + " '" + raw + "' in " + fileName + " at record " + rec + ".", ex);
        }
    }
}
