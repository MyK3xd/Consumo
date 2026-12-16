package com.consumo.repository;

import com.consumo.model.MeterReadingCorrection;

import java.util.List;

/**
 * Storage-agnostic repository contract for persisted manual corrections made to
 * automatically carried-forward previous meter readings.
 */
public interface WaterReadingCorrectionRepository {

    List<MeterReadingCorrection> findAll();

    List<MeterReadingCorrection> findByBillId(String billId);

    String nextId();

    List<MeterReadingCorrection> saveAll(List<MeterReadingCorrection> corrections);
}
