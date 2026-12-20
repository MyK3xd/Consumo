package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Snapshot of the electricity service provider's bill breakdown and stated subtotal.
 *
 * <p>Provider bill items record what the electricity provider billed the property owner and
 * contribute to owner reconciliation. They are never automatically transferred into household
 * statements unless explicitly selected through Additional Charges.</p>
 */
public record ProviderElectricityBill(
        String providerName,
        BigDecimal generation,
        BigDecimal transmission,
        BigDecimal systemLoss,
        BigDecimal distribution,
        BigDecimal seniorCitizenDiscount,
        BigDecimal governmentTaxes,
        BigDecimal universalCharges,
        BigDecimal fitAll,
        BigDecimal geaAll,
        BigDecimal lifeline,
        ProviderBillItemType lifelineType,
        BigDecimal otherCharges,
        List<ProviderBillItem> customItems,
        BigDecimal providerSubtotal
) {
    /** Initial configurable default provider name (editable in Settings and Electricity Billing). */
    public static final String DEFAULT_PROVIDER_NAME = "Meralco";

    public ProviderElectricityBill {
        providerName = (providerName == null || providerName.isBlank())
                ? DEFAULT_PROVIDER_NAME
                : providerName.trim();
        generation = requireNonNegativeMoney(generation, "Generation");
        transmission = requireNonNegativeMoney(transmission, "Transmission");
        systemLoss = requireNonNegativeMoney(systemLoss, "System Loss");
        distribution = requireNonNegativeMoney(distribution, "Distribution");
        seniorCitizenDiscount = requireNonNegativeMoney(seniorCitizenDiscount, "S.C. Discount");
        governmentTaxes = requireNonNegativeMoney(governmentTaxes, "Government Taxes");
        universalCharges = requireNonNegativeMoney(universalCharges, "Universal Charges");
        fitAll = requireNonNegativeMoney(fitAll, "FIT-ALL");
        geaAll = requireNonNegativeMoney(geaAll, "GEA-ALL");
        lifeline = requireNonNegativeMoney(lifeline, "Lifeline");
        lifelineType = lifelineType == null ? ProviderBillItemType.CHARGE : lifelineType;
        otherCharges = requireNonNegativeMoney(otherCharges, "Other Charges");
        customItems = customItems == null ? List.of() : List.copyOf(customItems);
        providerSubtotal = requireNonNegativeMoney(providerSubtotal, "Provider Subtotal");
    }

    /**
     * Returns the recorded amount for a standard provider bill component.
     */
    public BigDecimal amountForComponent(ElectricityProviderComponent component) {
        Objects.requireNonNull(component, "ElectricityProviderComponent must not be null.");
        return switch (component) {
            case GENERATION -> generation;
            case TRANSMISSION -> transmission;
            case SYSTEM_LOSS -> systemLoss;
            case DISTRIBUTION -> distribution;
            case SC_DISCOUNT -> seniorCitizenDiscount;
            case GOVERNMENT_TAXES -> governmentTaxes;
            case UNIVERSAL_CHARGES -> universalCharges;
            case FIT_ALL -> fitAll;
            case GEA_ALL -> geaAll;
            case LIFELINE -> lifeline;
            case OTHER_CHARGES -> otherCharges;
        };
    }

    /**
     * Returns whether {@code component} is currently treated as a CHARGE (not a DEDUCTION)
     * and eligible to be shared via Additional Charges.
     */
    public boolean isComponentShareableCharge(ElectricityProviderComponent component) {
        if (component == null || !component.isEligibleForAdditionalCharge()) {
            return false;
        }
        if (component == ElectricityProviderComponent.LIFELINE) {
            return lifelineType == ProviderBillItemType.CHARGE;
        }
        return true;
    }

    /**
     * Sum of custom provider bill CHARGE items.
     */
    public BigDecimal customChargesTotal() {
        BigDecimal sum = BigDecimal.ZERO;
        for (ProviderBillItem item : customItems) {
            if (item.type() == ProviderBillItemType.CHARGE) {
                sum = sum.add(item.amount());
            }
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Sum of custom provider bill DEDUCTION items (returned as a non-negative magnitude).
     */
    public BigDecimal customDeductionsTotal() {
        BigDecimal sum = BigDecimal.ZERO;
        for (ProviderBillItem item : customItems) {
            if (item.type() == ProviderBillItemType.DEDUCTION) {
                sum = sum.add(item.amount());
            }
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Net sum of all standard and custom provider bill items:
     * charges increase the total, deductions (S.C. Discount, optional Lifeline deduction,
     * and custom deductions) reduce the total.
     */
    public BigDecimal calculatedBreakdownTotal() {
        BigDecimal signedLifeline = lifelineType == ProviderBillItemType.DEDUCTION
                ? lifeline.negate()
                : lifeline;
        BigDecimal total = generation
                .add(transmission)
                .add(systemLoss)
                .add(distribution)
                .subtract(seniorCitizenDiscount)
                .add(governmentTaxes)
                .add(universalCharges)
                .add(fitAll)
                .add(geaAll)
                .add(signedLifeline)
                .add(otherCharges);
        for (ProviderBillItem item : customItems) {
            total = total.add(item.signedAmount());
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Difference between the entered Provider Subtotal and the Calculated Breakdown Total.
     */
    public BigDecimal subtotalDiscrepancy() {
        return providerSubtotal.subtract(calculatedBreakdownTotal()).setScale(2, RoundingMode.HALF_UP);
    }

    public boolean hasSubtotalDiscrepancy() {
        return subtotalDiscrepancy().compareTo(BigDecimal.ZERO) != 0;
    }

    private static BigDecimal requireNonNegativeMoney(BigDecimal value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null.");
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(fieldName + " cannot be negative.");
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
