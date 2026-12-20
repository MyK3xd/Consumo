package com.consumo.service;

import com.consumo.model.CarriedForwardReadings;
import com.consumo.model.CarriedReading;
import com.consumo.model.Consumer;
import com.consumo.model.ElectricityBillStatus;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.HouseholdElectricityStatement;
import com.consumo.model.MeterReadingCorrection;
import com.consumo.model.MeterReadingCorrectionInput;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityType;
import com.consumo.repository.BillingTransactionCoordinator;
import com.consumo.repository.ElectricityBillingRepository;
import com.consumo.repository.ElectricityReadingCorrectionRepository;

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
 * Coordinates electricity billing previews, immutable finalized snapshot persistence,
 * optional previous-reading carry-forward, manual reading correction recording, and eligible household lookup.
 */
public final class ElectricityBillingService {

    private final ConsumerService consumerService;
    private final UtilityAssignmentService utilityAssignmentService;
    private final ElectricityRateService electricityRateService;
    private final ElectricityBillingRepository billingRepository;
    private final ElectricityReadingCorrectionRepository correctionRepository;
    private final AppSettingsService settingsService;
    private final BillingTransactionCoordinator transactionCoordinator;

    public ElectricityBillingService(
            ConsumerService consumerService,
            UtilityAssignmentService utilityAssignmentService,
            ElectricityRateService electricityRateService,
            ElectricityBillingRepository billingRepository,
            ElectricityReadingCorrectionRepository correctionRepository,
            AppSettingsService settingsService
    ) {
        this(
                consumerService,
                utilityAssignmentService,
                electricityRateService,
                billingRepository,
                correctionRepository,
                settingsService,
                BillingTransactionCoordinator.noOp()
        );
    }

    public ElectricityBillingService(
            ConsumerService consumerService,
            UtilityAssignmentService utilityAssignmentService,
            ElectricityRateService electricityRateService,
            ElectricityBillingRepository billingRepository,
            ElectricityReadingCorrectionRepository correctionRepository,
            AppSettingsService settingsService,
            BillingTransactionCoordinator transactionCoordinator
    ) {
        this.consumerService = Objects.requireNonNull(consumerService, "ConsumerService must not be null.");
        this.utilityAssignmentService = Objects.requireNonNull(
                utilityAssignmentService,
                "UtilityAssignmentService must not be null."
        );
        this.electricityRateService = Objects.requireNonNull(
                electricityRateService,
                "ElectricityRateService must not be null."
        );
        this.billingRepository = Objects.requireNonNull(
                billingRepository,
                "ElectricityBillingRepository must not be null."
        );
        this.correctionRepository = Objects.requireNonNull(
                correctionRepository,
                "ElectricityReadingCorrectionRepository must not be null."
        );
        this.settingsService = Objects.requireNonNull(settingsService, "AppSettingsService must not be null.");
        this.transactionCoordinator = Objects.requireNonNull(
                transactionCoordinator,
                "BillingTransactionCoordinator must not be null."
        );
    }

    /**
     * Returns all ACTIVE consumers that currently have an ACTIVE ELECTRICITY utility assignment.
     */
    public List<Consumer> getEligibleElectricityConsumers() {
        Set<String> activeElectricityConsumerIds = new HashSet<>();
        for (UtilityAssignment assignment : utilityAssignmentService.getAllAssignments()) {
            if (assignment.isActive() && assignment.utilityType() == UtilityType.ELECTRICITY) {
                activeElectricityConsumerIds.add(assignment.consumerId());
            }
        }
        return consumerService.getActiveConsumers().stream()
                .filter(consumer -> activeElectricityConsumerIds.contains(consumer.id()))
                .toList();
    }

    /**
     * Resolves previous electricity meter readings and reading date from the latest finalized
     * electricity billing cycle when automatic carry-forward is enabled in Settings.
     * Excludes DRAFT, CANCELLED, PREVIEW, and incomplete cycles; tracks per-household source bill IDs.
     */
    public CarriedForwardReadings resolveCarriedForwardReadings() {
        if (!settingsService.isAutoFillPreviousReadingsEnabled()) {
            return CarriedForwardReadings.disabled();
        }

        List<ElectricityBillingCycle> finalizedNewestFirst = billingRepository.findAll().stream()
                .filter(this::isValidFinalizedCycle)
                .sorted(Comparator
                        .comparing(ElectricityBillingCycle::currentReadingDate, Comparator.reverseOrder())
                        .thenComparing(ElectricityBillingCycle::finalizedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(ElectricityBillingCycle::billId, Comparator.reverseOrder()))
                .toList();

        if (finalizedNewestFirst.isEmpty()) {
            return CarriedForwardReadings.enabledEmpty();
        }

        ElectricityBillingCycle latest = finalizedNewestFirst.get(0);
        BigDecimal mainPrevious = latest.mainCurrentReading();

        Map<String, BigDecimal> householdReadings = new LinkedHashMap<>();
        Map<String, CarriedReading> householdCarried = new LinkedHashMap<>();
        for (ElectricityBillingCycle cycle : finalizedNewestFirst) {
            for (HouseholdElectricityStatement stmt : cycle.householdStatements()) {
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

    public ElectricityBillingCycle previewBillingCycle(ElectricityBillingRequest request) {
        validateReadingCorrections(request);
        BigDecimal currentDefaultRate = electricityRateService.getCurrentDefaultRate().ratePerKwh();
        AtomicInteger previewStatementSeq = new AtomicInteger(1);
        AtomicInteger previewChargeSeq = new AtomicInteger(1);

        return ElectricityBillingCalculator.calculate(
                request,
                currentDefaultRate,
                "PREVIEW",
                () -> String.format("ES-PREVIEW-%02d", previewStatementSeq.getAndIncrement()),
                () -> String.format("EC-PREVIEW-%02d", previewChargeSeq.getAndIncrement()),
                ElectricityBillStatus.PREVIEW,
                null
        );
    }

    public Optional<ElectricityBillingCycle> findDuplicateFinalizedCycle(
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

    public ElectricityBillingCycle finalizeBillingCycle(ElectricityBillingRequest request) {
        return finalizeBillingCycle(request, LocalDate.now());
    }

    public ElectricityBillingCycle finalizeBillingCycle(ElectricityBillingRequest request, LocalDate finalizedDate) {
        if (finalizedDate == null) {
            throw new ValidationException("Finalized date is required.");
        }
        BigDecimal currentDefaultRate = electricityRateService.getCurrentDefaultRate().ratePerKwh();

        // Validate completely before reserving persistent IDs
        previewBillingCycle(request);

        Optional<ElectricityBillingCycle> duplicate = findDuplicateFinalizedCycle(
                request.billingPeriodLabel(),
                request.previousReadingDate(),
                request.currentReadingDate()
        );
        if (duplicate.isPresent()) {
            ElectricityBillingCycle existing = duplicate.get();
            throw new ValidationException(
                    "A finalized electricity bill (" + existing.billId() + ") already exists for billing period '"
                            + existing.billingPeriodLabel() + "' with reading dates "
                            + existing.previousReadingDate() + " to " + existing.currentReadingDate() + "."
            );
        }

        // Validate all participating households are currently active with an active ELECTRICITY assignment
        Set<String> eligibleIds = new HashSet<>();
        for (Consumer c : getEligibleElectricityConsumers()) {
            eligibleIds.add(c.id());
        }
        for (var reading : request.householdReadings()) {
            if (!eligibleIds.contains(reading.consumerId())) {
                throw new ValidationException(
                        "Household '" + reading.householdName() + "' (" + reading.consumerId()
                                + ") is not currently an active consumer with an active Electricity assignment."
                );
            }
        }

        ElectricityBillingCycle saved = transactionCoordinator.execute(() -> {
            String billId = billingRepository.nextBillId();
            ElectricityBillingCycle finalized = ElectricityBillingCalculator.calculate(
                    request,
                    currentDefaultRate,
                    billId,
                    billingRepository::nextStatementId,
                    billingRepository::nextChargeId,
                    ElectricityBillStatus.FINALIZED,
                    finalizedDate
            );
            ElectricityBillingCycle persisted = billingRepository.save(finalized);

            List<MeterReadingCorrection> toSave = buildCorrectionsToPersist(request, billId, finalizedDate);
            if (!toSave.isEmpty()) {
                correctionRepository.saveAll(toSave);
            }
            return persisted;
        });

        // Remember custom electricity provider item descriptions (descriptions only, never amounts) if enabled
        if (!saved.providerBill().customItems().isEmpty()) {
            List<String> descriptions = saved.providerBill().customItems().stream()
                    .map(ProviderBillItem::description)
                    .toList();
            settingsService.rememberElectricityProviderItemDescriptions(descriptions);
        }

        return saved;
    }

    public List<ElectricityBillingCycle> getAllFinalizedBills() {
        return billingRepository.findAll().stream()
                .filter(c -> c.status() == ElectricityBillStatus.FINALIZED)
                .toList();
    }

    public List<ElectricityBillingCycle> searchFinalizedBills(String query) {
        List<ElectricityBillingCycle> all = billingRepository.findAll().stream()
                .filter(c -> c.status() == ElectricityBillStatus.FINALIZED)
                .sorted(Comparator
                        .comparing(ElectricityBillingCycle::finalizedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(ElectricityBillingCycle::currentReadingDate, Comparator.reverseOrder())
                        .thenComparing(ElectricityBillingCycle::billId, Comparator.reverseOrder()))
                .toList();

        if (query == null || query.isBlank()) {
            return all;
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return all.stream()
                .filter(bill -> bill.billId().toLowerCase(Locale.ROOT).contains(needle)
                        || bill.billingPeriodLabel().toLowerCase(Locale.ROOT).contains(needle)
                        || bill.providerBill().providerName().toLowerCase(Locale.ROOT).contains(needle)
                        || bill.householdStatements().stream().anyMatch(st ->
                                st.householdNameSnapshot().toLowerCase(Locale.ROOT).contains(needle)
                                        || st.consumerId().toLowerCase(Locale.ROOT).contains(needle)))
                .toList();
    }

    public Optional<ElectricityBillingCycle> getBillById(String billId) {
        return billingRepository.findById(billId);
    }

    public List<MeterReadingCorrection> getReadingCorrectionsForBill(String billId) {
        return correctionRepository.findByBillId(billId);
    }

    public List<MeterReadingCorrection> getAllReadingCorrections() {
        return correctionRepository.findAll();
    }

    private boolean isValidFinalizedCycle(ElectricityBillingCycle cycle) {
        return cycle != null
                && cycle.status() == ElectricityBillStatus.FINALIZED
                && cycle.currentReadingDate() != null
                && cycle.mainCurrentReading() != null;
    }

    private static void validateReadingCorrections(ElectricityBillingRequest request) {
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
            ElectricityBillingRequest request,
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
