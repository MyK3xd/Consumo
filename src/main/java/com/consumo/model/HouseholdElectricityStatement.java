package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Concise, self-contained electricity billing statement snapshot for one household.
 * Excludes provider bill breakdown, other households' data, unaccounted electricity,
 * and internal owner reconciliation figures.
 */
public record HouseholdElectricityStatement(
        String statementId,
        String billId,
        String consumerId,
        String householdNameSnapshot,
        String billingPeriodLabel,
        LocalDate previousReadingDate,
        LocalDate currentReadingDate,
        BigDecimal previousReading,
        BigDecimal currentReading,
        BigDecimal consumptionKwh,
        BigDecimal appliedRate,
        BigDecimal electricityCharge,
        List<HouseholdElectricityChargeLine> additionalCharges,
        BigDecimal additionalChargesTotal,
        BigDecimal totalAmountDue
) {
    public HouseholdElectricityStatement {
        if (statementId == null || statementId.isBlank()) {
            throw new IllegalArgumentException("Statement ID must not be blank.");
        }
        if (billId == null || billId.isBlank()) {
            throw new IllegalArgumentException("Bill ID must not be blank.");
        }
        if (consumerId == null || consumerId.isBlank()) {
            throw new IllegalArgumentException("Consumer ID must not be blank.");
        }
        if (householdNameSnapshot == null || householdNameSnapshot.isBlank()) {
            throw new IllegalArgumentException("Household name snapshot must not be blank.");
        }
        if (billingPeriodLabel == null || billingPeriodLabel.isBlank()) {
            throw new IllegalArgumentException("Billing period label must not be blank.");
        }
        Objects.requireNonNull(previousReadingDate, "Previous reading date must not be null.");
        Objects.requireNonNull(currentReadingDate, "Current reading date must not be null.");
        Objects.requireNonNull(previousReading, "Previous reading must not be null.");
        Objects.requireNonNull(currentReading, "Current reading must not be null.");
        Objects.requireNonNull(consumptionKwh, "Consumption (kWh) must not be null.");
        Objects.requireNonNull(appliedRate, "Applied rate must not be null.");
        Objects.requireNonNull(electricityCharge, "Electricity charge must not be null.");
        Objects.requireNonNull(additionalChargesTotal, "Additional charges total must not be null.");
        Objects.requireNonNull(totalAmountDue, "Total amount due must not be null.");

        statementId = statementId.trim();
        billId = billId.trim();
        consumerId = consumerId.trim();
        householdNameSnapshot = householdNameSnapshot.trim();
        billingPeriodLabel = billingPeriodLabel.trim();
        appliedRate = appliedRate.setScale(2, RoundingMode.HALF_UP);
        electricityCharge = electricityCharge.setScale(2, RoundingMode.HALF_UP);
        additionalCharges = additionalCharges == null ? List.of() : List.copyOf(additionalCharges);
        additionalChargesTotal = additionalChargesTotal.setScale(2, RoundingMode.HALF_UP);
        totalAmountDue = totalAmountDue.setScale(2, RoundingMode.HALF_UP);
    }
}
