package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.Consumer;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillingCycle;
import com.consumo.model.WaterRateEntry;
import com.consumo.storage.StorageConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaterBillingTest {

    @TempDir
    Path tempDir;

    @Test
    void calculatesMainAndSubmeterConsumptionUnaccountedWaterAndDefaultRateCharges() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        // Initial default rate must be ₱55.00
        assertEquals(new BigDecimal("55.00"), context.getWaterRateService().getCurrentDefaultRate().ratePerCubicMeter());

        WaterBillingRequest request = new WaterBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("1000"),
                new BigDecimal("1025"), // Main = 25 m³
                List.of(
                        new SubmeterReadingInput("C001", "Household A", new BigDecimal("100"), new BigDecimal("108")), // 8 m³
                        new SubmeterReadingInput("C002", "Household B", new BigDecimal("200"), new BigDecimal("206")), // 6 m³
                        new SubmeterReadingInput("C003", "Household C", new BigDecimal("300"), new BigDecimal("305"))  // 5 m³
                ),
                null, // Use default ₱55.00
                new ProviderWaterBill(
                        new BigDecimal("1200.00"),
                        new BigDecimal("240.00"),
                        new BigDecimal("50.00"),
                        new BigDecimal("1550.00")
                ),
                List.of() // No additional charges enabled
        );

        WaterBillingCycle cycle = context.getWaterBillingService().previewBillingCycle(request);

        assertEquals(0, new BigDecimal("25").compareTo(cycle.mainConsumption()));
        assertEquals(0, new BigDecimal("19").compareTo(cycle.combinedHouseholdConsumption()));
        assertEquals(0, new BigDecimal("6").compareTo(cycle.unaccountedWater()));
        assertFalse(cycle.householdConsumptionExceedsMain());
        assertEquals(new BigDecimal("55.00"), cycle.appliedRate());
        assertFalse(cycle.rateOverridden());

        // Household water charges: 8*55=440, 6*55=330, 5*55=275 => Total = 1045.00
        assertEquals(new BigDecimal("440.00"), cycle.householdStatements().get(0).waterCharge());
        assertEquals(new BigDecimal("330.00"), cycle.householdStatements().get(1).waterCharge());
        assertEquals(new BigDecimal("275.00"), cycle.householdStatements().get(2).waterCharge());
        assertTrue(cycle.householdStatements().get(0).additionalCharges().isEmpty());

        // Owner reconciliation: 1550.00 - 1045.00 = 505.00
        assertEquals(new BigDecimal("1045.00"), cycle.reconciliation().totalHouseholdCollections());
        assertEquals(new BigDecimal("505.00"), cycle.reconciliation().ownerRemainingResponsibility());
        assertEquals(new BigDecimal("0.00"), cycle.reconciliation().excessCollections());
    }

    @Test
    void rejectsNegativeAndBackwardReadingsAndFlagsHouseholdConsumptionExceedingMain() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        ProviderWaterBill provider = new ProviderWaterBill(
                new BigDecimal("500.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("500.00")
        );

        // Negative main reading
        WaterBillingRequest negativeMain = new WaterBillingRequest(
                "2026-12", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1),
                new BigDecimal("-5"), new BigDecimal("10"),
                List.of(new SubmeterReadingInput("C001", "Household A", BigDecimal.ZERO, new BigDecimal("5"))),
                null, provider, List.of()
        );
        assertThrows(ValidationException.class, () -> context.getWaterBillingService().previewBillingCycle(negativeMain));

        // Backward submeter reading (current < previous)
        WaterBillingRequest backwardSub = new WaterBillingRequest(
                "2026-12", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1),
                new BigDecimal("100"), new BigDecimal("120"),
                List.of(new SubmeterReadingInput("C001", "Household A", new BigDecimal("50"), new BigDecimal("45"))),
                null, provider, List.of()
        );
        assertThrows(ValidationException.class, () -> context.getWaterBillingService().previewBillingCycle(backwardSub));

        // Combined household consumption (15 m³) exceeds main meter consumption (10 m³) -> flagged, not silently corrected
        WaterBillingRequest exceedsMain = new WaterBillingRequest(
                "2026-12", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1),
                new BigDecimal("100"), new BigDecimal("110"), // Main = 10 m³
                List.of(
                        new SubmeterReadingInput("C001", "Household A", new BigDecimal("10"), new BigDecimal("18")), // 8
                        new SubmeterReadingInput("C002", "Household B", new BigDecimal("20"), new BigDecimal("27"))  // 7
                ),
                null, provider, List.of()
        );
        WaterBillingCycle flagged = context.getWaterBillingService().previewBillingCycle(exceedsMain);
        assertTrue(flagged.householdConsumptionExceedsMain());
        assertEquals(0, new BigDecimal("-5").compareTo(flagged.unaccountedWater()));
    }

    @Test
    void allocatesAdditionalChargesEquallyAndByConsumptionWithExactCentavoRounding() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        // Prompt example: Household A = 6 m³, Household B = 3 m³, Environmental Charge = ₱120 -> A = ₱80, B = ₱40
        // Plus equal split of ₱100.00 across 3 households -> 33.34 + 33.33 + 33.33 = 100.00
        WaterBillingRequest request = new WaterBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1),
                new BigDecimal("500"),
                new BigDecimal("520"),
                List.of(
                        new SubmeterReadingInput("C001", "Household A", new BigDecimal("10"), new BigDecimal("16")), // 6 m³
                        new SubmeterReadingInput("C002", "Household B", new BigDecimal("20"), new BigDecimal("23")), // 3 m³
                        new SubmeterReadingInput("C003", "Household C", new BigDecimal("30"), new BigDecimal("31"))  // 1 m³
                ),
                null,
                new ProviderWaterBill(
                        new BigDecimal("900.00"),
                        new BigDecimal("120.00"),
                        BigDecimal.ZERO,
                        new BigDecimal("1100.00")
                ),
                List.of(
                        new AdditionalChargeInput(
                                "Environmental Charges",
                                new BigDecimal("120.00"),
                                AllocationMethod.CONSUMPTION_BASED,
                                List.of("C001", "C002"), // Only A and B participate (owner & C excluded)
                                true
                        ),
                        new AdditionalChargeInput(
                                "Pump Maintenance",
                                new BigDecimal("100.00"),
                                AllocationMethod.EQUAL,
                                List.of("C001", "C002", "C003"),
                                false
                        ),
                        new AdditionalChargeInput(
                                "Filter Replacement",
                                new BigDecimal("10.00"),
                                AllocationMethod.CONSUMPTION_BASED,
                                List.of("C001", "C002", "C003"), // 6:3:1 => 6.00, 3.00, 1.00
                                false
                        )
                )
        );

        WaterBillingCycle cycle = context.getWaterBillingService().previewBillingCycle(request);

        // Environmental Charge: A=80.00, B=40.00, sum=120.00
        var envAlloc = cycle.additionalCharges().get(0).householdAllocations();
        assertEquals(new BigDecimal("80.00"), envAlloc.get("C001"));
        assertEquals(new BigDecimal("40.00"), envAlloc.get("C002"));
        assertFalse(envAlloc.containsKey("C003"));

        // Equal split of ₱100.00 across 3: exact sum = ₱100.00
        var equalAlloc = cycle.additionalCharges().get(1).householdAllocations();
        BigDecimal equalSum = equalAlloc.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(new BigDecimal("100.00"), equalSum);
        assertEquals(new BigDecimal("33.34"), equalAlloc.get("C001"));
        assertEquals(new BigDecimal("33.33"), equalAlloc.get("C002"));
        assertEquals(new BigDecimal("33.33"), equalAlloc.get("C003"));

        // Verify Household C does not get Environmental Charges line on its statement
        HouseholdWaterStatement stC = cycle.householdStatements().get(2);
        assertEquals(2, stC.additionalCharges().size());
        assertTrue(stC.additionalCharges().stream().noneMatch(l -> l.description().equals("Environmental Charges")));
    }

    @Test
    void rejectsZeroConsumptionForConsumptionBasedAllocation() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        WaterBillingRequest request = new WaterBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1),
                new BigDecimal("100"),
                new BigDecimal("105"),
                List.of(
                        new SubmeterReadingInput("C001", "Household A", new BigDecimal("50"), new BigDecimal("50")), // 0 m³
                        new SubmeterReadingInput("C002", "Household B", new BigDecimal("60"), new BigDecimal("60"))  // 0 m³
                ),
                null,
                new ProviderWaterBill(new BigDecimal("200.00"), new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("250.00")),
                List.of(new AdditionalChargeInput(
                        "Environmental Charges",
                        new BigDecimal("50.00"),
                        AllocationMethod.CONSUMPTION_BASED,
                        List.of("C001", "C002"),
                        true
                ))
        );

        ValidationException ex = assertThrows(
                ValidationException.class,
                () -> context.getWaterBillingService().previewBillingCycle(request)
        );
        assertTrue(ex.getMessage().toLowerCase().contains("zero"));
    }

    @Test
    void reportsExcessCollectionsSeparatelyWhenCollectionsExceedProviderSubtotal() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        WaterBillingRequest request = new WaterBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1),
                new BigDecimal("100"),
                new BigDecimal("120"),
                List.of(
                        new SubmeterReadingInput("C001", "Household A", new BigDecimal("10"), new BigDecimal("20")), // 10*55 = 550
                        new SubmeterReadingInput("C002", "Household B", new BigDecimal("20"), new BigDecimal("30"))  // 10*55 = 550
                ),
                null,
                new ProviderWaterBill(new BigDecimal("800.00"), new BigDecimal("100.00"), BigDecimal.ZERO, new BigDecimal("950.00")),
                List.of()
        );

        WaterBillingCycle cycle = context.getWaterBillingService().previewBillingCycle(request);

        // Collections = 1100.00, Provider Subtotal = 950.00 => Owner = 0.00, Excess = 150.00
        assertEquals(new BigDecimal("1100.00"), cycle.reconciliation().totalHouseholdCollections());
        assertEquals(new BigDecimal("0.00"), cycle.reconciliation().ownerRemainingResponsibility());
        assertEquals(new BigDecimal("150.00"), cycle.reconciliation().excessCollections());
        assertTrue(cycle.reconciliation().hasExcessCollections());
    }

    @Test
    void preservesHistoricalSnapshotsAndRateHistoryAcrossChangesAndRestart() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        Consumer c1 = context.getConsumerService().registerConsumer(
                "Original Reyes", "0917-111-1111", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        Consumer c2 = context.getConsumerService().registerConsumer(
                "Original Santos", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));

        // Finalize Bill 1 using a cycle-specific override rate of ₱60.00 without changing default ₱55.00
        WaterBillingRequest req1 = new WaterBillingRequest(
                "2026-11",
                LocalDate.of(2026, 10, 10),
                LocalDate.of(2026, 11, 10),
                new BigDecimal("100"),
                new BigDecimal("115"),
                List.of(
                        new SubmeterReadingInput(c1.id(), c1.name(), new BigDecimal("10"), new BigDecimal("16")), // 6 m³
                        new SubmeterReadingInput(c2.id(), c2.name(), new BigDecimal("20"), new BigDecimal("24"))  // 4 m³
                ),
                new BigDecimal("60.00"), // Cycle override
                new ProviderWaterBill(new BigDecimal("700.00"), new BigDecimal("100.00"), BigDecimal.ZERO, new BigDecimal("850.00")),
                List.of(new AdditionalChargeInput(
                        "Environmental Charges",
                        new BigDecimal("100.00"),
                        AllocationMethod.CONSUMPTION_BASED,
                        List.of(c1.id(), c2.id()),
                        true
                ))
        );

        WaterBillingCycle finalized = context.getWaterBillingService().finalizeBillingCycle(req1, LocalDate.of(2026, 11, 12));
        assertEquals("WB001", finalized.billId());
        assertEquals(new BigDecimal("60.00"), finalized.appliedRate());
        assertTrue(finalized.rateOverridden());
        // Default rate must still be ₱55.00 after cycle override
        assertEquals(new BigDecimal("55.00"), context.getWaterRateService().getCurrentDefaultRate().ratePerCubicMeter());

        // Now mutate default water rate, rename consumer c1, and archive c2
        WaterRateEntry newRate = context.getWaterRateService()
                .updateDefaultRate(new BigDecimal("62.50"), LocalDate.of(2026, 12, 1), "Tariff update");
        assertEquals("WR002", newRate.id());
        assertEquals(2, context.getWaterRateService().getRateHistory().size());

        context.getConsumerService().updateConsumerDetails(c1.id(), "Renamed Reyes", "", "");
        context.getConsumerService().archiveConsumer(c2.id(), LocalDate.of(2026, 12, 5));

        // Simulate full application restart
        AppContext restarted = AppContext.initialize(config);
        WaterBillingCycle reloaded = restarted.getWaterBillingService().getBillById("WB001").orElseThrow();

        // Snapshot must remain completely unchanged
        assertEquals(new BigDecimal("60.00"), reloaded.appliedRate());
        assertEquals("Original Reyes", reloaded.householdStatements().get(0).householdNameSnapshot());
        assertEquals("Original Santos", reloaded.householdStatements().get(1).householdNameSnapshot());
        assertEquals(new BigDecimal("360.00"), reloaded.householdStatements().get(0).waterCharge()); // 6 * 60
        assertEquals(new BigDecimal("60.00"), reloaded.householdStatements().get(0).additionalChargesTotal()); // 60% of 100
        assertEquals(new BigDecimal("420.00"), reloaded.householdStatements().get(0).totalAmountDue());
        assertEquals(new BigDecimal("240.00"), reloaded.householdStatements().get(1).waterCharge()); // 4 * 60
        assertEquals(new BigDecimal("40.00"), reloaded.householdStatements().get(1).additionalChargesTotal()); // 40% of 100
        assertEquals(new BigDecimal("280.00"), reloaded.householdStatements().get(1).totalAmountDue());
        assertEquals(new BigDecimal("700.00"), reloaded.reconciliation().totalHouseholdCollections());
        assertEquals(new BigDecimal("150.00"), reloaded.reconciliation().ownerRemainingResponsibility());
    }
}
