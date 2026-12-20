package com.consumo.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    /**
     * Converts a finalized {@link ElectricityBillingCycle} strictly from its immutable historical
     * household statement snapshots without recalculating or querying live data.
     */
    public static PrintableBillingPacket fromElectricityBillingCycle(ElectricityBillingCycle cycle) {
        Objects.requireNonNull(cycle, "ElectricityBillingCycle must not be null.");
        if (cycle.status() != ElectricityBillStatus.FINALIZED) {
            throw new IllegalArgumentException("Only finalized electricity billing cycles can be exported to PDF.");
        }
        if (cycle.householdStatements().isEmpty()) {
            throw new IllegalArgumentException("Finalized electricity billing cycle contains no household statements.");
        }

        List<PrintableHouseholdStatement> printable = new ArrayList<>();
        for (HouseholdElectricityStatement s : cycle.householdStatements()) {
            PrintableElectricitySection elecSection = toElectricitySection(s);
            printable.add(new PrintableHouseholdStatement(
                    s.statementId(),
                    s.billId(),
                    s.consumerId(),
                    s.householdNameSnapshot(),
                    s.billingPeriodLabel(),
                    cycle.finalizedDate(),
                    null,
                    elecSection,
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

    /**
     * Combines finalized Water and Electricity billing cycle snapshots for the same billing period
     * into unified household statements so each household displays only the utilities that apply to it.
     */
    public static PrintableBillingPacket fromCombinedCycles(
            WaterBillingCycle waterCycle,
            ElectricityBillingCycle electricityCycle
    ) {
        if (waterCycle == null && electricityCycle == null) {
            throw new IllegalArgumentException("At least one finalized billing cycle is required.");
        }
        if (waterCycle == null) {
            return fromElectricityBillingCycle(electricityCycle);
        }
        if (electricityCycle == null) {
            return fromWaterBillingCycle(waterCycle);
        }
        if (waterCycle.status() != WaterBillStatus.FINALIZED) {
            throw new IllegalArgumentException("Water billing cycle must be finalized before PDF export.");
        }
        if (electricityCycle.status() != ElectricityBillStatus.FINALIZED) {
            throw new IllegalArgumentException("Electricity billing cycle must be finalized before PDF export.");
        }

        Map<String, HouseholdWaterStatement> waterByConsumer = new LinkedHashMap<>();
        for (HouseholdWaterStatement ws : waterCycle.householdStatements()) {
            waterByConsumer.put(ws.consumerId(), ws);
        }
        Map<String, HouseholdElectricityStatement> elecByConsumer = new LinkedHashMap<>();
        for (HouseholdElectricityStatement es : electricityCycle.householdStatements()) {
            elecByConsumer.put(es.consumerId(), es);
        }

        Map<String, Boolean> allConsumers = new LinkedHashMap<>();
        for (String id : waterByConsumer.keySet()) {
            allConsumers.put(id, Boolean.TRUE);
        }
        for (String id : elecByConsumer.keySet()) {
            allConsumers.put(id, Boolean.TRUE);
        }

        String combinedBillId = waterCycle.billId() + "+" + electricityCycle.billId();
        String periodLabel = waterCycle.billingPeriodLabel();
        LocalDate finalizedDate = waterCycle.finalizedDate() != null
                ? waterCycle.finalizedDate()
                : electricityCycle.finalizedDate();

        List<PrintableHouseholdStatement> statements = new ArrayList<>();
        for (String consumerId : allConsumers.keySet()) {
            HouseholdWaterStatement ws = waterByConsumer.get(consumerId);
            HouseholdElectricityStatement es = elecByConsumer.get(consumerId);

            PrintableWaterSection wSec = ws == null ? null : new PrintableWaterSection(
                    ws.previousReadingDate(),
                    ws.currentReadingDate(),
                    ws.previousReading(),
                    ws.currentReading(),
                    ws.consumptionCubicMeters(),
                    ws.appliedRate(),
                    ws.waterCharge(),
                    ws.additionalCharges().stream()
                            .map(c -> new PrintableStatementChargeLine(c.description(), c.amount()))
                            .toList(),
                    ws.totalAmountDue()
            );
            PrintableElectricitySection eSec = es == null ? null : toElectricitySection(es);

            BigDecimal totalDue = BigDecimal.ZERO;
            if (ws != null) {
                totalDue = totalDue.add(ws.totalAmountDue());
            }
            if (es != null) {
                totalDue = totalDue.add(es.totalAmountDue());
            }

            String statementId = ws != null && es != null
                    ? ws.statementId() + "+" + es.statementId()
                    : (ws != null ? ws.statementId() : es.statementId());
            String householdName = ws != null ? ws.householdNameSnapshot() : es.householdNameSnapshot();

            statements.add(new PrintableHouseholdStatement(
                    statementId,
                    combinedBillId,
                    consumerId,
                    householdName,
                    periodLabel,
                    finalizedDate,
                    wSec,
                    eSec,
                    null,
                    totalDue
            ));
        }

        return new PrintableBillingPacket(combinedBillId, periodLabel, finalizedDate, statements);
    }

    private static PrintableElectricitySection toElectricitySection(HouseholdElectricityStatement s) {
        List<PrintableStatementChargeLine> charges = s.additionalCharges().stream()
                .map(c -> new PrintableStatementChargeLine(c.description(), c.amount()))
                .toList();
        return new PrintableElectricitySection(
                s.previousReadingDate(),
                s.currentReadingDate(),
                s.previousReading(),
                s.currentReading(),
                s.consumptionKwh(),
                s.appliedRate(),
                s.electricityCharge(),
                charges,
                s.totalAmountDue()
        );
    }
}
