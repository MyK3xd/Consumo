package com.consumo.service;

import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.ProviderBillItem;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure, UI-independent state holder for draft water billing form selections:
 * <ul>
 *   <li>Preserves Environmental Charge participant selections across page refreshes (M4).</li>
 *   <li>Detects stale/ineligible participants in custom additional charges without
 *       silently redistributing charges to remaining households (M3).</li>
 * </ul>
 */
public final class WaterBillingFormState {

    private final Map<String, Boolean> envParticipantSelections = new LinkedHashMap<>();
    private final List<AdditionalChargeInput> customCharges = new ArrayList<>();
    private final List<ProviderBillItem> providerBillItems = new ArrayList<>();

    /**
     * Synchronizes Environmental Charge participant selections with the current eligible
     * Water consumer IDs: preserves existing selections, removes ineligible consumers,
     * and defaults newly eligible consumers to selected ({@code true}).
     */
    public void syncEligibleConsumers(Collection<String> eligibleConsumerIds) {
        Set<String> eligibleSet = new LinkedHashSet<>();
        if (eligibleConsumerIds != null) {
            for (String id : eligibleConsumerIds) {
                if (id != null && !id.isBlank()) {
                    eligibleSet.add(id.trim());
                }
            }
        }

        // Remove consumers that are no longer eligible
        envParticipantSelections.keySet().retainAll(eligibleSet);

        // Preserve existing selections and default newly eligible households to selected
        for (String id : eligibleSet) {
            envParticipantSelections.putIfAbsent(id, Boolean.TRUE);
        }
    }

    public boolean isEnvParticipantSelected(String consumerId) {
        if (consumerId == null || consumerId.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(envParticipantSelections.get(consumerId.trim()));
    }

    public void setEnvParticipantSelected(String consumerId, boolean selected) {
        if (consumerId == null || consumerId.isBlank()) {
            return;
        }
        envParticipantSelections.put(consumerId.trim(), selected);
    }

    public List<String> getSelectedEnvParticipants(Collection<String> orderedEligibleIds) {
        List<String> selected = new ArrayList<>();
        if (orderedEligibleIds == null) {
            return selected;
        }
        for (String id : orderedEligibleIds) {
            if (isEnvParticipantSelected(id)) {
                selected.add(id);
            }
        }
        return selected;
    }

    public void addCustomCharge(AdditionalChargeInput charge) {
        Objects.requireNonNull(charge, "AdditionalChargeInput must not be null.");
        customCharges.add(charge);
    }

    public void removeCustomCharge(int index) {
        customCharges.remove(index);
    }

    public List<AdditionalChargeInput> getCustomCharges() {
        return Collections.unmodifiableList(customCharges);
    }

    public void clearCustomCharges() {
        customCharges.clear();
    }

    public void addProviderBillItem(ProviderBillItem item) {
        Objects.requireNonNull(item, "ProviderBillItem must not be null.");
        providerBillItems.add(item);
    }

    public void updateProviderBillItem(int index, ProviderBillItem updated) {
        Objects.requireNonNull(updated, "ProviderBillItem must not be null.");
        providerBillItems.set(index, updated);
    }

    public void removeProviderBillItem(int index) {
        providerBillItems.remove(index);
    }

    public List<ProviderBillItem> getProviderBillItems() {
        return Collections.unmodifiableList(providerBillItems);
    }

    public void clearProviderBillItems() {
        providerBillItems.clear();
    }

    /**
     * Returns any participant consumer IDs on {@code charge} that are no longer in
     * {@code eligibleConsumerIds}. Does NOT silently remove or redistribute them.
     */
    public List<String> findIneligibleParticipants(
            AdditionalChargeInput charge,
            Set<String> eligibleConsumerIds
    ) {
        if (charge == null || eligibleConsumerIds == null) {
            return List.of();
        }
        List<String> stale = new ArrayList<>();
        for (String participantId : charge.participatingConsumerIds()) {
            if (!eligibleConsumerIds.contains(participantId)) {
                stale.add(participantId);
            }
        }
        return stale;
    }

    /**
     * Validates that no custom additional charge contains ineligible participants.
     * Throws {@link ValidationException} with actionable user feedback if any stale
     * participants exist, preventing silent redistribution.
     */
    public void validateCustomCharges(Set<String> eligibleConsumerIds) {
        for (AdditionalChargeInput charge : customCharges) {
            List<String> stale = findIneligibleParticipants(charge, eligibleConsumerIds);
            if (!stale.isEmpty()) {
                throw new ValidationException(
                        "Additional charge '" + charge.description()
                                + "' includes household(s) no longer eligible for Water billing: "
                                + String.join(", ", stale)
                                + ". Please remove and re-add this charge with valid participants."
                );
            }
        }
    }

    /**
     * Resets draft custom charges for a fresh billing cycle while keeping eligible
     * Environmental Charge participant defaults clean.
     */
    public void resetForNewCycle(Collection<String> eligibleConsumerIds) {
        customCharges.clear();
        providerBillItems.clear();
        envParticipantSelections.clear();
        syncEligibleConsumers(eligibleConsumerIds);
    }
}
