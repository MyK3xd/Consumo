package com.consumo.service;

import com.consumo.model.ElectricityBillStatus;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.ElectricityChargeAllocation;
import com.consumo.model.ElectricityChargeInput;
import com.consumo.model.ElectricityProviderComponent;
import com.consumo.model.ElectricityReconciliation;
import com.consumo.model.HouseholdElectricityChargeLine;
import com.consumo.model.HouseholdElectricityStatement;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderElectricityBill;
import com.consumo.model.SubmeterReadingInput;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Pure, stateless electricity billing calculation and validation engine.
 * Reuses {@link ChargeAllocationEngine} for exact-centavo additional charge allocation
 * and meter reading validation.
 */
public final class ElectricityBillingCalculator {

    private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

    private ElectricityBillingCalculator() {
    }

    public static ElectricityBillingCycle calculate(
            ElectricityBillingRequest request,
            BigDecimal defaultRate,
            String billId,
            Supplier<String> statementIdSupplier,
            Supplier<String> chargeIdSupplier,
            ElectricityBillStatus status,
            LocalDate finalizedDate
    ) {
        if (request == null) {
            throw new ValidationException("Electricity billing request is required.");
        }
        if (request.billingPeriodLabel() == null || request.billingPeriodLabel().isBlank()) {
            throw new ValidationException("Billing period label is required (e.g., 2026-12).");
        }
        if (request.previousReadingDate() == null || request.currentReadingDate() == null) {
            throw new ValidationException("Both previous and current reading dates are required.");
        }
        if (request.currentReadingDate().isBefore(request.previousReadingDate())) {
            throw new ValidationException(
                    "Current reading date (" + request.currentReadingDate()
                            + ") cannot be before previous reading date (" + request.previousReadingDate() + ")."
            );
        }

        // 1. Validate and calculate main electricity meter consumption (kWh)
        ChargeAllocationEngine.validateReadingPair(
                "Main electricity meter",
                request.mainPreviousReading(),
                request.mainCurrentReading()
        );
        BigDecimal mainConsumption = request.mainCurrentReading().subtract(request.mainPreviousReading());

        // 2. Validate and calculate individual & combined household consumption (kWh)
        if (request.householdReadings().isEmpty()) {
            throw new ValidationException("At least one household submeter reading is required.");
        }

        Map<String, SubmeterReadingInput> readingsByConsumer = new LinkedHashMap<>();
        Map<String, BigDecimal> consumptionByConsumer = new LinkedHashMap<>();
        BigDecimal combinedHouseholdConsumption = BigDecimal.ZERO;

        for (SubmeterReadingInput reading : request.householdReadings()) {
            if (reading == null) {
                throw new ValidationException("Household reading entry cannot be null.");
            }
            if (readingsByConsumer.containsKey(reading.consumerId())) {
                throw new ValidationException(
                        "Duplicate submeter reading for consumer " + reading.consumerId() + "."
                );
            }
            ChargeAllocationEngine.validateReadingPair(
                    reading.householdName() + " (" + reading.consumerId() + ")",
                    reading.previousReading(),
                    reading.currentReading()
            );
            BigDecimal consumption = reading.currentReading().subtract(reading.previousReading());
            readingsByConsumer.put(reading.consumerId(), reading);
            consumptionByConsumer.put(reading.consumerId(), consumption);
            combinedHouseholdConsumption = combinedHouseholdConsumption.add(consumption);
        }

        // 3. Unaccounted electricity (kWh difference, never automatically charged to households)
        BigDecimal unaccountedElectricity = mainConsumption.subtract(combinedHouseholdConsumption);
        boolean exceedsMain = combinedHouseholdConsumption.compareTo(mainConsumption) > 0;

        // 4. Determine applicable agreed electricity rate (default or cycle override)
        boolean rateOverridden = request.rateOverride() != null;
        BigDecimal appliedRate = rateOverridden ? request.rateOverride() : defaultRate;
        if (appliedRate == null || appliedRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ValidationException("Applicable electricity rate must be greater than zero.");
        }
        appliedRate = appliedRate.setScale(2, RoundingMode.HALF_UP);

        // 5. Validate provider bill
        ProviderElectricityBill providerBill = request.providerBill();
        if (providerBill == null) {
            throw new ValidationException("Electricity provider bill details are required.");
        }

        // 6. Validate and allocate Additional Charges via shared ChargeAllocationEngine
        List<ElectricityChargeAllocation> chargeAllocations = new ArrayList<>();
        Map<String, List<HouseholdElectricityChargeLine>> chargeLinesByConsumer = new LinkedHashMap<>();
        for (String consumerId : readingsByConsumer.keySet()) {
            chargeLinesByConsumer.put(consumerId, new ArrayList<>());
        }

        Set<String> usedSourceKeys = new HashSet<>();
        for (ElectricityChargeInput chargeInput : request.additionalCharges()) {
            if (chargeInput == null) {
                continue;
            }
            if (chargeInput.description().isBlank()) {
                throw new ValidationException("Each additional charge must have a description.");
            }
            if (chargeInput.amount() == null || chargeInput.amount().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ValidationException(
                        "Additional charge '" + chargeInput.description() + "' must have an amount greater than zero."
                );
            }

            // Prevent duplicate allocation of the same provider component or custom provider charge
            String sourceKey = chargeInput.sourceKey();
            if (!sourceKey.isEmpty()) {
                if (!usedSourceKeys.add(sourceKey)) {
                    throw new ValidationException(
                            "Provider bill component '" + chargeInput.description()
                                    + "' has already been allocated in this billing cycle. Duplicate allocation is not allowed."
                    );
                }
                validateProviderSourceAmount(sourceKey, chargeInput, providerBill);
            }

            if (chargeInput.participatingConsumerIds().isEmpty()) {
                throw new ValidationException(
                        "Additional charge '" + chargeInput.description()
                                + "' must have at least one participating household."
                );
            }
            for (String participantId : chargeInput.participatingConsumerIds()) {
                if (!readingsByConsumer.containsKey(participantId)) {
                    throw new ValidationException(
                            "Participating household '" + participantId + "' for charge '"
                                    + chargeInput.description() + "' is not in this billing cycle."
                    );
                }
            }

            BigDecimal normalizedTotal = chargeInput.amount().setScale(2, RoundingMode.HALF_UP);
            Map<String, BigDecimal> allocations = ChargeAllocationEngine.allocateCharge(
                    chargeInput.description(),
                    normalizedTotal,
                    chargeInput.allocationMethod(),
                    chargeInput.participatingConsumerIds(),
                    consumptionByConsumer
            );

            ElectricityChargeAllocation allocation = new ElectricityChargeAllocation(
                    chargeIdSupplier.get(),
                    billId,
                    sourceKey,
                    chargeInput.description(),
                    normalizedTotal,
                    chargeInput.allocationMethod(),
                    chargeInput.providerComponentSource(),
                    allocations
            );
            chargeAllocations.add(allocation);

            for (Map.Entry<String, BigDecimal> entry : allocations.entrySet()) {
                chargeLinesByConsumer.get(entry.getKey())
                        .add(new HouseholdElectricityChargeLine(chargeInput.description(), entry.getValue()));
            }
        }

        // 7. Build concise household electricity statements
        List<HouseholdElectricityStatement> statements = new ArrayList<>();
        BigDecimal totalHouseholdCollections = ZERO_MONEY;

        for (SubmeterReadingInput reading : readingsByConsumer.values()) {
            BigDecimal consumption = consumptionByConsumer.get(reading.consumerId());
            BigDecimal baseCharge = consumption.multiply(appliedRate).setScale(2, RoundingMode.HALF_UP);

            List<HouseholdElectricityChargeLine> lines = chargeLinesByConsumer.get(reading.consumerId());
            BigDecimal additionalTotal = ZERO_MONEY;
            for (HouseholdElectricityChargeLine line : lines) {
                additionalTotal = additionalTotal.add(line.amount());
            }
            additionalTotal = additionalTotal.setScale(2, RoundingMode.HALF_UP);

            BigDecimal finalCharge = baseCharge.add(additionalTotal).setScale(2, RoundingMode.HALF_UP);
            totalHouseholdCollections = totalHouseholdCollections.add(finalCharge);

            statements.add(new HouseholdElectricityStatement(
                    statementIdSupplier.get(),
                    billId,
                    reading.consumerId(),
                    reading.householdName(),
                    request.billingPeriodLabel(),
                    request.previousReadingDate(),
                    request.currentReadingDate(),
                    reading.previousReading(),
                    reading.currentReading(),
                    consumption,
                    appliedRate,
                    baseCharge,
                    lines,
                    additionalTotal,
                    finalCharge
            ));
        }

        // 8. Provider bill reconciliation (monetary — separate from unaccounted kWh)
        totalHouseholdCollections = totalHouseholdCollections.setScale(2, RoundingMode.HALF_UP);
        BigDecimal difference = providerBill.providerSubtotal().subtract(totalHouseholdCollections);
        BigDecimal ownerResponsibility;
        BigDecimal excessCollections;
        if (difference.compareTo(BigDecimal.ZERO) >= 0) {
            ownerResponsibility = difference.setScale(2, RoundingMode.HALF_UP);
            excessCollections = ZERO_MONEY;
        } else {
            ownerResponsibility = ZERO_MONEY;
            excessCollections = difference.abs().setScale(2, RoundingMode.HALF_UP);
        }

        ElectricityReconciliation reconciliation = new ElectricityReconciliation(
                providerBill.providerSubtotal(),
                totalHouseholdCollections,
                ownerResponsibility,
                excessCollections
        );

        return new ElectricityBillingCycle(
                billId,
                request.billingPeriodLabel(),
                request.previousReadingDate(),
                request.currentReadingDate(),
                request.mainPreviousReading(),
                request.mainCurrentReading(),
                mainConsumption,
                combinedHouseholdConsumption,
                unaccountedElectricity,
                exceedsMain,
                appliedRate,
                rateOverridden,
                providerBill,
                chargeAllocations,
                statements,
                reconciliation,
                status,
                finalizedDate
        );
    }

    private static void validateProviderSourceAmount(
            String sourceKey,
            ElectricityChargeInput chargeInput,
            ProviderElectricityBill providerBill
    ) {
        if (sourceKey.startsWith("COMPONENT:")) {
            String enumName = sourceKey.substring("COMPONENT:".length());
            ElectricityProviderComponent component;
            try {
                component = ElectricityProviderComponent.valueOf(enumName);
            } catch (IllegalArgumentException ex) {
                throw new ValidationException("Unknown electricity provider bill component source: " + sourceKey);
            }
            if (!providerBill.isComponentShareableCharge(component)) {
                throw new ValidationException(
                        "Provider bill component '" + component.displayName()
                                + "' is a deduction and cannot be allocated as an Additional Charge."
                );
            }
            BigDecimal recorded = providerBill.amountForComponent(component);
            BigDecimal requested = chargeInput.amount().setScale(2, RoundingMode.HALF_UP);
            if (recorded.compareTo(BigDecimal.ZERO) <= 0) {
                throw new ValidationException(
                        "Cannot allocate '" + component.displayName()
                                + "' because its recorded provider bill amount is zero."
                );
            }
            if (requested.compareTo(recorded) != 0) {
                throw new ValidationException(
                        "Allocated amount for '" + component.displayName() + "' (₱" + requested.toPlainString()
                                + ") must match its recorded provider bill amount (₱" + recorded.toPlainString() + ")."
                );
            }
            return;
        }

        if (sourceKey.startsWith("CUSTOM_PROVIDER:")) {
            int idx;
            try {
                idx = Integer.parseInt(sourceKey.substring("CUSTOM_PROVIDER:".length()));
            } catch (NumberFormatException ex) {
                throw new ValidationException("Invalid custom provider charge source reference: " + sourceKey);
            }
            if (idx < 0 || idx >= providerBill.customItems().size()) {
                throw new ValidationException(
                        "Selected custom provider charge '" + chargeInput.description()
                                + "' no longer exists on the provider bill."
                );
            }
            ProviderBillItem item = providerBill.customItems().get(idx);
            if (item.type() != ProviderBillItemType.CHARGE) {
                throw new ValidationException(
                        "Custom provider deduction '" + item.description()
                                + "' cannot be allocated as an Additional Charge."
                );
            }
            BigDecimal requested = chargeInput.amount().setScale(2, RoundingMode.HALF_UP);
            if (requested.compareTo(item.amount()) != 0) {
                throw new ValidationException(
                        "Allocated amount for '" + item.description() + "' (₱" + requested.toPlainString()
                                + ") must match its recorded provider bill amount (₱" + item.amount().toPlainString() + ")."
                );
            }
        }
    }
}
