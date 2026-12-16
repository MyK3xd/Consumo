package com.consumo.repository;

import java.util.function.Supplier;

/**
 * Storage-agnostic coordinator ensuring multi-file persistence operations (such as
 * finalizing a water billing cycle together with its statements, charge allocations,
 * and manual reading corrections) either succeed completely or roll back cleanly.
 */
@FunctionalInterface
public interface BillingTransactionCoordinator {

    <T> T execute(Supplier<T> operation);

    static BillingTransactionCoordinator noOp() {
        return Supplier::get;
    }
}
