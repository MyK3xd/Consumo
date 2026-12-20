package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable historical record of an agreed electricity rate per kWh.
 */
public record ElectricityRateEntry(
        String id,
        BigDecimal ratePerKwh,
        LocalDate effectiveDate,
        String notes
) {
    /** Initial configurable agreed electricity rate (₱15.77/kWh). */
    public static final BigDecimal INITIAL_DEFAULT_RATE = new BigDecimal("15.77");

    public ElectricityRateEntry {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Electricity rate ID must not be blank.");
        }
        Objects.requireNonNull(ratePerKwh, "Rate per kWh must not be null.");
        if (ratePerKwh.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Rate per kWh must be greater than zero.");
        }
        Objects.requireNonNull(effectiveDate, "Effective date must not be null.");

        id = id.trim();
        ratePerKwh = ratePerKwh.setScale(2, RoundingMode.HALF_UP);
        notes = notes == null ? "" : notes.trim();
    }
}
