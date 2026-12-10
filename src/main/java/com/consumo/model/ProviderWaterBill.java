package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Snapshot of the water provider's bill entries for a billing cycle.
 *
 * <p>The provider subtotal already includes VAT; Consumo does not compute or allocate
 * separate VAT lines. Sewer Charge is excluded in this phase.</p>
 */
public record ProviderWaterBill(
        BigDecimal basicCharges,
        BigDecimal environmentalCharges,
        BigDecimal seniorCitizenDiscount,
        BigDecimal providerSubtotal
) {
    public ProviderWaterBill {
        Objects.requireNonNull(basicCharges, "Basic charges must not be null.");
        Objects.requireNonNull(environmentalCharges, "Environmental charges must not be null.");
        Objects.requireNonNull(seniorCitizenDiscount, "S.C. Discount must not be null.");
        Objects.requireNonNull(providerSubtotal, "Provider subtotal must not be null.");

        if (basicCharges.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Basic charges cannot be negative.");
        }
        if (environmentalCharges.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Environmental charges cannot be negative.");
        }
        if (seniorCitizenDiscount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("S.C. Discount cannot be negative.");
        }
        if (providerSubtotal.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Provider subtotal cannot be negative.");
        }

        basicCharges = basicCharges.setScale(2, RoundingMode.HALF_UP);
        environmentalCharges = environmentalCharges.setScale(2, RoundingMode.HALF_UP);
        seniorCitizenDiscount = seniorCitizenDiscount.setScale(2, RoundingMode.HALF_UP);
        providerSubtotal = providerSubtotal.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Net sum of the supported pre-VAT breakdown entries: Basic + Environmental - S.C. Discount.
     */
    public BigDecimal supportedBreakdownNet() {
        return basicCharges.add(environmentalCharges).subtract(seniorCitizenDiscount)
                .setScale(2, RoundingMode.HALF_UP);
    }
}
