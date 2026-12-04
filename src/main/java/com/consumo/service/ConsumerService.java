package com.consumo.service;

import com.consumo.model.Consumer;
import com.consumo.model.ConsumerStatus;
import com.consumo.repository.ConsumerRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Business operations and validation rules for household {@link Consumer} entities.
 */
public final class ConsumerService {

    private final ConsumerRepository consumerRepository;

    public ConsumerService(ConsumerRepository consumerRepository) {
        this.consumerRepository = Objects.requireNonNull(consumerRepository, "ConsumerRepository must not be null.");
    }

    public Consumer createConsumer(String name, String phoneNumber, String emailAddress) {
        return createConsumer(name, phoneNumber, emailAddress, LocalDate.now());
    }

    public Consumer createConsumer(
            String name,
            String phoneNumber,
            String emailAddress,
            LocalDate createdDate
    ) {
        String normalizedName = requireValidName(name);
        String normalizedPhone = normalizeOptional(phoneNumber);
        String normalizedEmail = validateOptionalEmail(emailAddress);
        if (createdDate == null) {
            throw new ValidationException("Consumer creation date is required.");
        }

        String id = consumerRepository.nextId();
        Consumer consumer = new Consumer(
                id,
                normalizedName,
                normalizedPhone,
                normalizedEmail,
                ConsumerStatus.ACTIVE,
                createdDate
        );
        return consumerRepository.save(consumer);
    }

    public Consumer updateConsumerDetails(
            String consumerId,
            String name,
            String phoneNumber,
            String emailAddress
    ) {
        Consumer existing = requireExistingConsumer(consumerId);
        String normalizedName = requireValidName(name);
        String normalizedPhone = normalizeOptional(phoneNumber);
        String normalizedEmail = validateOptionalEmail(emailAddress);

        Consumer updated = existing.withDetails(normalizedName, normalizedPhone, normalizedEmail);
        return consumerRepository.save(updated);
    }

    /**
     * Archives a consumer without deleting their record or their historical utility assignments.
     */
    public Consumer archiveConsumer(String consumerId) {
        Consumer existing = requireExistingConsumer(consumerId);
        if (existing.isArchived()) {
            return existing;
        }
        return consumerRepository.save(existing.withStatus(ConsumerStatus.ARCHIVED));
    }

    /**
     * Restores an archived consumer back to ACTIVE status while preserving original ID and creation date.
     */
    public Consumer reactivateConsumer(String consumerId) {
        Consumer existing = requireExistingConsumer(consumerId);
        if (existing.isActive()) {
            return existing;
        }
        return consumerRepository.save(existing.withStatus(ConsumerStatus.ACTIVE));
    }

    public Optional<Consumer> getConsumer(String consumerId) {
        return consumerRepository.findById(consumerId);
    }

    public List<Consumer> getAllConsumers() {
        return consumerRepository.findAll();
    }

    public List<Consumer> getActiveConsumers() {
        return consumerRepository.findByStatus(ConsumerStatus.ACTIVE);
    }

    public List<Consumer> getArchivedConsumers() {
        return consumerRepository.findByStatus(ConsumerStatus.ARCHIVED);
    }

    private Consumer requireExistingConsumer(String consumerId) {
        if (consumerId == null || consumerId.isBlank()) {
            throw new ValidationException("Consumer ID is required.");
        }
        return consumerRepository.findById(consumerId.trim())
                .orElseThrow(() -> new ValidationException("Consumer not found: " + consumerId.trim()));
    }

    private static String requireValidName(String name) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("Consumer name is required.");
        }
        return name.trim();
    }

    private static String normalizeOptional(String value) {
        return value == null ? "" : value.trim();
    }

    private static String validateOptionalEmail(String emailAddress) {
        String normalized = normalizeOptional(emailAddress);
        if (normalized.isEmpty()) {
            return "";
        }
        int atIndex = normalized.indexOf('@');
        if (atIndex <= 0 || atIndex == normalized.length() - 1 || normalized.contains(" ")) {
            throw new ValidationException("Email address format is invalid: " + normalized);
        }
        return normalized;
    }
}
