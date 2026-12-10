package com.consumo.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Reusable input definition for an additional charge (including optional Environmental Charges)
 * to be distributed among selected participating households.
 */
public record AdditionalChargeInput(
        String description,
        BigDecimal amount,
        AllocationMethod allocationMethod,
        List<String> participatingConsumerIds,
        boolean environmentalCharge
) {
    public AdditionalChargeInput {
        description = description == null ? "" : description.trim();
        Objects.requireNonNull(allocationMethod, "Allocation method must not be null.");
        participatingConsumerIds = participatingConsumerIds == null
                ? List.of()
                : participatingConsumerIds.stream()
                        .filter(Objects::nonNull)
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .distinct()
                        .toList();
    }
}
