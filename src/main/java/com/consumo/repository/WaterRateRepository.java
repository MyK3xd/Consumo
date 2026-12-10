package com.consumo.repository;

import com.consumo.model.WaterRateEntry;

import java.util.List;

/**
 * Storage-agnostic repository contract for water rate history.
 */
public interface WaterRateRepository {

    List<WaterRateEntry> findAll();

    /**
     * Returns the most recently added default water rate entry.
     */
    WaterRateEntry getCurrentDefaultRate();

    String nextId();

    WaterRateEntry save(WaterRateEntry entry);
}
