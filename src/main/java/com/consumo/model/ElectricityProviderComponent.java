package com.consumo.model;

/**
 * Standard line items on an electricity service provider bill.
 *
 * <p>{@link #SYSTEM_LOSS} is selected by default as an eligible Additional Charge source;
 * {@link #SC_DISCOUNT} is always a deduction and is never automatically selected for household sharing.
 * {@link #LIFELINE} defaults to a charge but can be treated as a deduction per billing cycle.</p>
 */
public enum ElectricityProviderComponent {
    GENERATION("Generation", ProviderBillItemType.CHARGE, true, false),
    TRANSMISSION("Transmission", ProviderBillItemType.CHARGE, true, false),
    SYSTEM_LOSS("System Loss", ProviderBillItemType.CHARGE, true, true),
    DISTRIBUTION("Distribution", ProviderBillItemType.CHARGE, true, false),
    SC_DISCOUNT("S.C. Discount", ProviderBillItemType.DEDUCTION, false, false),
    GOVERNMENT_TAXES("Government Taxes", ProviderBillItemType.CHARGE, true, false),
    UNIVERSAL_CHARGES("Universal Charges", ProviderBillItemType.CHARGE, true, false),
    FIT_ALL("FIT-ALL", ProviderBillItemType.CHARGE, true, false),
    GEA_ALL("GEA-ALL", ProviderBillItemType.CHARGE, true, false),
    LIFELINE("Lifeline", ProviderBillItemType.CHARGE, true, false),
    OTHER_CHARGES("Other Charges", ProviderBillItemType.CHARGE, true, false);

    private final String displayName;
    private final ProviderBillItemType defaultType;
    private final boolean eligibleForAdditionalCharge;
    private final boolean selectedByDefault;

    ElectricityProviderComponent(
            String displayName,
            ProviderBillItemType defaultType,
            boolean eligibleForAdditionalCharge,
            boolean selectedByDefault
    ) {
        this.displayName = displayName;
        this.defaultType = defaultType;
        this.eligibleForAdditionalCharge = eligibleForAdditionalCharge;
        this.selectedByDefault = selectedByDefault;
    }

    public String displayName() {
        return displayName;
    }

    public ProviderBillItemType defaultType() {
        return defaultType;
    }

    public boolean isEligibleForAdditionalCharge() {
        return eligibleForAdditionalCharge;
    }

    public boolean isSelectedByDefault() {
        return selectedByDefault;
    }

    /**
     * Unique source key used to prevent duplicate Additional Charge allocation of the same
     * provider bill component within a billing cycle.
     */
    public String sourceKey() {
        return "COMPONENT:" + name();
    }
}
