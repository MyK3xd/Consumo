package com.consumo.repository;

import com.consumo.model.ElectricityBillingCycle;

import java.util.List;
import java.util.Optional;

/**
 * Repository contract for storing and retrieving finalized electricity billing cycle snapshots.
 */
public interface ElectricityBillingRepository {

    List<ElectricityBillingCycle> findAll();

    Optional<ElectricityBillingCycle> findById(String billId);

    ElectricityBillingCycle save(ElectricityBillingCycle cycle);

    String nextBillId();

    String nextStatementId();

    String nextChargeId();
}
