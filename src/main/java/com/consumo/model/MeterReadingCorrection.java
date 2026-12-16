package com.consumo.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable persisted audit record of a manual correction made to an automatically
 * populated previous meter reading when creating a new water billing cycle.
 *
 * <p>Stored alongside the new billing cycle without modifying the original finalized cycle.</p>
 */
public record MeterReadingCorrection(
        String correctionId,
        String billId,
        String sourceBillId,
        String meterType,
        String consumerId,
        String meterLabel,
        BigDecimal originalAutoFilledReading,
        BigDecimal correctedPreviousReading,
        String reason,
        LocalDate recordedDate
) {
    public MeterReadingCorrection {
        if (correctionId == null || correctionId.isBlank()) {
            throw new IllegalArgumentException("Correction ID must not be blank.");
        }
        if (billId == null || billId.isBlank()) {
            throw new IllegalArgumentException("Bill ID must not be blank.");
        }
        sourceBillId = sourceBillId == null ? "" : sourceBillId.trim();
        if (meterType == null || (!meterType.equals(MeterReadingCorrectionInput.METER_MAIN)
                && !meterType.equals(MeterReadingCorrectionInput.METER_SUBMETER))) {
            throw new IllegalArgumentException("Meter type must be MAIN or SUBMETER.");
        }
        consumerId = consumerId == null ? "" : consumerId.trim();
        if (meterLabel == null || meterLabel.isBlank()) {
            throw new IllegalArgumentException("Meter label must not be blank.");
        }
        Objects.requireNonNull(originalAutoFilledReading, "Original auto-filled reading must not be null.");
        Objects.requireNonNull(correctedPreviousReading, "Corrected previous reading must not be null.");
        if (originalAutoFilledReading.compareTo(BigDecimal.ZERO) < 0
                || correctedPreviousReading.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Meter readings in a correction cannot be negative.");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Correction reason must not be blank.");
        }
        Objects.requireNonNull(recordedDate, "Recorded date must not be null.");

        correctionId = correctionId.trim();
        billId = billId.trim();
        meterLabel = meterLabel.trim();
        reason = reason.trim();
    }
}
