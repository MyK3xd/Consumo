package com.consumo.service;

import com.consumo.model.Consumer;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.repository.WaterBillingRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Coordinates water billing previews, finalized snapshot persistence, and eligible household lookup.
 */
public final class WaterBillingService {

    private final ConsumerService consumerService;
    private final UtilityAssignmentService utilityAssignmentService;
    private final WaterRateService waterRateService;
    private final WaterBillingRepository billingRepository;

    public WaterBillingService(
            ConsumerService consumerService,
            UtilityAssignmentService utilityAssignmentService,
            WaterRateService waterRateService,
            WaterBillingRepository billingRepository
    ) {
        this.consumerService = Objects.requireNonNull(consumerService, "ConsumerService must not be null.");
        this.utilityAssignmentService = Objects.requireNonNull(
                utilityAssignmentService,
                "UtilityAssignmentService must not be null."
        );
        this.waterRateService = Objects.requireNonNull(waterRateService, "WaterRateService must not be null.");
        this.billingRepository = Objects.requireNonNull(billingRepository, "WaterBillingRepository must not be null.");
    }

    /**
     * Returns all ACTIVE consumers that currently have an ACTIVE WATER utility assignment.
     */
    public List<Consumer> getEligibleWaterConsumers() {
        return consumerService.getActiveConsumers().stream()
                .filter(consumer -> utilityAssignmentService.getActiveAssignmentsForConsumer(consumer.id())
                        .stream()
                        .anyMatch(a -> a.utilityType() == UtilityType.WATER))
                .toList();
    }

    /**
     * Validates inputs and computes a non-persisted preview of a water billing cycle.
     */
    public WaterBillingCycle previewBillingCycle(WaterBillingRequest request) {
        BigDecimal currentDefaultRate = waterRateService.getCurrentDefaultRate().ratePerCubicMeter();
        AtomicInteger previewStatementSeq = new AtomicInteger(1);
        AtomicInteger previewChargeSeq = new AtomicInteger(1);

        return WaterBillingCalculator.calculate(
                request,
                currentDefaultRate,
                "PREVIEW",
                () -> String.format("WS-PREVIEW-%02d", previewStatementSeq.getAndIncrement()),
                () -> String.format("AC-PREVIEW-%02d", previewChargeSeq.getAndIncrement()),
                WaterBillStatus.PREVIEW,
                null
        );
    }

    /**
     * Validates, calculates, and persists an immutable finalized water billing snapshot.
     */
    public WaterBillingCycle finalizeBillingCycle(WaterBillingRequest request) {
        return finalizeBillingCycle(request, LocalDate.now());
    }

    public WaterBillingCycle finalizeBillingCycle(WaterBillingRequest request, LocalDate finalizedDate) {
        if (finalizedDate == null) {
            throw new ValidationException("Finalized date is required.");
        }
        BigDecimal currentDefaultRate = waterRateService.getCurrentDefaultRate().ratePerCubicMeter();

        // Validate completely before reserving persistent IDs
        previewBillingCycle(request);

        String billId = billingRepository.nextBillId();
        WaterBillingCycle finalized = WaterBillingCalculator.calculate(
                request,
                currentDefaultRate,
                billId,
                billingRepository::nextStatementId,
                billingRepository::nextChargeId,
                WaterBillStatus.FINALIZED,
                finalizedDate
        );
        return billingRepository.save(finalized);
    }

    public List<WaterBillingCycle> getAllFinalizedBills() {
        return billingRepository.findAll();
    }

    /**
     * Returns finalized billing cycles ordered newest-first, optionally filtered by
     * bill ID, billing period, or participating household name/ID snapshot.
     */
    public List<WaterBillingCycle> searchFinalizedBills(String query) {
        List<WaterBillingCycle> all = billingRepository.findAll().stream()
                .sorted(Comparator
                        .comparing(WaterBillingCycle::finalizedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(WaterBillingCycle::currentReadingDate, Comparator.reverseOrder())
                        .thenComparing(WaterBillingCycle::billId, Comparator.reverseOrder()))
                .toList();

        if (query == null || query.isBlank()) {
            return all;
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return all.stream()
                .filter(bill -> bill.billId().toLowerCase(Locale.ROOT).contains(needle)
                        || bill.billingPeriodLabel().toLowerCase(Locale.ROOT).contains(needle)
                        || bill.householdStatements().stream().anyMatch(st ->
                                st.householdNameSnapshot().toLowerCase(Locale.ROOT).contains(needle)
                                        || st.consumerId().toLowerCase(Locale.ROOT).contains(needle)))
                .toList();
    }

    public Optional<WaterBillingCycle> getBillById(String billId) {
        return billingRepository.findById(billId);
    }
}
