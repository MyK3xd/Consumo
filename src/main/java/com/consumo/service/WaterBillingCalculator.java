package com.consumo.service;

import com.consumo.model.AdditionalChargeAllocation;
import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.HouseholdWaterChargeLine;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.model.WaterReconciliation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Pure, stateless water billing calculation and validation engine.
 *
 * <p>All calculations use {@link BigDecimal} and exact centavo distribution
 * (Largest Remainder Method) so allocated charges always sum exactly to the
 * original charge amount without rounding drift.</p>
 */
public final class WaterBillingCalculator {

    private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

    private WaterBillingCalculator() {
    }

    public static WaterBillingCycle calculate(
            WaterBillingRequest request,
            BigDecimal defaultRate,
            String billId,
            Supplier<String> statementIdSupplier,
            Supplier<String> chargeIdSupplier,
            WaterBillStatus status,
            LocalDate finalizedDate
    ) {
        if (request == null) {
            throw new ValidationException("Water billing request is required.");
        }
        if (request.billingPeriodLabel() == null || request.billingPeriodLabel().isBlank()) {
            throw new ValidationException("Billing period label is required (e.g., 2026-12).");
        }
        if (request.previousReadingDate() == null || request.currentReadingDate() == null) {
            throw new ValidationException("Both previous and current reading dates are required.");
        }
        if (request.currentReadingDate().isBefore(request.previousReadingDate())) {
            throw new ValidationException(
                    "Current reading date (" + request.currentReadingDate()
                            + ") cannot be before previous reading date (" + request.previousReadingDate() + ")."
            );
        }

        // 1. Validate and calculate main meter consumption
        validateReadingPair("Main meter", request.mainPreviousReading(), request.mainCurrentReading());
        BigDecimal mainConsumption = request.mainCurrentReading().subtract(request.mainPreviousReading());

        // 2. Validate and calculate individual & combined household consumption
        if (request.householdReadings().isEmpty()) {
            throw new ValidationException("At least one household submeter reading is required.");
        }

        Map<String, SubmeterReadingInput> readingsByConsumer = new LinkedHashMap<>();
        Map<String, BigDecimal> consumptionByConsumer = new LinkedHashMap<>();
        BigDecimal combinedHouseholdConsumption = BigDecimal.ZERO;

        for (SubmeterReadingInput reading : request.householdReadings()) {
            if (reading == null) {
                throw new ValidationException("Household reading entry cannot be null.");
            }
            if (readingsByConsumer.containsKey(reading.consumerId())) {
                throw new ValidationException(
                        "Duplicate submeter reading for consumer " + reading.consumerId() + "."
                );
            }
            validateReadingPair(
                    reading.householdName() + " (" + reading.consumerId() + ")",
                    reading.previousReading(),
                    reading.currentReading()
            );
            BigDecimal consumption = reading.currentReading().subtract(reading.previousReading());
            readingsByConsumer.put(reading.consumerId(), reading);
            consumptionByConsumer.put(reading.consumerId(), consumption);
            combinedHouseholdConsumption = combinedHouseholdConsumption.add(consumption);
        }

        // 3. Unaccounted water (volume difference, never automatically charged to households)
        BigDecimal unaccountedWater = mainConsumption.subtract(combinedHouseholdConsumption);
        boolean exceedsMain = combinedHouseholdConsumption.compareTo(mainConsumption) > 0;

        // 4. Determine applicable water rate (default or cycle-specific override)
        boolean rateOverridden = request.rateOverride() != null;
        BigDecimal appliedRate = rateOverridden ? request.rateOverride() : defaultRate;
        if (appliedRate == null || appliedRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ValidationException("Applicable water rate must be greater than zero.");
        }
        appliedRate = appliedRate.setScale(2, RoundingMode.HALF_UP);

        // 5. Validate provider bill
        ProviderWaterBill providerBill = request.providerBill();
        if (providerBill == null) {
            throw new ValidationException("Provider bill details are required.");
        }

        // 6. Validate and allocate additional charges (including optional Environmental Charges)
        List<AdditionalChargeAllocation> chargeAllocations = new ArrayList<>();
        Map<String, List<HouseholdWaterChargeLine>> chargeLinesByConsumer = new LinkedHashMap<>();
        for (String consumerId : readingsByConsumer.keySet()) {
            chargeLinesByConsumer.put(consumerId, new ArrayList<>());
        }

        int environmentalChargeCount = 0;
        for (AdditionalChargeInput chargeInput : request.additionalCharges()) {
            if (chargeInput == null) {
                continue;
            }
            if (chargeInput.description().isBlank()) {
                throw new ValidationException("Each additional charge must have a description.");
            }
            if (chargeInput.amount() == null || chargeInput.amount().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ValidationException(
                        "Additional charge '" + chargeInput.description() + "' must have an amount greater than zero."
                );
            }
            if (chargeInput.environmentalCharge()) {
                environmentalChargeCount++;
                if (environmentalChargeCount > 1) {
                    throw new ValidationException(
                            "Environmental Charges can only be allocated once per billing cycle."
                    );
                }
            }
            if (chargeInput.participatingConsumerIds().isEmpty()) {
                throw new ValidationException(
                        "Additional charge '" + chargeInput.description()
                                + "' must have at least one participating household."
                );
            }
            for (String participantId : chargeInput.participatingConsumerIds()) {
                if (!readingsByConsumer.containsKey(participantId)) {
                    throw new ValidationException(
                            "Participating household '" + participantId + "' for charge '"
                                    + chargeInput.description() + "' is not in this billing cycle."
                    );
                }
            }

            BigDecimal normalizedTotal = chargeInput.amount().setScale(2, RoundingMode.HALF_UP);
            Map<String, BigDecimal> allocations = allocateCharge(
                    chargeInput.description(),
                    normalizedTotal,
                    chargeInput.allocationMethod(),
                    chargeInput.participatingConsumerIds(),
                    consumptionByConsumer
            );

            AdditionalChargeAllocation allocation = new AdditionalChargeAllocation(
                    chargeIdSupplier.get(),
                    billId,
                    chargeInput.description(),
                    normalizedTotal,
                    chargeInput.allocationMethod(),
                    chargeInput.environmentalCharge(),
                    allocations
            );
            chargeAllocations.add(allocation);

            for (Map.Entry<String, BigDecimal> entry : allocations.entrySet()) {
                chargeLinesByConsumer.get(entry.getKey())
                        .add(new HouseholdWaterChargeLine(chargeInput.description(), entry.getValue()));
            }
        }

        // 7. Build concise household statements
        List<HouseholdWaterStatement> statements = new ArrayList<>();
        BigDecimal totalHouseholdCollections = ZERO_MONEY;

        for (SubmeterReadingInput reading : readingsByConsumer.values()) {
            BigDecimal consumption = consumptionByConsumer.get(reading.consumerId());
            BigDecimal waterCharge = consumption.multiply(appliedRate).setScale(2, RoundingMode.HALF_UP);

            List<HouseholdWaterChargeLine> lines = chargeLinesByConsumer.get(reading.consumerId());
            BigDecimal additionalTotal = ZERO_MONEY;
            for (HouseholdWaterChargeLine line : lines) {
                additionalTotal = additionalTotal.add(line.amount());
            }
            additionalTotal = additionalTotal.setScale(2, RoundingMode.HALF_UP);

            BigDecimal totalDue = waterCharge.add(additionalTotal).setScale(2, RoundingMode.HALF_UP);
            totalHouseholdCollections = totalHouseholdCollections.add(totalDue);

            statements.add(new HouseholdWaterStatement(
                    statementIdSupplier.get(),
                    billId,
                    reading.consumerId(),
                    reading.householdName(),
                    request.billingPeriodLabel(),
                    request.previousReadingDate(),
                    request.currentReadingDate(),
                    reading.previousReading(),
                    reading.currentReading(),
                    consumption,
                    appliedRate,
                    waterCharge,
                    lines,
                    additionalTotal,
                    totalDue
            ));
        }

        // 8. Owner reconciliation (monetary)
        totalHouseholdCollections = totalHouseholdCollections.setScale(2, RoundingMode.HALF_UP);
        BigDecimal difference = providerBill.providerSubtotal().subtract(totalHouseholdCollections);
        BigDecimal ownerResponsibility;
        BigDecimal excessCollections;
        if (difference.compareTo(BigDecimal.ZERO) >= 0) {
            ownerResponsibility = difference.setScale(2, RoundingMode.HALF_UP);
            excessCollections = ZERO_MONEY;
        } else {
            ownerResponsibility = ZERO_MONEY;
            excessCollections = difference.abs().setScale(2, RoundingMode.HALF_UP);
        }

        WaterReconciliation reconciliation = new WaterReconciliation(
                providerBill.providerSubtotal(),
                totalHouseholdCollections,
                ownerResponsibility,
                excessCollections
        );

        return new WaterBillingCycle(
                billId,
                request.billingPeriodLabel(),
                request.previousReadingDate(),
                request.currentReadingDate(),
                request.mainPreviousReading(),
                request.mainCurrentReading(),
                mainConsumption,
                combinedHouseholdConsumption,
                unaccountedWater,
                exceedsMain,
                appliedRate,
                rateOverridden,
                providerBill,
                chargeAllocations,
                statements,
                reconciliation,
                status,
                finalizedDate
        );
    }

    /**
     * Distributes {@code totalAmount} across {@code participants} with exact centavo rounding
     * so the sum of allocated shares always equals {@code totalAmount}.
     */
    static Map<String, BigDecimal> allocateCharge(
            String description,
            BigDecimal totalAmount,
            AllocationMethod method,
            List<String> participants,
            Map<String, BigDecimal> consumptionByConsumer
    ) {
        BigDecimal normalizedTotal = totalAmount.setScale(2, RoundingMode.HALF_UP);
        long totalCentavos = normalizedTotal.movePointRight(2).longValueExact();
        int count = participants.size();

        if (method == AllocationMethod.EQUAL) {
            long baseCentavos = totalCentavos / count;
            long remainder = totalCentavos % count;

            Map<String, BigDecimal> result = new LinkedHashMap<>();
            for (int i = 0; i < count; i++) {
                long share = baseCentavos + (i < remainder ? 1L : 0L);
                result.put(participants.get(i), BigDecimal.valueOf(share, 2));
            }
            return result;
        }

        // CONSUMPTION_BASED using Largest Remainder Method
        BigDecimal totalWeight = BigDecimal.ZERO;
        for (String consumerId : participants) {
            totalWeight = totalWeight.add(consumptionByConsumer.get(consumerId));
        }
        if (totalWeight.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ValidationException(
                    "Cannot use consumption-based allocation for '" + description
                            + "' because combined consumption among participating households is zero."
            );
        }

        record ShareWork(String consumerId, long floorCentavos, BigDecimal fractionalRemainder) {
        }

        List<ShareWork> works = new ArrayList<>(count);
        long allocatedSum = 0L;
        BigDecimal totalCentavosDecimal = BigDecimal.valueOf(totalCentavos);

        for (String consumerId : participants) {
            BigDecimal weight = consumptionByConsumer.get(consumerId);
            // Use RoundingMode.DOWN so intermediate truncation never inflates floorCentavos above totalCentavos
            BigDecimal exactCentavos = totalCentavosDecimal
                    .multiply(weight)
                    .divide(totalWeight, 12, RoundingMode.DOWN);
            long floorCentavos = exactCentavos.setScale(0, RoundingMode.DOWN).longValueExact();
            BigDecimal fractional = exactCentavos.subtract(BigDecimal.valueOf(floorCentavos));
            works.add(new ShareWork(consumerId, floorCentavos, fractional));
            allocatedSum += floorCentavos;
        }

        long leftoverCentavos = totalCentavos - allocatedSum;

        // Sort copy by largest fractional remainder descending, tie-break deterministically by consumerId
        List<ShareWork> rankedForRemainder = new ArrayList<>(works);
        rankedForRemainder.sort(Comparator
                .comparing(ShareWork::fractionalRemainder, Comparator.reverseOrder())
                .thenComparing(ShareWork::consumerId));

        Map<String, Long> finalCentavos = new LinkedHashMap<>();
        for (ShareWork w : works) {
            finalCentavos.put(w.consumerId(), w.floorCentavos());
        }
        for (int i = 0; i < leftoverCentavos; i++) {
            String recipient = rankedForRemainder.get(i).consumerId();
            finalCentavos.put(recipient, finalCentavos.get(recipient) + 1L);
        }

        Map<String, BigDecimal> result = new LinkedHashMap<>();
        for (String consumerId : participants) {
            result.put(consumerId, BigDecimal.valueOf(finalCentavos.get(consumerId), 2));
        }
        return result;
    }

    private static void validateReadingPair(String meterLabel, BigDecimal previous, BigDecimal current) {
        if (previous == null || current == null) {
            throw new ValidationException(meterLabel + ": both previous and current readings are required.");
        }
        if (previous.compareTo(BigDecimal.ZERO) < 0 || current.compareTo(BigDecimal.ZERO) < 0) {
            throw new ValidationException(meterLabel + ": meter readings cannot be negative.");
        }
        if (current.compareTo(previous) < 0) {
            throw new ValidationException(
                    meterLabel + ": current reading (" + current.stripTrailingZeros().toPlainString()
                            + ") cannot be lower than previous reading ("
                            + previous.stripTrailingZeros().toPlainString() + ")."
            );
        }
    }
}
