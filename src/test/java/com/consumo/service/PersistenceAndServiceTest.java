package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.model.Consumer;
import com.consumo.model.ConsumerStatus;
import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityAssignmentStatus;
import com.consumo.model.UtilityType;
import com.consumo.storage.StorageConfig;
import com.consumo.storage.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersistenceAndServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void initializesStorageAutomaticallyAndPersistsConsumersWithoutReusingArchivedIds() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        assertTrue(Files.isRegularFile(config.getConsumersFile()));
        assertTrue(Files.isRegularFile(config.getConsumerUtilitiesFile()));

        ConsumerService consumerService = context.getConsumerService();
        Consumer c1 = consumerService.createConsumer(
                "Reyes, Juan \"Jr.\"",
                "0917-555-0101",
                "reyes@example.com",
                LocalDate.of(2026, 1, 10)
        );
        Consumer c2 = consumerService.createConsumer(
                "Garcia Household",
                null,
                "",
                LocalDate.of(2026, 1, 11)
        );

        assertEquals("C001", c1.id());
        assertEquals("C002", c2.id());
        assertEquals(ConsumerStatus.ACTIVE, c1.status());

        // Archive C002: record must remain accessible and its ID must never be reused
        Consumer archived = consumerService.archiveConsumer("C002");
        assertEquals(ConsumerStatus.ARCHIVED, archived.status());
        assertEquals(2, consumerService.getAllConsumers().size());
        assertEquals(1, consumerService.getActiveConsumers().size());
        assertEquals(1, consumerService.getArchivedConsumers().size());

        // Simulate full application restart with a fresh AppContext
        AppContext restarted = AppContext.initialize(config);
        Consumer c3 = restarted.getConsumerService().createConsumer(
                "Mendoza Family",
                "0918-555-0199",
                null,
                LocalDate.of(2026, 2, 1)
        );

        assertEquals("C003", c3.id());
        assertEquals("Reyes, Juan \"Jr.\"", restarted.getConsumerService().getConsumer("C001").orElseThrow().name());
        assertTrue(restarted.getConsumerService().getConsumer("C002").orElseThrow().isArchived());
    }

    @Test
    void managesUtilityAssignmentsIndependentlyAndPreservesHistory() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        ConsumerService consumerService = context.getConsumerService();
        UtilityAssignmentService utilityService = context.getUtilityAssignmentService();

        Consumer household = consumerService.createConsumer("Santos Household", "", "", LocalDate.of(2026, 1, 1));

        UtilityAssignment water = utilityService.assignUtility(
                household.id(), UtilityType.WATER, LocalDate.of(2026, 1, 1));
        UtilityAssignment electricity = utilityService.assignUtility(
                household.id(), UtilityType.ELECTRICITY, LocalDate.of(2026, 1, 1));
        UtilityAssignment room = utilityService.assignUtility(
                household.id(), UtilityType.ROOM, LocalDate.of(2026, 1, 5));

        assertEquals("U001", water.id());
        assertEquals("U002", electricity.id());
        assertEquals("U003", room.id());

        // Duplicate active assignment of the same utility type must be rejected
        assertThrows(ValidationException.class, () ->
                utilityService.assignUtility(household.id(), UtilityType.WATER, LocalDate.of(2026, 2, 1)));

        // Deactivating WATER must preserve historical record and NOT archive the consumer
        UtilityAssignment deactivatedWater = utilityService.deactivateUtility(
                water.id(), LocalDate.of(2026, 3, 31));
        assertEquals(UtilityAssignmentStatus.INACTIVE, deactivatedWater.status());
        assertEquals(LocalDate.of(2026, 3, 31), deactivatedWater.endDate());
        assertTrue(consumerService.getConsumer(household.id()).orElseThrow().isActive());

        // Re-assigning WATER creates a new record with a new ID without overwriting U001
        UtilityAssignment waterAgain = utilityService.assignUtility(
                household.id(), UtilityType.WATER, LocalDate.of(2026, 5, 1));
        assertEquals("U004", waterAgain.id());
        assertNull(waterAgain.endDate());

        List<UtilityAssignment> history = utilityService.getAssignmentsForConsumer(household.id());
        assertEquals(4, history.size());
        assertEquals(3, utilityService.getActiveAssignmentsForConsumer(household.id()).size());

        // Archiving consumer blocks new utility assignments but preserves historical access
        consumerService.archiveConsumer(household.id());
        assertThrows(ValidationException.class, () ->
                utilityService.assignUtility(household.id(), UtilityType.WATER, LocalDate.of(2026, 6, 1)));
        assertEquals(4, utilityService.getAssignmentsForConsumer(household.id()).size());
    }

    @Test
    void rejectsCorruptedHeaderAndDuplicateIds() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext.initialize(config);

        // Corrupt header
        Files.writeString(config.getConsumersFile(), "wrong_col1,wrong_col2\n", StandardCharsets.UTF_8);
        assertThrows(StorageException.class, () -> AppContext.initialize(config));

        // Duplicate ID
        String duplicateCsv = """
                consumer_id,name,phone_number,email_address,status,created_date
                C001,Household A,,,ACTIVE,2026-01-01
                C001,Household B,,,ACTIVE,2026-01-02
                """;
        Files.writeString(config.getConsumersFile(), duplicateCsv, StandardCharsets.UTF_8);
        assertThrows(StorageException.class, () -> AppContext.initialize(config));
    }
}
