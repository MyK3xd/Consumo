package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.model.Consumer;
import com.consumo.model.ConsumerStatus;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityAssignmentStatus;
import com.consumo.model.UtilityType;
import com.consumo.storage.StorageConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsumerManagementTest {

    @TempDir
    Path tempDir;

    @Test
    void registersConsumerWithSingleOrMultipleUtilitiesAndOptionalContactInfo() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        ConsumerService consumerService = context.getConsumerService();
        UtilityAssignmentService utilityService = context.getUtilityAssignmentService();

        Consumer waterOnly = consumerService.registerConsumer(
                "Household A",
                null,
                null,
                List.of(UtilityType.WATER),
                LocalDate.of(2026, 2, 1)
        );
        Consumer allThree = consumerService.registerConsumer(
                "Household B",
                "0917-555-1234",
                "b@example.com",
                List.of(UtilityType.WATER, UtilityType.ELECTRICITY, UtilityType.ROOM),
                LocalDate.of(2026, 2, 2)
        );

        assertEquals("C001", waterOnly.id());
        assertEquals("", waterOnly.phoneNumber());
        assertEquals("", waterOnly.emailAddress());
        assertEquals(1, utilityService.getActiveAssignmentsForConsumer("C001").size());

        assertEquals("C002", allThree.id());
        assertEquals("0917-555-1234", allThree.phoneNumber());
        assertEquals("b@example.com", allThree.emailAddress());
        assertEquals(3, utilityService.getActiveAssignmentsForConsumer("C002").size());
    }

    @Test
    void rejectsInvalidRegistrationInputsWithoutCreatingPartialRecords() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);
        ConsumerService consumerService = context.getConsumerService();

        // Missing consumer name
        assertThrows(ValidationException.class, () ->
                consumerService.registerConsumer("   ", "", "", List.of(UtilityType.WATER)));

        // Missing utility selection
        assertThrows(ValidationException.class, () ->
                consumerService.registerConsumer("Household A", "", "", List.of()));

        // Invalid optional email format
        assertThrows(ValidationException.class, () ->
                consumerService.registerConsumer("Household A", "", "not-an-email", List.of(UtilityType.WATER)));

        // Nothing should have been persisted
        assertTrue(consumerService.getAllConsumers().isEmpty());
        assertTrue(context.getUtilityAssignmentService().getAllAssignments().isEmpty());
    }

    @Test
    void editsContactDetailsWithoutModifyingIdCreatedDateOrUtilityHistory() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        ConsumerService consumerService = context.getConsumerService();
        UtilityAssignmentService utilityService = context.getUtilityAssignmentService();

        Consumer original = consumerService.registerConsumer(
                "Cruz Household",
                "0917-111-2222",
                "old@example.com",
                List.of(UtilityType.WATER, UtilityType.ELECTRICITY),
                LocalDate.of(2026, 1, 15)
        );
        List<UtilityAssignment> beforeEdit = utilityService.getAssignmentsForConsumer(original.id());

        Consumer updated = consumerService.updateConsumerDetails(
                original.id(),
                "Cruz Family",
                "0917-999-8888",
                "new@example.com"
        );

        assertEquals(original.id(), updated.id());
        assertEquals(original.createdDate(), updated.createdDate());
        assertEquals(ConsumerStatus.ACTIVE, updated.status());
        assertEquals("Cruz Family", updated.name());
        assertEquals("0917-999-8888", updated.phoneNumber());
        assertEquals("new@example.com", updated.emailAddress());
        assertEquals(beforeEdit, utilityService.getAssignmentsForConsumer(original.id()));
    }

    @Test
    void archivingAutomaticallyDeactivatesActiveUtilitiesAndRestoringDoesNotReactivateThem() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        ConsumerService consumerService = context.getConsumerService();
        UtilityAssignmentService utilityService = context.getUtilityAssignmentService();

        Consumer household = consumerService.registerConsumer(
                "Dela Cruz Household",
                "0918-222-3333",
                "",
                List.of(UtilityType.WATER, UtilityType.ELECTRICITY),
                LocalDate.of(2026, 1, 1)
        );

        // Archive on 2026-04-30 -> all active utilities must become INACTIVE with endDate 2026-04-30
        Consumer archived = consumerService.archiveConsumer(household.id(), LocalDate.of(2026, 4, 30));
        assertEquals(ConsumerStatus.ARCHIVED, archived.status());
        assertTrue(utilityService.getActiveAssignmentsForConsumer(household.id()).isEmpty());

        List<UtilityAssignment> historyWhileArchived = utilityService.getAssignmentsForConsumer(household.id());
        assertEquals(2, historyWhileArchived.size());
        for (UtilityAssignment assignment : historyWhileArchived) {
            assertEquals(UtilityAssignmentStatus.INACTIVE, assignment.status());
            assertEquals(LocalDate.of(2026, 4, 30), assignment.endDate());
        }

        // Restore consumer -> status returns to ACTIVE, but NO utilities are auto-reactivated
        Consumer restored = consumerService.restoreConsumer(household.id());
        assertEquals(ConsumerStatus.ACTIVE, restored.status());
        assertTrue(utilityService.getActiveAssignmentsForConsumer(household.id()).isEmpty());
        assertEquals(2, utilityService.getAssignmentsForConsumer(household.id()).size());

        // User explicitly re-assigns WATER -> creates a NEW assignment ID preserving prior inactive records
        UtilityAssignment newWater = utilityService.assignUtility(
                household.id(), UtilityType.WATER, LocalDate.of(2026, 6, 1));
        assertEquals("U003", newWater.id());
        assertEquals(UtilityAssignmentStatus.ACTIVE, newWater.status());
        assertNull(newWater.endDate());
        assertEquals(1, utilityService.getActiveAssignmentsForConsumer(household.id()).size());
        assertEquals(3, utilityService.getAssignmentsForConsumer(household.id()).size());
    }

    @Test
    void searchesByIdOrNameFiltersActiveAndArchivedAndPersistsAcrossRestart() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        ConsumerService consumerService = context.getConsumerService();

        Consumer c1 = consumerService.registerConsumer(
                "Reyes Household", "", "", List.of(UtilityType.WATER), LocalDate.of(2026, 1, 1));
        Consumer c2 = consumerService.registerConsumer(
                "Santos Household", "", "", List.of(UtilityType.ROOM), LocalDate.of(2026, 1, 2));
        Consumer c3 = consumerService.registerConsumer(
                "Bautista Family", "", "", List.of(UtilityType.ELECTRICITY), LocalDate.of(2026, 1, 3));

        consumerService.archiveConsumer(c2.id(), LocalDate.of(2026, 2, 1));

        // Simulate full application restart
        AppContext restarted = AppContext.initialize(config);
        ConsumerService reloadedService = restarted.getConsumerService();
        UtilityAssignmentService reloadedUtilityService = restarted.getUtilityAssignmentService();

        // Active vs Archived filters
        assertEquals(2, reloadedService.searchConsumers("", ConsumerStatus.ACTIVE).size());
        assertEquals(1, reloadedService.searchConsumers("", ConsumerStatus.ARCHIVED).size());

        // Search by ID (case-insensitive)
        List<Consumer> byId = reloadedService.searchConsumers("c001", ConsumerStatus.ACTIVE);
        assertEquals(1, byId.size());
        assertEquals(c1.id(), byId.get(0).id());

        // Search by Name (case-insensitive)
        List<Consumer> byName = reloadedService.searchConsumers("bautista", ConsumerStatus.ACTIVE);
        assertEquals(1, byName.size());
        assertEquals(c3.id(), byName.get(0).id());

        // Search inside Archived filter
        List<Consumer> archivedSearch = reloadedService.searchConsumers("santos", ConsumerStatus.ARCHIVED);
        assertEquals(1, archivedSearch.size());
        assertEquals(c2.id(), archivedSearch.get(0).id());

        // Archived consumer's deactivated utility history persisted across restart
        List<UtilityAssignment> c2History = reloadedUtilityService.getAssignmentsForConsumer(c2.id());
        assertEquals(1, c2History.size());
        assertEquals(UtilityAssignmentStatus.INACTIVE, c2History.get(0).status());
        assertEquals(LocalDate.of(2026, 2, 1), c2History.get(0).endDate());
    }
}
