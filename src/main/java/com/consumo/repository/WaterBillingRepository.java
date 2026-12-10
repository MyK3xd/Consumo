package com.consumo.repository;

import com.consumo.model.WaterBillingCycle;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository contract for finalized {@link WaterBillingCycle} snapshots.
 *
 * <p>Finalized water billing cycles are immutable historical records and must never be
 * silently altered when consumer details or future water rates change.</p>
 */
public interface WaterBillingRepository {

    List<WaterBillingCycle> findAll();

    Optional<WaterBillingCycle> findById(String billId);

    String nextBillId();

    String nextStatementId();

    String nextChargeId();

    WaterBillingCycle save(WaterBillingCycle cycle);
}
