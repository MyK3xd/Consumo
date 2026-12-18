package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Immutable Water utility breakdown for a printable household statement.
 */
public record PrintableWaterSection(
        LocalDate previousReadingDate,
        LocalDate currentReadingDate,
        BigDecimal previousReading,
        BigDecimal currentReading,
        BigDecimal consumptionCubicMeters,
        BigDecimal appliedRate,
        BigDecimal waterCharge,
        List<PrintableStatementChargeLine> additionalCharges,
        BigDecimal waterSubtotal
) {
    public PrintableWaterSection {
        Objects.requireNonNull(previousReadingDate, "Previous reading date must not be null.");
        Objects.requireNonNull(currentReadingDate, "Current reading date must not be null.");
        Objects.requireNonNull(previousReading, "Previous reading must not be null.");
        Objects.requireNonNull(currentReading, "Current reading must not be null.");
        Objects.requireNonNull(consumptionCubicMeters, "Consumption must not be null.");
        Objects.requireNonNull(appliedRate, "Applied rate must not be null.");
        Objects.requireNonNull(waterCharge, "Water charge must not be null.");
        Objects.requireNonNull(waterSubtotal, "Water subtotal must not be null.");

        appliedRate = appliedRate.setScale(2, RoundingMode.HALF_UP);
        waterCharge = waterCharge.setScale(2, RoundingMode.HALF_UP);
        additionalCharges = additionalCharges == null ? List.of() : List.copyOf(additionalCharges);
        waterSubtotal = waterSubtotal.setScale(2, RoundingMode.HALF_UP);
    }
}
