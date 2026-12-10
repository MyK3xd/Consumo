package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A single additional charge line item displayed on a household's water billing statement.
 */
public record HouseholdWaterChargeLine(
        String description,
        BigDecimal amount
) {
    public HouseholdWaterChargeLine {
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Charge line description must not be blank.");
        }
        Objects.requireNonNull(amount, "Charge line amount must not be null.");
        description = description.trim();
        amount = amount.setScale(2, RoundingMode.HALF_UP);
    }
}
