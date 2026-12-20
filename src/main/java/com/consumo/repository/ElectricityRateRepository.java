package com.consumo.repository;

import com.consumo.model.ElectricityRateEntry;

import java.util.List;

/**
 * Repository contract for storing and retrieving configurable agreed electricity rates and rate history.
 */
public interface ElectricityRateRepository {

    List<ElectricityRateEntry> findAll();

    /**
     * Returns the latest configured default electricity rate per kWh,
     * seeding the initial agreed rate (₱15.77/kWh) if no history exists yet.
     */
    ElectricityRateEntry getCurrentDefaultRate();

    ElectricityRateEntry save(ElectricityRateEntry entry);

    String nextId();
}
