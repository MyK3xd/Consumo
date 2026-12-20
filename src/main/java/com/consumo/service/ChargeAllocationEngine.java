package com.consumo.service;

import com.consumo.model.AllocationMethod;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared meter reading validation and exact-centavo additional-charge allocation engine
 * used across both Water and Electricity billing calculators.
 *
 * <p>Uses Largest Remainder Method with {@link RoundingMode#DOWN} intermediate truncation
 * so allocated amounts are always non-negative and sum strictly to the normalized charge.</p>
 */
public final class ChargeAllocationEngine {

    private ChargeAllocationEngine() {
    }

    /**
     * Validates a meter's previous and current readings (required, non-negative, non-decreasing).
     */
    public static void validateReadingPair(String meterLabel, BigDecimal previous, BigDecimal current) {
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

    /**
     * Distributes {@code totalAmount} across {@code participants} with exact centavo rounding
     * so the sum of allocated shares always equals {@code totalAmount}.
     */
    public static Map<String, BigDecimal> allocateCharge(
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
}
