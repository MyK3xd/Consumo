package com.consumo.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Represents an independent assignment of a utility type to a household consumer.
 * Historical records are preserved when assignments become inactive.
 */
public record UtilityAssignment(
        String id,
        String consumerId,
        UtilityType utilityType,
        UtilityAssignmentStatus status,
        LocalDate startDate,
        LocalDate endDate
) {
    public UtilityAssignment {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Assignment ID must not be blank.");
        }
        if (consumerId == null || consumerId.isBlank()) {
            throw new IllegalArgumentException("Consumer ID must not be blank.");
        }
        Objects.requireNonNull(utilityType, "Utility type must not be null.");
        Objects.requireNonNull(status, "Utility assignment status must not be null.");
        Objects.requireNonNull(startDate, "Assignment start date must not be null.");

        if (endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Assignment end date cannot be before start date.");
        }
        if (status == UtilityAssignmentStatus.ACTIVE && endDate != null) {
            throw new IllegalArgumentException("Active utility assignment must not have an end date.");
        }

        id = id.trim();
        consumerId = consumerId.trim();
    }

    public boolean isActive() {
        return status == UtilityAssignmentStatus.ACTIVE;
    }

    /**
     * Returns an inactive copy with the specified end date while preserving the original record fields.
     */
    public UtilityAssignment deactivate(LocalDate deactivationDate) {
        Objects.requireNonNull(deactivationDate, "Deactivation end date must not be null.");
        return new UtilityAssignment(
                id,
                consumerId,
                utilityType,
                UtilityAssignmentStatus.INACTIVE,
                startDate,
                deactivationDate
        );
    }
}
