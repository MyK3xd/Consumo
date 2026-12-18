package com.consumo.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Immutable Room utility breakdown for a printable household statement.
 * Rendered only when finalized room billing data is present for a household.
 */
public record PrintableRoomSection(
        String description,
        BigDecimal monthlyRoomCharge,
        List<PrintableStatementChargeLine> additionalCharges,
        BigDecimal roomSubtotal
) {
    public PrintableRoomSection {
        if (description == null || description.isBlank()) {
            description = "Monthly Room Charge";
        } else {
            description = description.trim();
        }
        Objects.requireNonNull(monthlyRoomCharge, "Monthly room charge must not be null.");
        Objects.requireNonNull(roomSubtotal, "Room subtotal must not be null.");

        monthlyRoomCharge = monthlyRoomCharge.setScale(2, RoundingMode.HALF_UP);
        additionalCharges = additionalCharges == null ? List.of() : List.copyOf(additionalCharges);
        roomSubtotal = roomSubtotal.setScale(2, RoundingMode.HALF_UP);
    }
}
