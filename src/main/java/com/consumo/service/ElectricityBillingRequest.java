package com.consumo.service;

import com.consumo.model.ElectricityChargeInput;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderElectricityBill;
import com.consumo.model.SubmeterReadingInput;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Input payload passed from the UI or tests to {@link ElectricityBillingService}
 * to preview or finalize an electricity billing cycle.
 */
public record ElectricityBillingRequest(
        String billingPeriodLabel,
        LocalDate previousReadingDate,
        LocalDate currentReadingDate,
        BigDecimal mainPreviousReading,
        BigDecimal mainCurrentReading,
        List<SubmeterReadingInput> householdReadings,
        BigDecimal rateOverride,
        ProviderElectricityBill providerBill,
        List<ElectricityChargeInput> additionalCharges,
        List<MeterReadingCorrectionInput> readingCorrections
) {
    public ElectricityBillingRequest(
            String billingPeriodLabel,
            LocalDate previousReadingDate,
            LocalDate currentReadingDate,
            BigDecimal mainPreviousReading,
            BigDecimal mainCurrentReading,
            List<SubmeterReadingInput> householdReadings,
            BigDecimal rateOverride,
            ProviderElectricityBill providerBill,
            List<ElectricityChargeInput> additionalCharges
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

    public ElectricityBillingRequest {
        billingPeriodLabel = billingPeriodLabel == null ? "" : billingPeriodLabel.trim();
        householdReadings = householdReadings == null ? List.of() : List.copyOf(householdReadings);
        additionalCharges = additionalCharges == null ? List.of() : List.copyOf(additionalCharges);
        readingCorrections = readingCorrections == null ? List.of() : List.copyOf(readingCorrections);
    }
}
