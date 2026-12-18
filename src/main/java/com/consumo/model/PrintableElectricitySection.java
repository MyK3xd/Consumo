package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Immutable Electricity utility breakdown for a printable household statement.
 * Rendered only when finalized electricity statement data is present for a household.
 */
public record PrintableElectricitySection(
        LocalDate previousReadingDate,
        LocalDate currentReadingDate,
        BigDecimal previousReading,
        BigDecimal currentReading,
        BigDecimal consumptionKwh,
        BigDecimal appliedRate,
        BigDecimal electricityCharge,
        List<PrintableStatementChargeLine> additionalCharges,
        BigDecimal electricitySubtotal
) {
    public PrintableElectricitySection {
        Objects.requireNonNull(previousReadingDate, "Previous reading date must not be null.");
        Objects.requireNonNull(currentReadingDate, "Current reading date must not be null.");
        Objects.requireNonNull(previousReading, "Previous reading must not be null.");
        Objects.requireNonNull(currentReading, "Current reading must not be null.");
        Objects.requireNonNull(consumptionKwh, "Electricity consumption must not be null.");
        Objects.requireNonNull(appliedRate, "Applied electricity rate must not be null.");
        Objects.requireNonNull(electricityCharge, "Electricity charge must not be null.");
        Objects.requireNonNull(electricitySubtotal, "Electricity subtotal must not be null.");

        appliedRate = appliedRate.setScale(2, RoundingMode.HALF_UP);
        electricityCharge = electricityCharge.setScale(2, RoundingMode.HALF_UP);
        additionalCharges = additionalCharges == null ? List.of() : List.copyOf(additionalCharges);
        electricitySubtotal = electricitySubtotal.setScale(2, RoundingMode.HALF_UP);
    }
}
