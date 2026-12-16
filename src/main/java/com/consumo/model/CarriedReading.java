package com.consumo.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Represents a single carried-forward previous meter reading together with the exact
 * finalized billing cycle from which it originated.
 */
public record CarriedReading(
        BigDecimal reading,
        String sourceBillId,
        LocalDate readingDate
) {
    public CarriedReading {
        Objects.requireNonNull(reading, "Carried reading value must not be null.");
        if (sourceBillId == null || sourceBillId.isBlank()) {
            throw new IllegalArgumentException("Source bill ID must not be blank.");
        }
        sourceBillId = sourceBillId.trim();
    }

    public CarriedReading(BigDecimal reading, String sourceBillId) {
        this(reading, sourceBillId, null);
    }
}
