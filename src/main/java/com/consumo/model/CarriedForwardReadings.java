package com.consumo.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Result of resolving previous water meter readings for carry-forward into a new billing cycle.
 *
 * <p>Readings are keyed strictly by {@code consumerId} so household identity is always preserved.
 * Each household's entry retains its exact originating {@code sourceBillId} even if a household
 * skipped one or more billing cycles.</p>
 */
public record CarriedForwardReadings(
        boolean autoFillEnabled,
        String sourceBillId,
        LocalDate latestReadingDate,
        BigDecimal mainMeterPreviousReading,
        Map<String, BigDecimal> householdPreviousReadings,
        Map<String, CarriedReading> householdCarriedReadings
) {
    public CarriedForwardReadings(
            boolean autoFillEnabled,
            String sourceBillId,
            LocalDate latestReadingDate,
            BigDecimal mainMeterPreviousReading,
            Map<String, BigDecimal> householdPreviousReadings
    ) {
        this(
                autoFillEnabled,
                sourceBillId,
                latestReadingDate,
                mainMeterPreviousReading,
                householdPreviousReadings,
                buildCarriedMapFromValues(householdPreviousReadings, sourceBillId, latestReadingDate)
        );
    }

    public CarriedForwardReadings {
        Map<String, CarriedReading> carriedCopy = new LinkedHashMap<>();
        if (householdCarriedReadings != null) {
            for (Map.Entry<String, CarriedReading> entry : householdCarriedReadings.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    carriedCopy.put(entry.getKey().trim(), entry.getValue());
                }
            }
        }
        householdCarriedReadings = Collections.unmodifiableMap(carriedCopy);

        Map<String, BigDecimal> valuesCopy = new LinkedHashMap<>();
        if (!carriedCopy.isEmpty()) {
            for (Map.Entry<String, CarriedReading> entry : carriedCopy.entrySet()) {
                valuesCopy.put(entry.getKey(), entry.getValue().reading());
            }
        } else if (householdPreviousReadings != null) {
            for (Map.Entry<String, BigDecimal> entry : householdPreviousReadings.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    valuesCopy.put(entry.getKey().trim(), entry.getValue());
                }
            }
        }
        householdPreviousReadings = Collections.unmodifiableMap(valuesCopy);
    }

    public static CarriedForwardReadings disabled() {
        return new CarriedForwardReadings(false, null, null, null, Map.of(), Map.of());
    }

    public static CarriedForwardReadings enabledEmpty() {
        return new CarriedForwardReadings(true, null, null, null, Map.of(), Map.of());
    }

    public Optional<BigDecimal> mainMeterReading() {
        return Optional.ofNullable(mainMeterPreviousReading);
    }

    /**
     * Returns the previous reading date carried forward from the latest finalized billing cycle
     * (that cycle's current reading date), or empty if auto-fill is disabled or no finalized cycle exists.
     */
    public Optional<LocalDate> previousReadingDate() {
        return autoFillEnabled ? Optional.ofNullable(latestReadingDate) : Optional.empty();
    }

    public Optional<BigDecimal> readingForConsumer(String consumerId) {
        if (consumerId == null || consumerId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(householdPreviousReadings.get(consumerId.trim()));
    }

    public Optional<CarriedReading> carriedReadingForConsumer(String consumerId) {
        if (consumerId == null || consumerId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(householdCarriedReadings.get(consumerId.trim()));
    }

    public Optional<String> sourceBillIdForConsumer(String consumerId) {
        return carriedReadingForConsumer(consumerId).map(CarriedReading::sourceBillId);
    }

    private static Map<String, CarriedReading> buildCarriedMapFromValues(
            Map<String, BigDecimal> values,
            String defaultSourceBillId,
            LocalDate defaultDate
    ) {
        if (values == null || values.isEmpty() || defaultSourceBillId == null || defaultSourceBillId.isBlank()) {
            return Map.of();
        }
        Map<String, CarriedReading> map = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal> entry : values.entrySet()) {
            if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                map.put(entry.getKey().trim(), new CarriedReading(entry.getValue(), defaultSourceBillId, defaultDate));
            }
        }
        return map;
    }
}
