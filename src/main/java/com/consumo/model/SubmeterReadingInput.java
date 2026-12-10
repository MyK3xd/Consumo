package com.consumo.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Input reading pair for a single household water submeter in a billing cycle.
 */
public record SubmeterReadingInput(
        String consumerId,
        String householdName,
        BigDecimal previousReading,
        BigDecimal currentReading
) {
    public SubmeterReadingInput {
        if (consumerId == null || consumerId.isBlank()) {
            throw new IllegalArgumentException("Consumer ID must not be blank.");
        }
        if (householdName == null || householdName.isBlank()) {
            throw new IllegalArgumentException("Household name must not be blank.");
        }
        Objects.requireNonNull(previousReading, "Previous reading must not be null.");
        Objects.requireNonNull(currentReading, "Current reading must not be null.");
        consumerId = consumerId.trim();
        householdName = householdName.trim();
    }
}
