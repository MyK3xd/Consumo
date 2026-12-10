package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable entry in the water rate history (e.g., WR001 = ₱55.00/m³).
 */
public record WaterRateEntry(
        String id,
        BigDecimal ratePerCubicMeter,
        LocalDate effectiveDate,
        String notes
) {
    public static final BigDecimal INITIAL_DEFAULT_RATE = new BigDecimal("55.00");

    public WaterRateEntry {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Water rate ID must not be blank.");
        }
        Objects.requireNonNull(ratePerCubicMeter, "Water rate must not be null.");
        if (ratePerCubicMeter.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Water rate must be greater than zero.");
        }
        Objects.requireNonNull(effectiveDate, "Effective date must not be null.");

        id = id.trim();
        ratePerCubicMeter = ratePerCubicMeter.setScale(2, RoundingMode.HALF_UP);
        notes = notes == null ? "" : notes.trim();
    }
}
