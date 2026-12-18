package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A custom line item on a water service provider's bill (either a Charge or a Deduction).
 *
 * <p>Provider bill items contribute strictly to the owner's provider bill breakdown and
 * reconciliation; they are never automatically transferred to household statements.</p>
 */
public record ProviderBillItem(
        String description,
        BigDecimal amount,
        ProviderBillItemType type
) {
    public ProviderBillItem {
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Provider bill item description is required.");
        }
        Objects.requireNonNull(amount, "Provider bill item amount is required.");
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Provider bill item amount must be greater than zero.");
        }
        Objects.requireNonNull(type, "Provider bill item type is required.");

        description = description.trim();
        amount = amount.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Returns {@code +amount} for {@link ProviderBillItemType#CHARGE} and {@code -amount}
     * for {@link ProviderBillItemType#DEDUCTION}.
     */
    public BigDecimal signedAmount() {
        return type == ProviderBillItemType.DEDUCTION ? amount.negate() : amount;
    }
}
