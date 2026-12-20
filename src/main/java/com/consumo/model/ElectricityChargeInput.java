package com.consumo.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Input definition for an Electricity Additional Charge (either sourced from a selected
 * provider bill component/custom provider charge or entered as a distinct household charge).
 */
public record ElectricityChargeInput(
        String sourceKey,
        String description,
        BigDecimal amount,
        AllocationMethod allocationMethod,
        List<String> participatingConsumerIds,
        boolean providerComponentSource
) {
    public ElectricityChargeInput {
        sourceKey = sourceKey == null ? "" : sourceKey.trim();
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

    /**
     * Convenience factory for a custom household additional charge distinct from provider bill items.
     */
    public static ElectricityChargeInput customHouseholdCharge(
            String description,
            BigDecimal amount,
            AllocationMethod allocationMethod,
            List<String> participatingConsumerIds
    ) {
        return new ElectricityChargeInput("", description, amount, allocationMethod, participatingConsumerIds, false);
    }

    /**
     * Convenience factory for sharing a standard provider bill component (e.g., System Loss).
     */
    public static ElectricityChargeInput fromProviderComponent(
            ElectricityProviderComponent component,
            BigDecimal amount,
            AllocationMethod allocationMethod,
            List<String> participatingConsumerIds
    ) {
        Objects.requireNonNull(component, "ElectricityProviderComponent must not be null.");
        return new ElectricityChargeInput(
                component.sourceKey(),
                component.displayName(),
                amount,
                allocationMethod,
                participatingConsumerIds,
                true
        );
    }

    /**
     * Convenience factory for sharing a custom provider bill CHARGE item by its index.
     */
    public static ElectricityChargeInput fromCustomProviderCharge(
            int customItemIndex,
            String description,
            BigDecimal amount,
            AllocationMethod allocationMethod,
            List<String> participatingConsumerIds
    ) {
        return new ElectricityChargeInput(
                "CUSTOM_PROVIDER:" + customItemIndex,
                description,
                amount,
                allocationMethod,
                participatingConsumerIds,
                true
        );
    }
}
