package com.consumo.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Collection of finalized household statements belonging to one billing cycle,
 * ready to be rendered into a print-ready A4 PDF document.
 */
public record PrintableBillingPacket(
        String billId,
        String billingPeriodLabel,
        LocalDate finalizedDate,
        List<PrintableHouseholdStatement> statements
) {
    public PrintableBillingPacket {
        if (billId == null || billId.isBlank()) {
            throw new IllegalArgumentException("Bill ID must not be blank.");
        }
        if (billingPeriodLabel == null || billingPeriodLabel.isBlank()) {
            throw new IllegalArgumentException("Billing period label must not be blank.");
        }
        if (statements == null || statements.isEmpty()) {
            throw new IllegalArgumentException("Printable billing packet must contain at least one household statement.");
        }
        billId = billId.trim();
        billingPeriodLabel = billingPeriodLabel.trim();
        statements = List.copyOf(statements);
    }

    /**
     * Converts a finalized {@link WaterBillingCycle} strictly from its immutable historical
     * household statement snapshots without recalculating or querying live data.
     */
    public static PrintableBillingPacket fromWaterBillingCycle(WaterBillingCycle cycle) {
        Objects.requireNonNull(cycle, "WaterBillingCycle must not be null.");
        if (cycle.status() != WaterBillStatus.FINALIZED) {
            throw new IllegalArgumentException("Only finalized billing cycles can be exported to PDF.");
        }
        if (cycle.householdStatements().isEmpty()) {
            throw new IllegalArgumentException("Finalized billing cycle contains no household statements.");
        }

        List<PrintableHouseholdStatement> printable = new ArrayList<>();
        for (HouseholdWaterStatement s : cycle.householdStatements()) {
            List<PrintableStatementChargeLine> charges = s.additionalCharges().stream()
                    .map(c -> new PrintableStatementChargeLine(c.description(), c.amount()))
                    .toList();
            PrintableWaterSection waterSection = new PrintableWaterSection(
                    s.previousReadingDate(),
                    s.currentReadingDate(),
                    s.previousReading(),
                    s.currentReading(),
                    s.consumptionCubicMeters(),
                    s.appliedRate(),
                    s.waterCharge(),
                    charges,
                    s.totalAmountDue()
            );
            printable.add(new PrintableHouseholdStatement(
                    s.statementId(),
                    s.billId(),
                    s.consumerId(),
                    s.householdNameSnapshot(),
                    s.billingPeriodLabel(),
                    cycle.finalizedDate(),
                    waterSection,
                    null,
                    null,
                    s.totalAmountDue()
            ));
        }

        return new PrintableBillingPacket(
                cycle.billId(),
                cycle.billingPeriodLabel(),
                cycle.finalizedDate(),
                printable
        );
    }
}
