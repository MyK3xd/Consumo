package com.consumo.service;

import com.consumo.model.Consumer;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityAssignmentStatus;
import com.consumo.model.UtilityType;
import com.consumo.repository.ConsumerRepository;
import com.consumo.repository.UtilityAssignmentRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Business operations and validation rules for independent household {@link UtilityAssignment} records.
 *
 * <p>Deactivating a utility preserves the historical assignment record and does not
 * archive the consumer. Re-assigning a previously deactivated utility creates a new
 * assignment record with a new unique ID so prior history is never overwritten.</p>
 */
public final class UtilityAssignmentService {

    private final ConsumerRepository consumerRepository;
    private final UtilityAssignmentRepository assignmentRepository;

    public UtilityAssignmentService(
            ConsumerRepository consumerRepository,
            UtilityAssignmentRepository assignmentRepository
    ) {
        this.consumerRepository = Objects.requireNonNull(consumerRepository, "ConsumerRepository must not be null.");
        this.assignmentRepository = Objects.requireNonNull(
                assignmentRepository,
                "UtilityAssignmentRepository must not be null."
        );
    }

    public UtilityAssignment assignUtility(String consumerId, UtilityType utilityType, LocalDate startDate) {
        if (consumerId == null || consumerId.isBlank()) {
            throw new ValidationException("Consumer ID is required.");
        }
        if (utilityType == null) {
            throw new ValidationException("Utility type is required.");
        }
        if (startDate == null) {
            throw new ValidationException("Assignment start date is required.");
        }

        String normalizedConsumerId = consumerId.trim();
        Consumer consumer = consumerRepository.findById(normalizedConsumerId)
                .orElseThrow(() -> new ValidationException("Consumer not found: " + normalizedConsumerId));

        if (consumer.isArchived()) {
            throw new ValidationException(
                    "Cannot assign utility " + utilityType + " to archived consumer " + normalizedConsumerId + "."
            );
        }

        Optional<UtilityAssignment> activeExisting = assignmentRepository
                .findActiveByConsumerAndType(normalizedConsumerId, utilityType);
        if (activeExisting.isPresent()) {
            throw new ValidationException(
                    "Consumer " + normalizedConsumerId + " already has an active " + utilityType
                            + " assignment (" + activeExisting.get().id() + ")."
            );
        }

        String assignmentId = assignmentRepository.nextId();
        UtilityAssignment assignment = new UtilityAssignment(
                assignmentId,
                normalizedConsumerId,
                utilityType,
                UtilityAssignmentStatus.ACTIVE,
                startDate,
                null
        );
        return assignmentRepository.save(assignment);
    }

    /**
     * Marks an active utility assignment as INACTIVE with the specified end date.
     * Preserves the historical assignment record and leaves the consumer's status unchanged.
     */
    public UtilityAssignment deactivateUtility(String assignmentId, LocalDate endDate) {
        if (assignmentId == null || assignmentId.isBlank()) {
            throw new ValidationException("Assignment ID is required.");
        }
        if (endDate == null) {
            throw new ValidationException("Assignment end date is required when deactivating a utility.");
        }

        UtilityAssignment existing = assignmentRepository.findById(assignmentId.trim())
                .orElseThrow(() -> new ValidationException("Utility assignment not found: " + assignmentId.trim()));

        if (!existing.isActive()) {
            throw new ValidationException("Utility assignment " + existing.id() + " is already inactive.");
        }
        if (endDate.isBefore(existing.startDate())) {
            throw new ValidationException(
                    "Assignment end date (" + endDate + ") cannot be before start date (" + existing.startDate() + ")."
            );
        }

        return assignmentRepository.save(existing.deactivate(endDate));
    }

    public Optional<UtilityAssignment> getAssignment(String assignmentId) {
        return assignmentRepository.findById(assignmentId);
    }

    public List<UtilityAssignment> getAllAssignments() {
        return assignmentRepository.findAll();
    }

    /**
     * Returns all utility assignments (both active and historical inactive) for the consumer,
     * even if the consumer is archived.
     */
    public List<UtilityAssignment> getAssignmentsForConsumer(String consumerId) {
        return assignmentRepository.findByConsumerId(consumerId);
    }

    public List<UtilityAssignment> getActiveAssignmentsForConsumer(String consumerId) {
        return assignmentRepository.findActiveByConsumerId(consumerId);
    }

    /**
     * Loads all active utility assignments once and groups them by {@code consumerId}
     * to avoid repeated N+1 repository queries during UI list refreshes.
     */
    public java.util.Map<String, List<UtilityAssignment>> getActiveAssignmentsGroupedByConsumer() {
        java.util.Map<String, List<UtilityAssignment>> grouped = new java.util.LinkedHashMap<>();
        for (UtilityAssignment assignment : assignmentRepository.findAll()) {
            if (assignment.isActive()) {
                grouped.computeIfAbsent(assignment.consumerId(), k -> new java.util.ArrayList<>())
                        .add(assignment);
            }
        }
        return grouped;
    }
}
