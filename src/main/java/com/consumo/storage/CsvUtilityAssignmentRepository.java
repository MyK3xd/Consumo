package com.consumo.storage;

import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityAssignmentStatus;
import com.consumo.model.UtilityType;
import com.consumo.repository.UtilityAssignmentRepository;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CSV-backed implementation of {@link UtilityAssignmentRepository} storing records
 * in {@code consumer_utilities.csv}.
 */
public final class CsvUtilityAssignmentRepository implements UtilityAssignmentRepository {

    public static final List<String> HEADER = List.of(
            "assignment_id",
            "consumer_id",
            "utility_type",
            "status",
            "start_date",
            "end_date"
    );

    private static final Pattern ID_PATTERN = Pattern.compile("^U(\\d+)$");

    private final Path csvFile;
    private List<UtilityAssignment> cachedAssignments = List.of();
    private int highestIssuedSequence;

    public CsvUtilityAssignmentRepository(StorageConfig config) {
        this(Objects.requireNonNull(config, "StorageConfig must not be null.").getConsumerUtilitiesFile());
    }

    public CsvUtilityAssignmentRepository(Path csvFile) {
        this.csvFile = Objects.requireNonNull(csvFile, "Consumer utilities CSV path must not be null.");
        this.highestIssuedSequence = 0;
        reload();
    }

    /**
     * Reloads and validates the underlying CSV file, refreshing the in-memory cache
     * and updating the monotonic ID tracker. Called on startup and after backup restoration.
     */
    public synchronized void reload() {
        List<UtilityAssignment> loaded = loadAndValidateFile(csvFile);
        this.cachedAssignments = List.copyOf(loaded);
        this.highestIssuedSequence = Math.max(this.highestIssuedSequence, maxSequenceIn(loaded));
    }

    @Override
    public synchronized List<UtilityAssignment> findAll() {
        return cachedAssignments;
    }

    @Override
    public synchronized Optional<UtilityAssignment> findById(String assignmentId) {
        if (assignmentId == null || assignmentId.isBlank()) {
            return Optional.empty();
        }
        String normalizedId = assignmentId.trim();
        return cachedAssignments.stream()
                .filter(a -> a.id().equals(normalizedId))
                .findFirst();
    }

    @Override
    public synchronized List<UtilityAssignment> findByConsumerId(String consumerId) {
        if (consumerId == null || consumerId.isBlank()) {
            return List.of();
        }
        String normalizedId = consumerId.trim();
        return cachedAssignments.stream()
                .filter(a -> a.consumerId().equals(normalizedId))
                .toList();
    }

    @Override
    public synchronized List<UtilityAssignment> findActiveByConsumerId(String consumerId) {
        if (consumerId == null || consumerId.isBlank()) {
            return List.of();
        }
        String normalizedId = consumerId.trim();
        return cachedAssignments.stream()
                .filter(a -> a.consumerId().equals(normalizedId) && a.isActive())
                .toList();
    }

    @Override
    public synchronized Optional<UtilityAssignment> findActiveByConsumerAndType(
            String consumerId,
            UtilityType utilityType
    ) {
        if (consumerId == null || consumerId.isBlank() || utilityType == null) {
            return Optional.empty();
        }
        String normalizedId = consumerId.trim();
        return cachedAssignments.stream()
                .filter(a -> a.consumerId().equals(normalizedId)
                        && a.utilityType() == utilityType
                        && a.isActive())
                .findFirst();
    }

    @Override
    public synchronized boolean existsById(String assignmentId) {
        return findById(assignmentId).isPresent();
    }

    @Override
    public synchronized String nextId() {
        int fileMax = maxSequenceIn(cachedAssignments);
        int nextSequence = Math.max(highestIssuedSequence, fileMax) + 1;
        highestIssuedSequence = nextSequence;
        return formatId(nextSequence);
    }

    @Override
    public synchronized UtilityAssignment save(UtilityAssignment assignment) {
        Objects.requireNonNull(assignment, "UtilityAssignment must not be null.");
        int numericId = parseNumericId(assignment.id());

        Map<String, UtilityAssignment> byId = new LinkedHashMap<>();
        for (UtilityAssignment item : cachedAssignments) {
            byId.put(item.id(), item);
        }
        byId.put(assignment.id(), assignment);

        List<UtilityAssignment> updated = List.copyOf(byId.values());
        writeAll(updated);
        cachedAssignments = updated;
        highestIssuedSequence = Math.max(highestIssuedSequence, numericId);
        return assignment;
    }

    /**
     * Loads and validates all utility assignment records from the given CSV file.
     * Also used by {@link com.consumo.backup.BackupService} to validate backups before restoration.
     */
    public static List<UtilityAssignment> loadAndValidateFile(Path file) {
        List<List<String>> rows = CsvFileSupport.readAndValidateDataRows(file, HEADER);
        List<UtilityAssignment> assignments = new ArrayList<>(rows.size());
        Set<String> seenIds = new HashSet<>();

        for (int i = 0; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            int recordNumber = i + 2;

            String id = row.get(0).trim();
            String consumerId = row.get(1).trim();
            String utilityTypeRaw = row.get(2).trim();
            String statusRaw = row.get(3).trim();
            String startDateRaw = row.get(4).trim();
            String endDateRaw = row.get(5).trim();

            parseNumericId(id, file.getFileName().toString(), recordNumber);
            if (!seenIds.add(id)) {
                throw new StorageException(
                        "Duplicate assignment ID '" + id + "' found in " + file.getFileName()
                                + " at record " + recordNumber + "."
                );
            }
            if (consumerId.isEmpty()) {
                throw new StorageException(
                        "Missing consumer_id in " + file.getFileName() + " at record " + recordNumber + "."
                );
            }

            UtilityType utilityType;
            try {
                utilityType = UtilityType.valueOf(utilityTypeRaw);
            } catch (IllegalArgumentException ex) {
                throw new StorageException(
                        "Invalid utility_type '" + utilityTypeRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }

            UtilityAssignmentStatus status;
            try {
                status = UtilityAssignmentStatus.valueOf(statusRaw);
            } catch (IllegalArgumentException ex) {
                throw new StorageException(
                        "Invalid assignment status '" + statusRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }

            LocalDate startDate;
            try {
                startDate = LocalDate.parse(startDateRaw);
            } catch (DateTimeParseException ex) {
                throw new StorageException(
                        "Invalid start_date '" + startDateRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }

            LocalDate endDate = null;
            if (!endDateRaw.isEmpty()) {
                try {
                    endDate = LocalDate.parse(endDateRaw);
                } catch (DateTimeParseException ex) {
                    throw new StorageException(
                            "Invalid end_date '" + endDateRaw + "' in " + file.getFileName()
                                    + " at record " + recordNumber + ".",
                            ex
                    );
                }
            }

            try {
                assignments.add(new UtilityAssignment(id, consumerId, utilityType, status, startDate, endDate));
            } catch (IllegalArgumentException ex) {
                throw new StorageException(
                        "Invalid assignment record in " + file.getFileName()
                                + " at record " + recordNumber + ": " + ex.getMessage(),
                        ex
                );
            }
        }

        return assignments;
    }

    private void writeAll(List<UtilityAssignment> assignments) {
        List<List<String>> rows = new ArrayList<>(assignments.size());
        for (UtilityAssignment assignment : assignments) {
            rows.add(List.of(
                    assignment.id(),
                    assignment.consumerId(),
                    assignment.utilityType().name(),
                    assignment.status().name(),
                    assignment.startDate().toString(),
                    assignment.endDate() == null ? "" : assignment.endDate().toString()
            ));
        }
        String document = CsvCodec.formatDocument(HEADER, rows);
        CsvFileSupport.writeAtomically(csvFile, document);
    }

    private static int maxSequenceIn(List<UtilityAssignment> assignments) {
        int max = 0;
        for (UtilityAssignment assignment : assignments) {
            max = Math.max(max, parseNumericId(assignment.id()));
        }
        return max;
    }

    private static int parseNumericId(String id) {
        return parseNumericId(id, StorageConfig.CONSUMER_UTILITIES_FILE_NAME, -1);
    }

    private static int parseNumericId(String id, String fileName, int recordNumber) {
        Matcher matcher = ID_PATTERN.matcher(id);
        if (!matcher.matches()) {
            String location = recordNumber > 0 ? " in " + fileName + " at record " + recordNumber : "";
            throw new StorageException(
                    "Invalid assignment ID format '" + id + "'" + location + ". Expected format like U001."
            );
        }
        int number = Integer.parseInt(matcher.group(1));
        if (number <= 0) {
            throw new StorageException("Assignment ID numeric sequence must be positive: " + id);
        }
        return number;
    }

    private static String formatId(int sequence) {
        return String.format("U%03d", sequence);
    }
}
