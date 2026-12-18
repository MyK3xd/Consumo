package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Self-contained, immutable printable utility statement for a single household.
 * Only non-null utility sections are displayed on the printed statement.
 */
public record PrintableHouseholdStatement(
        String statementId,
        String billId,
        String consumerId,
        String householdName,
        String billingPeriodLabel,
        LocalDate finalizedDate,
        PrintableWaterSection waterSection,
        PrintableElectricitySection electricitySection,
        PrintableRoomSection roomSection,
        BigDecimal totalAmountDue
) {
    public PrintableHouseholdStatement {
        if (statementId == null || statementId.isBlank()) {
            throw new IllegalArgumentException("Statement ID must not be blank.");
        }
        if (billId == null || billId.isBlank()) {
            throw new IllegalArgumentException("Bill ID must not be blank.");
        }
        if (consumerId == null || consumerId.isBlank()) {
            throw new IllegalArgumentException("Consumer ID must not be blank.");
        }
        if (householdName == null || householdName.isBlank()) {
            throw new IllegalArgumentException("Household name must not be blank.");
        }
        if (billingPeriodLabel == null || billingPeriodLabel.isBlank()) {
            throw new IllegalArgumentException("Billing period label must not be blank.");
        }
        if (waterSection == null && electricitySection == null && roomSection == null) {
            throw new IllegalArgumentException("A printable household statement must include at least one utility section.");
        }
        Objects.requireNonNull(totalAmountDue, "Total amount due must not be null.");

        statementId = statementId.trim();
        billId = billId.trim();
        consumerId = consumerId.trim();
        householdName = householdName.trim();
        billingPeriodLabel = billingPeriodLabel.trim();
        totalAmountDue = totalAmountDue.setScale(2, RoundingMode.HALF_UP);
    }

    public boolean hasWater() {
        return waterSection != null;
    }

    public boolean hasElectricity() {
        return electricitySection != null;
    }

    public boolean hasRoom() {
        return roomSection != null;
    }

    public int activeUtilityCount() {
        int count = 0;
        if (hasWater()) {
            count++;
        }
        if (hasElectricity()) {
            count++;
        }
        if (hasRoom()) {
            count++;
        }
        return count;
    }
}
