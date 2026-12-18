package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Single itemized charge line rendered inside a printable household utility section.
 */
public record PrintableStatementChargeLine(
        String description,
        BigDecimal amount
) {
    public PrintableStatementChargeLine {
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Statement charge line description must not be blank.");
        }
        Objects.requireNonNull(amount, "Statement charge line amount must not be null.");
        description = description.trim();
        amount = amount.setScale(2, RoundingMode.HALF_UP);
    }
}
