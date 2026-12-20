package com.consumo.service;

import com.consumo.model.AllocationMethod;
import com.consumo.model.ElectricityChargeInput;
import com.consumo.model.ElectricityProviderComponent;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure, UI-independent state holder for draft Electricity billing form selections:
 * <ul>
 *   <li>Defaults {@link ElectricityProviderComponent#SYSTEM_LOSS} as selected for Additional Charges
 *       while keeping all other eligible provider components unselected until chosen by the user.</li>
 *   <li>Never auto-selects {@link ElectricityProviderComponent#SC_DISCOUNT}.</li>
 *   <li>Preserves allocation methods and participant selections across refreshes.</li>
 *   <li>Detects stale/ineligible participants in custom household charges without silent redistribution.</li>
 * </ul>
 */
public final class ElectricityBillingFormState {

    /**
     * Draft sharing configuration for one selectable provider component or custom provider charge.
     */
    public static final class ComponentShareSelection {
        private boolean selected;
        private AllocationMethod allocationMethod = AllocationMethod.CONSUMPTION_BASED;
        private final Map<String, Boolean> participantSelections = new LinkedHashMap<>();

        ComponentShareSelection(boolean selectedByDefault) {
            this.selected = selectedByDefault;
        }

        public boolean isSelected() {
            return selected;
        }

        public void setSelected(boolean selected) {
            this.selected = selected;
        }

        public AllocationMethod getAllocationMethod() {
            return allocationMethod;
        }

        public void setAllocationMethod(AllocationMethod allocationMethod) {
            this.allocationMethod = Objects.requireNonNull(allocationMethod, "AllocationMethod must not be null.");
        }

        public void syncEligibleConsumers(Set<String> eligibleSet) {
            participantSelections.keySet().retainAll(eligibleSet);
            for (String id : eligibleSet) {
                participantSelections.putIfAbsent(id, Boolean.TRUE);
            }
        }

        public boolean isParticipantSelected(String consumerId) {
            if (consumerId == null || consumerId.isBlank()) {
                return false;
            }
            return Boolean.TRUE.equals(participantSelections.get(consumerId.trim()));
        }

        public void setParticipantSelected(String consumerId, boolean selected) {
            if (consumerId == null || consumerId.isBlank()) {
                return;
            }
            participantSelections.put(consumerId.trim(), selected);
        }

        public List<String> getSelectedParticipants(Collection<String> orderedEligibleIds) {
            List<String> selectedIds = new ArrayList<>();
            if (orderedEligibleIds == null) {
                return selectedIds;
            }
            for (String id : orderedEligibleIds) {
                if (isParticipantSelected(id)) {
                    selectedIds.add(id);
                }
            }
            return selectedIds;
        }
    }

    private final Map<ElectricityProviderComponent, ComponentShareSelection> componentSelections =
            new EnumMap<>(ElectricityProviderComponent.class);
    private final List<ProviderBillItem> providerBillItems = new ArrayList<>();
    private final List<ComponentShareSelection> customProviderShareSelections = new ArrayList<>();
    private final List<ElectricityChargeInput> customHouseholdCharges = new ArrayList<>();
    private Set<String> currentEligibleSet = new LinkedHashSet<>();

    public ElectricityBillingFormState() {
        initializeDefaultComponentSelections();
    }

    private void initializeDefaultComponentSelections() {
        componentSelections.clear();
        for (ElectricityProviderComponent comp : ElectricityProviderComponent.values()) {
            if (comp.isEligibleForAdditionalCharge()) {
                componentSelections.put(comp, new ComponentShareSelection(comp.isSelectedByDefault()));
            }
        }
    }

    public void syncEligibleConsumers(Collection<String> eligibleConsumerIds) {
        Set<String> eligibleSet = new LinkedHashSet<>();
        if (eligibleConsumerIds != null) {
            for (String id : eligibleConsumerIds) {
                if (id != null && !id.isBlank()) {
                    eligibleSet.add(id.trim());
                }
            }
        }
        this.currentEligibleSet = eligibleSet;
        for (ComponentShareSelection selection : componentSelections.values()) {
            selection.syncEligibleConsumers(eligibleSet);
        }
        for (ComponentShareSelection selection : customProviderShareSelections) {
            selection.syncEligibleConsumers(eligibleSet);
        }
    }

    public ComponentShareSelection getComponentSelection(ElectricityProviderComponent component) {
        return componentSelections.get(component);
    }

    public void addProviderBillItem(ProviderBillItem item) {
        Objects.requireNonNull(item, "ProviderBillItem must not be null.");
        providerBillItems.add(item);
        ComponentShareSelection share = new ComponentShareSelection(false);
        share.syncEligibleConsumers(currentEligibleSet);
        customProviderShareSelections.add(share);
    }

    public void updateProviderBillItem(int index, ProviderBillItem updated) {
        Objects.requireNonNull(updated, "ProviderBillItem must not be null.");
        providerBillItems.set(index, updated);
        if (updated.type() == ProviderBillItemType.DEDUCTION) {
            customProviderShareSelections.get(index).setSelected(false);
        }
    }

    public void removeProviderBillItem(int index) {
        providerBillItems.remove(index);
        customProviderShareSelections.remove(index);
    }

    public List<ProviderBillItem> getProviderBillItems() {
        return Collections.unmodifiableList(providerBillItems);
    }

    public ComponentShareSelection getCustomProviderShareSelection(int index) {
        return customProviderShareSelections.get(index);
    }

    public void addCustomHouseholdCharge(ElectricityChargeInput charge) {
        Objects.requireNonNull(charge, "ElectricityChargeInput must not be null.");
        customHouseholdCharges.add(charge);
    }

    public void removeCustomHouseholdCharge(int index) {
        customHouseholdCharges.remove(index);
    }

    public List<ElectricityChargeInput> getCustomHouseholdCharges() {
        return Collections.unmodifiableList(customHouseholdCharges);
    }

    public List<String> findIneligibleParticipants(
            ElectricityChargeInput charge,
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

    public void validateCustomHouseholdCharges(Set<String> eligibleConsumerIds) {
        for (ElectricityChargeInput charge : customHouseholdCharges) {
            List<String> stale = findIneligibleParticipants(charge, eligibleConsumerIds);
            if (!stale.isEmpty()) {
                throw new ValidationException(
                        "Household additional charge '" + charge.description()
                                + "' includes household(s) no longer eligible for Electricity billing: "
                                + String.join(", ", stale)
                                + ". Please remove and re-add this charge with valid participants."
                );
            }
        }
    }

    /**
     * Resets draft inputs for a fresh billing cycle: restores System Loss selected by default,
     * deselects all other components, clears custom provider items and custom household charges.
     */
    public void resetForNewCycle(Collection<String> eligibleConsumerIds) {
        providerBillItems.clear();
        customProviderShareSelections.clear();
        customHouseholdCharges.clear();
        initializeDefaultComponentSelections();
        syncEligibleConsumers(eligibleConsumerIds);
    }
}
