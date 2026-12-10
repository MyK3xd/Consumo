package com.consumo.service;

import com.consumo.model.WaterRateEntry;
import com.consumo.repository.WaterRateRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Manages the configurable default water rate and preserves full rate change history.
 */
public final class WaterRateService {

    private final WaterRateRepository rateRepository;

    public WaterRateService(WaterRateRepository rateRepository) {
        this.rateRepository = Objects.requireNonNull(rateRepository, "WaterRateRepository must not be null.");
    }

    public WaterRateEntry getCurrentDefaultRate() {
        return rateRepository.getCurrentDefaultRate();
    }

    public List<WaterRateEntry> getRateHistory() {
        return rateRepository.findAll();
    }

    public WaterRateEntry updateDefaultRate(BigDecimal newRate, LocalDate effectiveDate, String notes) {
        if (newRate == null || newRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ValidationException("Water rate must be greater than zero.");
        }
        if (effectiveDate == null) {
            throw new ValidationException("Effective date is required.");
        }
        String nextId = rateRepository.nextId();
        WaterRateEntry entry = new WaterRateEntry(nextId, newRate, effectiveDate, notes);
        return rateRepository.save(entry);
    }
}
