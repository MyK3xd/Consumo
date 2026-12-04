package com.consumo.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Represents a household-level consumer entity.
 * One consumer represents an entire household rather than an individual occupant.
 */
public record Consumer(
        String id,
        String name,
        String phoneNumber,
        String emailAddress,
        ConsumerStatus status,
        LocalDate createdDate
) {
    public Consumer {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Consumer ID must not be blank.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Consumer name must not be blank.");
        }
        Objects.requireNonNull(status, "Consumer status must not be null.");
        Objects.requireNonNull(createdDate, "Consumer creation date must not be null.");

        id = id.trim();
        name = name.trim();
        phoneNumber = phoneNumber == null ? "" : phoneNumber.trim();
        emailAddress = emailAddress == null ? "" : emailAddress.trim();
    }

    public boolean isActive() {
        return status == ConsumerStatus.ACTIVE;
    }

    public boolean isArchived() {
        return status == ConsumerStatus.ARCHIVED;
    }

    /**
     * Returns an updated copy with modified contact details while preserving ID, status, and creation date.
     */
    public Consumer withDetails(String updatedName, String updatedPhoneNumber, String updatedEmailAddress) {
        return new Consumer(id, updatedName, updatedPhoneNumber, updatedEmailAddress, status, createdDate);
    }

    /**
     * Returns an updated copy with a new status while preserving ID, details, and creation date.
     */
    public Consumer withStatus(ConsumerStatus updatedStatus) {
        return new Consumer(id, name, phoneNumber, emailAddress, updatedStatus, createdDate);
    }
}
