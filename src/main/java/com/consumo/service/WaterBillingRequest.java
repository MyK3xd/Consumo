package com.consumo.service;

import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Input payload for previewing or finalizing a water billing cycle.
 */
public record WaterBillingRequest(
        String billingPeriodLabel,
        LocalDate previousReadingDate,
        LocalDate currentReadingDate,
        BigDecimal mainPreviousReading,
        BigDecimal mainCurrentReading,
        List<SubmeterReadingInput> householdReadings,
        BigDecimal rateOverride,
        ProviderWaterBill providerBill,
        List<AdditionalChargeInput> additionalCharges,
        List<MeterReadingCorrectionInput> readingCorrections
) {
    public WaterBillingRequest(
            String billingPeriodLabel,
            LocalDate previousReadingDate,
            LocalDate currentReadingDate,
            BigDecimal mainPreviousReading,
            BigDecimal mainCurrentReading,
            List<SubmeterReadingInput> householdReadings,
            BigDecimal rateOverride,
            ProviderWaterBill providerBill,
            List<AdditionalChargeInput> additionalCharges
    ) {
        this(
                billingPeriodLabel,
                previousReadingDate,
                currentReadingDate,
                mainPreviousReading,
                mainCurrentReading,
                householdReadings,
                rateOverride,
                providerBill,
                additionalCharges,
                List.of()
        );
    }

    public WaterBillingRequest {
        householdReadings = householdReadings == null ? List.of() : List.copyOf(householdReadings);
        additionalCharges = additionalCharges == null ? List.of() : List.copyOf(additionalCharges);
        readingCorrections = readingCorrections == null ? List.of() : List.copyOf(readingCorrections);
    }
}
