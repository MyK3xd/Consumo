package com.consumo.service;

import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.CarriedReading;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.repository.BillingTransactionCoordinator;
import com.consumo.repository.WaterBillingRepository;
import com.consumo.repository.WaterReadingCorrectionRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Coordinates water billing previews, finalized snapshot persistence, optional
 * previous-reading carry-forward, manual reading correction recording, and eligible household lookup.
 */
public final class WaterBillingService {

    private final ConsumerService consumerService;
    private final UtilityAssignmentService utilityAssignmentService;
    private final WaterRateService waterRateService;
    private final WaterBillingRepository billingRepository;
    private final WaterReadingCorrectionRepository correctionRepository;
    private final AppSettingsService settingsService;
    private final BillingTransactionCoordinator transactionCoordinator;

    public WaterBillingService(
            ConsumerService consumerService,
            UtilityAssignmentService utilityAssignmentService,
            WaterRateService waterRateService,
            WaterBillingRepository billingRepository,
            WaterReadingCorrectionRepository correctionRepository,
            AppSettingsService settingsService
    ) {
        this(
                consumerService,
                utilityAssignmentService,
                waterRateService,
                billingRepository,
                correctionRepository,
                settingsService,
                BillingTransactionCoordinator.noOp()
        );
    }

    public WaterBillingService(
            ConsumerService consumerService,
            UtilityAssignmentService utilityAssignmentService,
            WaterRateService waterRateService,
            WaterBillingRepository billingRepository,
            WaterReadingCorrectionRepository correctionRepository,
            AppSettingsService settingsService,
            BillingTransactionCoordinator transactionCoordinator
    ) {
        this.consumerService = Objects.requireNonNull(consumerService, "ConsumerService must not be null.");
        this.utilityAssignmentService = Objects.requireNonNull(
                utilityAssignmentService,
                "UtilityAssignmentService must not be null."
        );
        this.waterRateService = Objects.requireNonNull(waterRateService, "WaterRateService must not be null.");
        this.billingRepository = Objects.requireNonNull(billingRepository, "WaterBillingRepository must not be null.");
        this.correctionRepository = Objects.requireNonNull(
                correctionRepository,
                "WaterReadingCorrectionRepository must not be null."
        );
        this.settingsService = Objects.requireNonNull(settingsService, "AppSettingsService must not be null.");
        this.transactionCoordinator = Objects.requireNonNull(
                transactionCoordinator,
                "BillingTransactionCoordinator must not be null."
        );
    }

    /**
     * Returns all ACTIVE consumers that currently have an ACTIVE WATER utility assignment.
     * Loads all utility assignments once to avoid repeated N+1 repository reads.
     */
    public List<Consumer> getEligibleWaterConsumers() {
        Set<String> activeWaterConsumerIds = new HashSet<>();
        for (UtilityAssignment assignment : utilityAssignmentService.getAllAssignments()) {
            if (assignment.isActive() && assignment.utilityType() == UtilityType.WATER) {
                activeWaterConsumerIds.add(assignment.consumerId());
            }
        }
        return consumerService.getActiveConsumers().stream()
                .filter(consumer -> activeWaterConsumerIds.contains(consumer.id()))
                .toList();
    }

    /**
     * Resolves previous meter readings from the latest finalized billing cycle when
     * automatic previous-reading carry-forward is enabled in Settings.
     *
     * <p>Excludes DRAFT, CANCELLED, PREVIEW, and incomplete cycles. Preserves strict
     * household identity by {@code consumerId}, tracks each household's exact originating
     * {@code sourceBillId}, and leaves newly added households absent so an initial reading is required.</p>
     */
    public CarriedForwardReadings resolveCarriedForwardReadings() {
        if (!settingsService.isAutoFillPreviousReadingsEnabled()) {
            return CarriedForwardReadings.disabled();
        }

        List<WaterBillingCycle> finalizedNewestFirst = billingRepository.findAll().stream()
                .filter(this::isValidFinalizedCycle)
                .sorted(Comparator
                        .comparing(WaterBillingCycle::currentReadingDate, Comparator.reverseOrder())
                        .thenComparing(WaterBillingCycle::finalizedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(WaterBillingCycle::billId, Comparator.reverseOrder()))
                .toList();

        if (finalizedNewestFirst.isEmpty()) {
            return CarriedForwardReadings.enabledEmpty();
        }

        WaterBillingCycle latest = finalizedNewestFirst.get(0);
        BigDecimal mainPrevious = latest.mainCurrentReading();

        // Key strictly by consumerId, capturing each household's latest finalized reading AND its exact sourceBillId.
        Map<String, BigDecimal> householdReadings = new LinkedHashMap<>();
        Map<String, CarriedReading> householdCarried = new LinkedHashMap<>();
        for (WaterBillingCycle cycle : finalizedNewestFirst) {
            for (HouseholdWaterStatement stmt : cycle.householdStatements()) {
                if (stmt.consumerId() != null && !stmt.consumerId().isBlank() && stmt.currentReading() != null) {
                    String cid = stmt.consumerId();
                    if (!householdCarried.containsKey(cid)) {
                        householdReadings.put(cid, stmt.currentReading());
                        householdCarried.put(cid, new CarriedReading(
                                stmt.currentReading(),
                                cycle.billId(),
                                cycle.currentReadingDate()
                        ));
                    }
                }
            }
        }

        return new CarriedForwardReadings(
                true,
                latest.billId(),
                latest.currentReadingDate(),
                mainPrevious,
                householdReadings,
                householdCarried
        );
    }

    /**
     * Validates inputs (including any manual previous-reading correction reasons)
     * and computes a non-persisted preview of a water billing cycle.
     */
    public WaterBillingCycle previewBillingCycle(WaterBillingRequest request) {
        validateReadingCorrections(request);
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
     * Checks whether a finalized water bill already exists for the given billing period
     * and reading date range.
     */
    public Optional<WaterBillingCycle> findDuplicateFinalizedCycle(
            String billingPeriodLabel,
            LocalDate previousReadingDate,
            LocalDate currentReadingDate
    ) {
        if (billingPeriodLabel == null || billingPeriodLabel.isBlank()
                || previousReadingDate == null || currentReadingDate == null) {
            return Optional.empty();
        }
        String normalizedPeriod = billingPeriodLabel.trim();
        return getAllFinalizedBills().stream()
                .filter(bill -> bill.billingPeriodLabel().equalsIgnoreCase(normalizedPeriod)
                        && previousReadingDate.equals(bill.previousReadingDate())
                        && currentReadingDate.equals(bill.currentReadingDate()))
                .findFirst();
    }

    /**
     * Validates, calculates, and atomically persists an immutable finalized water billing snapshot
     * along with any manual previous-reading correction records across all affected CSV files.
     */
    public WaterBillingCycle finalizeBillingCycle(WaterBillingRequest request) {
        return finalizeBillingCycle(request, LocalDate.now());
    }

    public WaterBillingCycle finalizeBillingCycle(WaterBillingRequest request, LocalDate finalizedDate) {
        if (finalizedDate == null) {
            throw new ValidationException("Finalized date is required.");
        }
        BigDecimal currentDefaultRate = waterRateService.getCurrentDefaultRate().ratePerCubicMeter();

        // Validate completely (including correction reasons) before reserving persistent IDs
        previewBillingCycle(request);

        Optional<WaterBillingCycle> duplicate = findDuplicateFinalizedCycle(
                request.billingPeriodLabel(),
                request.previousReadingDate(),
                request.currentReadingDate()
        );
        if (duplicate.isPresent()) {
            WaterBillingCycle existing = duplicate.get();
            throw new ValidationException(
                    "A finalized water bill (" + existing.billId() + ") already exists for billing period '"
                            + existing.billingPeriodLabel() + "' with reading dates "
                            + existing.previousReadingDate() + " to " + existing.currentReadingDate() + "."
            );
        }

        WaterBillingCycle saved = transactionCoordinator.execute(() -> {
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
            WaterBillingCycle persisted = billingRepository.save(finalized);

            List<MeterReadingCorrection> toSave = buildCorrectionsToPersist(request, billId, finalizedDate);
            if (!toSave.isEmpty()) {
                correctionRepository.saveAll(toSave);
            }
            return persisted;
        });

        // Remember custom provider bill item descriptions (descriptions only, never amounts) if enabled
        if (!saved.providerBill().customItems().isEmpty()) {
            List<String> descriptions = saved.providerBill().customItems().stream()
                    .map(ProviderBillItem::description)
                    .toList();
            settingsService.rememberProviderItemDescriptions(descriptions);
        }

        return saved;
    }

    public List<WaterBillingCycle> getAllFinalizedBills() {
        return billingRepository.findAll().stream()
                .filter(c -> c.status() == WaterBillStatus.FINALIZED)
                .toList();
    }

    /**
     * Returns finalized billing cycles ordered newest-first, optionally filtered by
     * bill ID, billing period, or participating household name/ID snapshot.
     */
    public List<WaterBillingCycle> searchFinalizedBills(String query) {
        List<WaterBillingCycle> all = billingRepository.findAll().stream()
                .filter(c -> c.status() == WaterBillStatus.FINALIZED)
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

    public List<MeterReadingCorrection> getReadingCorrectionsForBill(String billId) {
        return correctionRepository.findByBillId(billId);
    }

    public List<MeterReadingCorrection> getAllReadingCorrections() {
        return correctionRepository.findAll();
    }

    private boolean isValidFinalizedCycle(WaterBillingCycle cycle) {
        return cycle != null
                && cycle.status() == WaterBillStatus.FINALIZED
                && cycle.currentReadingDate() != null
                && cycle.mainCurrentReading() != null;
    }

    private static void validateReadingCorrections(WaterBillingRequest request) {
        if (request == null || request.readingCorrections().isEmpty()) {
            return;
        }
        for (MeterReadingCorrectionInput c : request.readingCorrections()) {
            if (c == null) {
                continue;
            }
            if (c.originalAutoFilledReading().compareTo(BigDecimal.ZERO) < 0
                    || c.correctedPreviousReading().compareTo(BigDecimal.ZERO) < 0) {
                throw new ValidationException("Meter readings in a manual correction cannot be negative.");
            }
            // Only require a reason when the value was actually changed from the auto-filled reading.
            if (c.correctedPreviousReading().compareTo(c.originalAutoFilledReading()) != 0
                    && (c.reason() == null || c.reason().isBlank())) {
                String label = c.meterLabel().isBlank() ? c.meterType() : c.meterLabel();
                throw new ValidationException(
                        "A reason is required when manually correcting the auto-filled previous reading for "
                                + label + "."
                );
            }
        }
    }

    private List<MeterReadingCorrection> buildCorrectionsToPersist(
            WaterBillingRequest request,
            String billId,
            LocalDate recordedDate
    ) {
        List<MeterReadingCorrection> list = new ArrayList<>();
        for (MeterReadingCorrectionInput input : request.readingCorrections()) {
            if (input == null) {
                continue;
            }
            if (input.correctedPreviousReading().compareTo(input.originalAutoFilledReading()) == 0) {
                continue;
            }
            String label = input.meterLabel().isBlank() ? input.meterType() : input.meterLabel();
            list.add(new MeterReadingCorrection(
                    correctionRepository.nextId(),
                    billId,
                    input.sourceBillId(),
                    input.meterType(),
                    input.consumerId(),
                    label,
                    input.originalAutoFilledReading(),
                    input.correctedPreviousReading(),
                    input.reason(),
                    recordedDate
            ));
        }
        return list;
    }
}
