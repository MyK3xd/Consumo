package com.consumo.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Captures a user's manual correction to an automatically carried-forward previous meter reading.
 */
public record MeterReadingCorrectionInput(
        String sourceBillId,
        String meterType,
        String consumerId,
        String meterLabel,
        BigDecimal originalAutoFilledReading,
        BigDecimal correctedPreviousReading,
        String reason
) {
    public static final String METER_MAIN = "MAIN";
    public static final String METER_SUBMETER = "SUBMETER";

    public MeterReadingCorrectionInput {
        sourceBillId = sourceBillId == null ? "" : sourceBillId.trim();
        if (meterType == null || (!meterType.equals(METER_MAIN) && !meterType.equals(METER_SUBMETER))) {
            throw new IllegalArgumentException("Meter type must be MAIN or SUBMETER.");
        }
        consumerId = consumerId == null ? "" : consumerId.trim();
        meterLabel = meterLabel == null ? "" : meterLabel.trim();
        Objects.requireNonNull(originalAutoFilledReading, "Original auto-filled reading must not be null.");
        Objects.requireNonNull(correctedPreviousReading, "Corrected previous reading must not be null.");
        reason = reason == null ? "" : reason.trim();
    }
}
