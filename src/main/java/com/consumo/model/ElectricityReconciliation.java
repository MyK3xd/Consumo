package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Monetary reconciliation between the electricity provider's bill subtotal and total
 * household collections. Keeps remaining owner responsibility and excess/surplus separate
 * so negative owner amounts are never displayed as owed.
 */
public record ElectricityReconciliation(
        BigDecimal providerSubtotal,
        BigDecimal totalHouseholdCollections,
        BigDecimal ownerRemainingResponsibility,
        BigDecimal excessCollections
) {
    public ElectricityReconciliation {
        Objects.requireNonNull(providerSubtotal, "Provider subtotal must not be null.");
        Objects.requireNonNull(totalHouseholdCollections, "Total household collections must not be null.");
        Objects.requireNonNull(ownerRemainingResponsibility, "Owner remaining responsibility must not be null.");
        Objects.requireNonNull(excessCollections, "Excess collections must not be null.");

        providerSubtotal = providerSubtotal.setScale(2, RoundingMode.HALF_UP);
        totalHouseholdCollections = totalHouseholdCollections.setScale(2, RoundingMode.HALF_UP);
        ownerRemainingResponsibility = ownerRemainingResponsibility.setScale(2, RoundingMode.HALF_UP);
        excessCollections = excessCollections.setScale(2, RoundingMode.HALF_UP);
    }

    public boolean hasExcessCollections() {
        return excessCollections.compareTo(BigDecimal.ZERO) > 0;
    }
}
