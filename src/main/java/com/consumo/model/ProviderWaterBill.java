package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Snapshot of the water service provider's bill entries for a billing cycle.
 *
 * <p>Records the provider name, standard breakdown entries (Basic Charges, Environmental Charges,
 * Sewer Charge, S.C. Discount, VAT), optional custom provider items (Charges and Deductions),
 * and the provider's stated subtotal used for owner reconciliation.</p>
 *
 * <p>Provider bill items and VAT belong strictly to the provider bill and are never
 * automatically transferred into household statements.</p>
 */
public record ProviderWaterBill(
        String providerName,
        BigDecimal basicCharges,
        BigDecimal environmentalCharges,
        BigDecimal sewerCharge,
        BigDecimal seniorCitizenDiscount,
        BigDecimal vat,
        List<ProviderBillItem> customItems,
        BigDecimal providerSubtotal
) {
    public static final String DEFAULT_PROVIDER_NAME = "Laguna Water";

    /**
     * Backward-compatible constructor preserving existing 4-argument callers.
     */
    public ProviderWaterBill(
            BigDecimal basicCharges,
            BigDecimal environmentalCharges,
            BigDecimal seniorCitizenDiscount,
            BigDecimal providerSubtotal
    ) {
        this(
                DEFAULT_PROVIDER_NAME,
                basicCharges,
                environmentalCharges,
                BigDecimal.ZERO,
                seniorCitizenDiscount,
                BigDecimal.ZERO,
                List.of(),
                providerSubtotal
        );
    }

    public ProviderWaterBill {
        providerName = (providerName == null || providerName.isBlank())
                ? DEFAULT_PROVIDER_NAME
                : providerName.trim();

        Objects.requireNonNull(basicCharges, "Basic charges must not be null.");
        Objects.requireNonNull(environmentalCharges, "Environmental charges must not be null.");
        Objects.requireNonNull(sewerCharge, "Sewer charge must not be null.");
        Objects.requireNonNull(seniorCitizenDiscount, "S.C. Discount must not be null.");
        Objects.requireNonNull(vat, "VAT must not be null.");
        Objects.requireNonNull(providerSubtotal, "Provider subtotal must not be null.");

        if (basicCharges.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Basic charges cannot be negative.");
        }
        if (environmentalCharges.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Environmental charges cannot be negative.");
        }
        if (sewerCharge.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Sewer charge cannot be negative.");
        }
        if (seniorCitizenDiscount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("S.C. Discount cannot be negative.");
        }
        if (vat.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("VAT cannot be negative.");
        }
        if (providerSubtotal.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Provider subtotal cannot be negative.");
        }

        basicCharges = basicCharges.setScale(2, RoundingMode.HALF_UP);
        environmentalCharges = environmentalCharges.setScale(2, RoundingMode.HALF_UP);
        sewerCharge = sewerCharge.setScale(2, RoundingMode.HALF_UP);
        seniorCitizenDiscount = seniorCitizenDiscount.setScale(2, RoundingMode.HALF_UP);
        vat = vat.setScale(2, RoundingMode.HALF_UP);
        customItems = customItems == null ? List.of() : List.copyOf(customItems);
        providerSubtotal = providerSubtotal.setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal customChargesTotal() {
        BigDecimal total = BigDecimal.ZERO;
        for (ProviderBillItem item : customItems) {
            if (item.type() == ProviderBillItemType.CHARGE) {
                total = total.add(item.amount());
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal customDeductionsTotal() {
        BigDecimal total = BigDecimal.ZERO;
        for (ProviderBillItem item : customItems) {
            if (item.type() == ProviderBillItemType.DEDUCTION) {
                total = total.add(item.amount());
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculated net total of all entered provider bill breakdown items:
     * {@code Basic + Environmental + Sewer + VAT - S.C. Discount + Custom Charges - Custom Deductions}.
     */
    public BigDecimal calculatedBreakdownTotal() {
        return basicCharges
                .add(environmentalCharges)
                .add(sewerCharge)
                .add(vat)
                .subtract(seniorCitizenDiscount)
                .add(customChargesTotal())
                .subtract(customDeductionsTotal())
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Difference between the provider's stated subtotal and the calculated breakdown total.
     */
    public BigDecimal subtotalDiscrepancy() {
        return providerSubtotal.subtract(calculatedBreakdownTotal()).setScale(2, RoundingMode.HALF_UP);
    }

    public boolean hasSubtotalDiscrepancy() {
        return subtotalDiscrepancy().compareTo(BigDecimal.ZERO) != 0;
    }

    /**
     * Alias retained for backward compatibility; returns {@link #calculatedBreakdownTotal()}.
     */
    public BigDecimal supportedBreakdownNet() {
        return calculatedBreakdownTotal();
    }
}
