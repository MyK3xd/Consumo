package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Internal owner reconciliation summary for a water billing cycle.
 *
 * <p>When total household collections exceed the provider subtotal, {@code ownerRemainingResponsibility}
 * is {@code 0.00} and the surplus is reported separately in {@code excessCollections}.</p>
 */
public record WaterReconciliation(
        BigDecimal providerSubtotal,
        BigDecimal totalHouseholdCollections,
        BigDecimal ownerRemainingResponsibility,
        BigDecimal excessCollections
) {
    public WaterReconciliation {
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
