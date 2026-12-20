package com.consumo.service;

import com.consumo.model.ElectricityRateEntry;
import com.consumo.repository.ElectricityRateRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Manages the configurable agreed electricity rate per kWh (initial ₱15.77/kWh)
 * and preserves full rate change history without altering previously finalized bills.
 */
public final class ElectricityRateService {

    private final ElectricityRateRepository rateRepository;

    public ElectricityRateService(ElectricityRateRepository rateRepository) {
        this.rateRepository = Objects.requireNonNull(rateRepository, "ElectricityRateRepository must not be null.");
    }

    public ElectricityRateEntry getCurrentDefaultRate() {
        return rateRepository.getCurrentDefaultRate();
    }

    public List<ElectricityRateEntry> getRateHistory() {
        return rateRepository.findAll();
    }

    public ElectricityRateEntry updateDefaultRate(BigDecimal newRate, LocalDate effectiveDate, String notes) {
        if (newRate == null || newRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ValidationException("Electricity rate must be greater than zero.");
        }
        if (effectiveDate == null) {
            throw new ValidationException("Effective date is required.");
        }
        String nextId = rateRepository.nextId();
        ElectricityRateEntry entry = new ElectricityRateEntry(nextId, newRate, effectiveDate, notes);
        return rateRepository.save(entry);
    }
}
