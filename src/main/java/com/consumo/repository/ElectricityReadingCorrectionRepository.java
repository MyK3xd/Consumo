package com.consumo.repository;

import com.consumo.model.MeterReadingCorrection;

import java.util.List;

/**
 * Repository contract for persisting immutable audit records of manual corrections
 * applied to automatically carried-forward previous electricity meter readings.
 */
public interface ElectricityReadingCorrectionRepository {

    List<MeterReadingCorrection> findAll();

    List<MeterReadingCorrection> findByBillId(String billId);

    List<MeterReadingCorrection> saveAll(List<MeterReadingCorrection> corrections);

    String nextId();
}
