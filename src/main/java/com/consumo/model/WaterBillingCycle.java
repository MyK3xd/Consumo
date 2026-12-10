package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Complete snapshot of a water billing cycle, including meter readings, volumes,
 * unaccounted water, applied rate, provider bill, additional charge allocations,
 * household statements, and owner reconciliation.
 */
public record WaterBillingCycle(
        String billId,
        String billingPeriodLabel,
        LocalDate previousReadingDate,
        LocalDate currentReadingDate,
        BigDecimal mainPreviousReading,
        BigDecimal mainCurrentReading,
        BigDecimal mainConsumption,
        BigDecimal combinedHouseholdConsumption,
        BigDecimal unaccountedWater,
        boolean householdConsumptionExceedsMain,
        BigDecimal appliedRate,
        boolean rateOverridden,
        ProviderWaterBill providerBill,
        List<AdditionalChargeAllocation> additionalCharges,
        List<HouseholdWaterStatement> householdStatements,
        WaterReconciliation reconciliation,
        WaterBillStatus status,
        LocalDate finalizedDate
) {
    public WaterBillingCycle {
        if (billId == null || billId.isBlank()) {
            throw new IllegalArgumentException("Bill ID must not be blank.");
        }
        if (billingPeriodLabel == null || billingPeriodLabel.isBlank()) {
            throw new IllegalArgumentException("Billing period label must not be blank.");
        }
        Objects.requireNonNull(previousReadingDate, "Previous reading date must not be null.");
        Objects.requireNonNull(currentReadingDate, "Current reading date must not be null.");
        Objects.requireNonNull(mainPreviousReading, "Main previous reading must not be null.");
        Objects.requireNonNull(mainCurrentReading, "Main current reading must not be null.");
        Objects.requireNonNull(mainConsumption, "Main consumption must not be null.");
        Objects.requireNonNull(combinedHouseholdConsumption, "Combined household consumption must not be null.");
        Objects.requireNonNull(unaccountedWater, "Unaccounted water must not be null.");
        Objects.requireNonNull(appliedRate, "Applied rate must not be null.");
        Objects.requireNonNull(providerBill, "Provider bill must not be null.");
        Objects.requireNonNull(reconciliation, "Reconciliation must not be null.");
        Objects.requireNonNull(status, "Status must not be null.");

        billId = billId.trim();
        billingPeriodLabel = billingPeriodLabel.trim();
        appliedRate = appliedRate.setScale(2, RoundingMode.HALF_UP);
        additionalCharges = additionalCharges == null ? List.of() : List.copyOf(additionalCharges);
        householdStatements = householdStatements == null ? List.of() : List.copyOf(householdStatements);
    }
}
