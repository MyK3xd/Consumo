package com.consumo.backup;

import com.consumo.AppContext;
import com.consumo.model.Consumer;
import com.consumo.model.UtilityType;
import com.consumo.storage.StorageConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void createsTimestampedBackupAndRestoresWithAutomaticSafetyBackup() {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        Consumer c1 = context.getConsumerService()
                .createConsumer("Original Household", "0917-000-0001", "", LocalDate.of(2026, 1, 1));
        context.getUtilityAssignmentService()
                .assignUtility(c1.id(), UtilityType.WATER, LocalDate.of(2026, 1, 1));

        // Create initial backup
        BackupRecord initialBackup = context.getBackupService().createBackup();
        assertTrue(Files.isRegularFile(initialBackup.directory().resolve(StorageConfig.CONSUMERS_FILE_NAME)));
        assertTrue(Files.isRegularFile(initialBackup.directory().resolve(StorageConfig.CONSUMER_UTILITIES_FILE_NAME)));

        // Mutate live data after backup
        Consumer c2 = context.getConsumerService()
                .createConsumer("Added Later", "", "", LocalDate.of(2026, 2, 1));
        assertEquals("C002", c2.id());
        assertEquals(2, context.getConsumerService().getAllConsumers().size());

        // Restore initial backup -> must create a safety backup first and restore original state
        RestoreResult restoreResult = context.getBackupService().restoreBackup(initialBackup.directory());
        assertEquals(initialBackup.directory(), restoreResult.restoredFrom());
        assertTrue(Files.isDirectory(restoreResult.safetyBackupDirectory()));
        assertEquals(14, restoreResult.restoredFileCount());

        // Live state should now match the restored snapshot (1 consumer)
        assertEquals(1, context.getConsumerService().getAllConsumers().size());
        assertEquals("Original Household", context.getConsumerService().getConsumer("C001").orElseThrow().name());

        // Both backups must still exist (old backups are never automatically deleted)
        List<BackupRecord> backups = context.getBackupService().listBackups();
        assertEquals(2, backups.size());

        // Safety backup must preserve the 2-consumer state from right before restoration
        assertTrue(Files.isRegularFile(restoreResult.safetyBackupDirectory().resolve(StorageConfig.CONSUMERS_FILE_NAME)));
    }

    @Test
    void rejectsInvalidBackupWithoutTouchingLiveData() throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("Consumo"));
        AppContext context = AppContext.initialize(config);

        context.getConsumerService().createConsumer("Safe Household", "", "", LocalDate.of(2026, 1, 1));

        // Create a corrupted backup directory (orphan utility referencing non-existent C999)
        Path badBackup = config.getBackupDirectory().resolve("2026-01-01").resolve("12-00-00");
        Files.createDirectories(badBackup);
        Files.writeString(
                badBackup.resolve(StorageConfig.CONSUMERS_FILE_NAME),
                "consumer_id,name,phone_number,email_address,status,created_date\n",
                StandardCharsets.UTF_8
        );
        Files.writeString(
                badBackup.resolve(StorageConfig.CONSUMER_UTILITIES_FILE_NAME),
                "assignment_id,consumer_id,utility_type,status,start_date,end_date\n"
                        + "U001,C999,WATER,ACTIVE,2026-01-01,\n",
                StandardCharsets.UTF_8
        );

        assertThrows(BackupException.class, () -> context.getBackupService().restoreBackup(badBackup));

        // Live data must remain completely untouched
        assertEquals(1, context.getConsumerService().getAllConsumers().size());
        assertEquals("Safe Household", context.getConsumerService().getConsumer("C001").orElseThrow().name());
    }
}
