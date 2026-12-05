package com.consumo.service;

import com.consumo.model.Consumer;
import com.consumo.model.ConsumerStatus;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityType;
import com.consumo.repository.ConsumerRepository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Business operations and validation rules for household {@link Consumer} entities.
 */
public final class ConsumerService {

    private final ConsumerRepository consumerRepository;
    private final UtilityAssignmentService utilityAssignmentService;

    public ConsumerService(ConsumerRepository consumerRepository) {
        this(consumerRepository, null);
    }

    public ConsumerService(
            ConsumerRepository consumerRepository,
            UtilityAssignmentService utilityAssignmentService
    ) {
        this.consumerRepository = Objects.requireNonNull(consumerRepository, "ConsumerRepository must not be null.");
        this.utilityAssignmentService = utilityAssignmentService;
    }

    /**
     * Registers a new household consumer together with at least one initial utility assignment.
     * Validates all inputs up front and compensates if an unexpected persistence failure occurs
     * while creating utility assignments, preventing a partially registered active household.
     */
    public Consumer registerConsumer(
            String name,
            String phoneNumber,
            String emailAddress,
            Collection<UtilityType> utilities
    ) {
        return registerConsumer(name, phoneNumber, emailAddress, utilities, LocalDate.now());
    }

    public Consumer registerConsumer(
            String name,
            String phoneNumber,
            String emailAddress,
            Collection<UtilityType> utilities,
            LocalDate registrationDate
    ) {
        if (utilityAssignmentService == null) {
            throw new IllegalStateException("UtilityAssignmentService is required to register a consumer with utilities.");
        }

        String normalizedName = requireValidName(name);
        String normalizedPhone = normalizeOptional(phoneNumber);
        String normalizedEmail = validateOptionalEmail(emailAddress);
        if (registrationDate == null) {
            throw new ValidationException("Registration date is required.");
        }
        Set<UtilityType> validatedUtilities = validateInitialUtilities(utilities);

        Consumer savedConsumer = createConsumer(normalizedName, normalizedPhone, normalizedEmail, registrationDate);
        List<UtilityAssignment> createdAssignments = new ArrayList<>();
        try {
            for (UtilityType utilityType : validatedUtilities) {
                UtilityAssignment assignment = utilityAssignmentService.assignUtility(
                        savedConsumer.id(),
                        utilityType,
                        registrationDate
                );
                createdAssignments.add(assignment);
            }
            return savedConsumer;
        } catch (RuntimeException ex) {
            // Compensation: deactivate any partial assignments and archive the consumer so
            // no partially registered ACTIVE household remains in storage.
            for (UtilityAssignment created : createdAssignments) {
                try {
                    if (created.isActive()) {
                        utilityAssignmentService.deactivateUtility(created.id(), registrationDate);
                    }
                } catch (RuntimeException ignored) {
                    // Best-effort compensation
                }
            }
            try {
                consumerRepository.save(savedConsumer.withStatus(ConsumerStatus.ARCHIVED));
            } catch (RuntimeException ignored) {
                // Best-effort compensation
            }
            throw ex;
        }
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
     * Archives a consumer without deleting their record, automatically deactivating all
     * currently active utility assignments and preserving their assignment history.
     */
    public Consumer archiveConsumer(String consumerId) {
        return archiveConsumer(consumerId, LocalDate.now());
    }

    public Consumer archiveConsumer(String consumerId, LocalDate archiveDate) {
        if (archiveDate == null) {
            throw new ValidationException("Archive date is required.");
        }
        Consumer existing = requireExistingConsumer(consumerId);
        if (existing.isArchived()) {
            return existing;
        }

        if (utilityAssignmentService != null) {
            List<UtilityAssignment> activeAssignments =
                    utilityAssignmentService.getActiveAssignmentsForConsumer(existing.id());
            for (UtilityAssignment assignment : activeAssignments) {
                LocalDate effectiveEndDate = archiveDate.isBefore(assignment.startDate())
                        ? assignment.startDate()
                        : archiveDate;
                utilityAssignmentService.deactivateUtility(assignment.id(), effectiveEndDate);
            }
        }

        return consumerRepository.save(existing.withStatus(ConsumerStatus.ARCHIVED));
    }

    /**
     * Restores an archived consumer back to ACTIVE status while preserving original ID and creation date.
     * Does NOT automatically reactivate or create any utility assignments.
     */
    public Consumer restoreConsumer(String consumerId) {
        return reactivateConsumer(consumerId);
    }

    /**
     * Restores an archived consumer back to ACTIVE status while preserving original ID and creation date.
     * Does NOT automatically reactivate or create any utility assignments.
     */
    public Consumer reactivateConsumer(String consumerId) {
        Consumer existing = requireExistingConsumer(consumerId);
        if (existing.isActive()) {
            return existing;
        }
        return consumerRepository.save(existing.withStatus(ConsumerStatus.ACTIVE));
    }

    /**
     * Searches consumers by ID or name (case-insensitive) and filters by status.
     * Pass {@code null} for {@code statusFilter} to include both ACTIVE and ARCHIVED consumers.
     */
    public List<Consumer> searchConsumers(String query, ConsumerStatus statusFilter) {
        List<Consumer> base = statusFilter == null
                ? consumerRepository.findAll()
                : consumerRepository.findByStatus(statusFilter);

        if (query == null || query.isBlank()) {
            return base;
        }

        String needle = query.trim().toLowerCase(Locale.ROOT);
        return base.stream()
                .filter(c -> c.id().toLowerCase(Locale.ROOT).contains(needle)
                        || c.name().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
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

    private static Set<UtilityType> validateInitialUtilities(Collection<UtilityType> utilities) {
        if (utilities == null || utilities.isEmpty()) {
            throw new ValidationException("At least one utility (Water, Electricity, or Room) must be selected.");
        }
        EnumSet<UtilityType> set = EnumSet.noneOf(UtilityType.class);
        for (UtilityType type : utilities) {
            if (type == null) {
                throw new ValidationException("Selected utility type must not be null.");
            }
            set.add(type);
        }
        if (set.isEmpty()) {
            throw new ValidationException("At least one utility (Water, Electricity, or Room) must be selected.");
        }
        return set;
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
