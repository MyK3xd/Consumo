package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Persisted snapshot of an Electricity additional charge and its exact centavo-balanced
 * allocations across participating households.
 */
public record ElectricityChargeAllocation(
        String chargeId,
        String billId,
        String sourceKey,
        String description,
        BigDecimal totalAmount,
        AllocationMethod allocationMethod,
        boolean providerComponentSource,
        Map<String, BigDecimal> householdAllocations
) {
    public ElectricityChargeAllocation {
        if (chargeId == null || chargeId.isBlank()) {
            throw new IllegalArgumentException("Charge ID must not be blank.");
        }
        if (billId == null || billId.isBlank()) {
            throw new IllegalArgumentException("Bill ID must not be blank.");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Charge description must not be blank.");
        }
        Objects.requireNonNull(totalAmount, "Total amount must not be null.");
        Objects.requireNonNull(allocationMethod, "Allocation method must not be null.");
        Objects.requireNonNull(householdAllocations, "Household allocations must not be null.");

        chargeId = chargeId.trim();
        billId = billId.trim();
        sourceKey = sourceKey == null ? "" : sourceKey.trim();
        description = description.trim();
        totalAmount = totalAmount.setScale(2, RoundingMode.HALF_UP);

        Map<String, BigDecimal> copy = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal> entry : householdAllocations.entrySet()) {
            copy.put(entry.getKey().trim(), entry.getValue().setScale(2, RoundingMode.HALF_UP));
        }
        householdAllocations = Collections.unmodifiableMap(copy);
    }
}
