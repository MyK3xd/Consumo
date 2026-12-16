package com.consumo.storage;

import com.consumo.model.Consumer;
import com.consumo.model.ConsumerStatus;
import com.consumo.repository.ConsumerRepository;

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
 * CSV-backed implementation of {@link ConsumerRepository} storing records in {@code consumers.csv}.
 */
public final class CsvConsumerRepository implements ConsumerRepository {

    public static final List<String> HEADER = List.of(
            "consumer_id",
            "name",
            "phone_number",
            "email_address",
            "status",
            "created_date"
    );

    private static final Pattern ID_PATTERN = Pattern.compile("^C(\\d+)$");

    private final Path csvFile;
    private List<Consumer> cachedConsumers = List.of();
    private int highestIssuedSequence;

    public CsvConsumerRepository(StorageConfig config) {
        this(Objects.requireNonNull(config, "StorageConfig must not be null.").getConsumersFile());
    }

    public CsvConsumerRepository(Path csvFile) {
        this.csvFile = Objects.requireNonNull(csvFile, "Consumers CSV path must not be null.");
        this.highestIssuedSequence = 0;
        reload();
    }

    /**
     * Reloads and validates the underlying CSV file, refreshing the in-memory cache
     * and updating the monotonic ID tracker. Called on startup and after backup restoration.
     */
    public synchronized void reload() {
        List<Consumer> loaded = loadAndValidateFile(csvFile);
        this.cachedConsumers = List.copyOf(loaded);
        this.highestIssuedSequence = Math.max(this.highestIssuedSequence, maxSequenceIn(loaded));
    }

    @Override
    public synchronized List<Consumer> findAll() {
        return cachedConsumers;
    }

    @Override
    public synchronized Optional<Consumer> findById(String consumerId) {
        if (consumerId == null || consumerId.isBlank()) {
            return Optional.empty();
        }
        String normalizedId = consumerId.trim();
        return cachedConsumers.stream()
                .filter(c -> c.id().equals(normalizedId))
                .findFirst();
    }

    @Override
    public synchronized List<Consumer> findByStatus(ConsumerStatus status) {
        Objects.requireNonNull(status, "Consumer status must not be null.");
        return cachedConsumers.stream()
                .filter(c -> c.status() == status)
                .toList();
    }

    @Override
    public synchronized boolean existsById(String consumerId) {
        return findById(consumerId).isPresent();
    }

    @Override
    public synchronized String nextId() {
        int fileMax = maxSequenceIn(cachedConsumers);
        int nextSequence = Math.max(highestIssuedSequence, fileMax) + 1;
        highestIssuedSequence = nextSequence;
        return formatId(nextSequence);
    }

    @Override
    public synchronized Consumer save(Consumer consumer) {
        Objects.requireNonNull(consumer, "Consumer must not be null.");
        int numericId = parseNumericId(consumer.id());

        Map<String, Consumer> byId = new LinkedHashMap<>();
        for (Consumer item : cachedConsumers) {
            byId.put(item.id(), item);
        }
        byId.put(consumer.id(), consumer);

        List<Consumer> updated = List.copyOf(byId.values());
        writeAll(updated);
        cachedConsumers = updated;
        highestIssuedSequence = Math.max(highestIssuedSequence, numericId);
        return consumer;
    }

    /**
     * Loads and validates all consumer records from the given CSV file.
     * Also used by {@link com.consumo.backup.BackupService} to validate backups before restoration.
     */
    public static List<Consumer> loadAndValidateFile(Path file) {
        List<List<String>> rows = CsvFileSupport.readAndValidateDataRows(file, HEADER);
        List<Consumer> consumers = new ArrayList<>(rows.size());
        Set<String> seenIds = new HashSet<>();

        for (int i = 0; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            int recordNumber = i + 2;

            String id = row.get(0).trim();
            String name = row.get(1).trim();
            String phone = row.get(2).trim();
            String email = row.get(3).trim();
            String statusRaw = row.get(4).trim();
            String createdDateRaw = row.get(5).trim();

            parseNumericId(id, file.getFileName().toString(), recordNumber);
            if (!seenIds.add(id)) {
                throw new StorageException(
                        "Duplicate consumer ID '" + id + "' found in " + file.getFileName()
                                + " at record " + recordNumber + "."
                );
            }
            if (name.isEmpty()) {
                throw new StorageException(
                        "Missing required consumer name in " + file.getFileName()
                                + " at record " + recordNumber + "."
                );
            }

            ConsumerStatus status;
            try {
                status = ConsumerStatus.valueOf(statusRaw);
            } catch (IllegalArgumentException ex) {
                throw new StorageException(
                        "Invalid consumer status '" + statusRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }

            LocalDate createdDate;
            try {
                createdDate = LocalDate.parse(createdDateRaw);
            } catch (DateTimeParseException ex) {
                throw new StorageException(
                        "Invalid created_date '" + createdDateRaw + "' in " + file.getFileName()
                                + " at record " + recordNumber + ".",
                        ex
                );
            }

            consumers.add(new Consumer(id, name, phone, email, status, createdDate));
        }

        return consumers;
    }

    private void writeAll(List<Consumer> consumers) {
        List<List<String>> rows = new ArrayList<>(consumers.size());
        for (Consumer consumer : consumers) {
            rows.add(List.of(
                    consumer.id(),
                    consumer.name(),
                    consumer.phoneNumber(),
                    consumer.emailAddress(),
                    consumer.status().name(),
                    consumer.createdDate().toString()
            ));
        }
        String document = CsvCodec.formatDocument(HEADER, rows);
        CsvFileSupport.writeAtomically(csvFile, document);
    }

    private static int maxSequenceIn(List<Consumer> consumers) {
        int max = 0;
        for (Consumer consumer : consumers) {
            max = Math.max(max, parseNumericId(consumer.id()));
        }
        return max;
    }

    private static int parseNumericId(String id) {
        return parseNumericId(id, StorageConfig.CONSUMERS_FILE_NAME, -1);
    }

    private static int parseNumericId(String id, String fileName, int recordNumber) {
        Matcher matcher = ID_PATTERN.matcher(id);
        if (!matcher.matches()) {
            String location = recordNumber > 0 ? " in " + fileName + " at record " + recordNumber : "";
            throw new StorageException(
                    "Invalid consumer ID format '" + id + "'" + location + ". Expected format like C001."
            );
        }
        int number = Integer.parseInt(matcher.group(1));
        if (number <= 0) {
            throw new StorageException("Consumer ID numeric sequence must be positive: " + id);
        }
        return number;
    }

    private static String formatId(int sequence) {
        return String.format("C%03d", sequence);
    }
}
