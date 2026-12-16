package com.consumo.storage;

import com.consumo.repository.BillingTransactionCoordinator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Coordinates snapshot-and-rollback protection across multiple CSV files so a mid-sequence
 * write failure restores every affected file to its exact prior state (including removing
 * any newly created files that did not exist before the operation).
 */
public final class MultiFileTransaction implements BillingTransactionCoordinator {

    private final List<Path> guardedFiles;
    private final Runnable rollbackReloadHook;

    public MultiFileTransaction(List<Path> guardedFiles, Runnable rollbackReloadHook) {
        Objects.requireNonNull(guardedFiles, "Guarded files list must not be null.");
        this.guardedFiles = List.copyOf(guardedFiles);
        this.rollbackReloadHook = rollbackReloadHook == null ? () -> {} : rollbackReloadHook;
    }

    @Override
    public synchronized <T> T execute(Supplier<T> operation) {
        Objects.requireNonNull(operation, "Operation must not be null.");

        List<FileSnapshot> snapshots = captureSnapshots(guardedFiles);
        try {
            return operation.get();
        } catch (RuntimeException primaryFailure) {
            List<String> rollbackErrors = restoreSnapshots(snapshots);
            try {
                rollbackReloadHook.run();
            } catch (RuntimeException reloadFailure) {
                rollbackErrors.add("Repository reload after rollback failed: " + reloadFailure.getMessage());
            }

            if (!rollbackErrors.isEmpty()) {
                StorageException combined = new StorageException(
                        "Multi-file write failed (" + primaryFailure.getMessage()
                                + ") and rollback encountered error(s): " + String.join("; ", rollbackErrors),
                        primaryFailure
                );
                throw combined;
            }
            if (primaryFailure instanceof StorageException storageEx) {
                throw storageEx;
            }
            throw new StorageException(
                    "Multi-file write failed and all affected files were rolled back: "
                            + primaryFailure.getMessage(),
                    primaryFailure
            );
        }
    }

    private static List<FileSnapshot> captureSnapshots(List<Path> files) {
        List<FileSnapshot> snapshots = new ArrayList<>(files.size());
        for (Path file : files) {
            try {
                if (Files.exists(file)) {
                    snapshots.add(new FileSnapshot(file, true, Files.readAllBytes(file)));
                } else {
                    snapshots.add(new FileSnapshot(file, false, null));
                }
            } catch (IOException ex) {
                throw new StorageException("Failed to snapshot file before multi-file write: " + file, ex);
            }
        }
        return snapshots;
    }

    private static List<String> restoreSnapshots(List<FileSnapshot> snapshots) {
        List<String> errors = new ArrayList<>();
        for (FileSnapshot snapshot : snapshots) {
            try {
                if (snapshot.existed()) {
                    CsvFileSupport.writeBytesAtomically(snapshot.path(), snapshot.originalBytes());
                } else {
                    Files.deleteIfExists(snapshot.path());
                }
            } catch (IOException | RuntimeException ex) {
                errors.add("Could not restore " + snapshot.path().getFileName() + ": " + ex.getMessage());
            }
        }
        return errors;
    }

    private record FileSnapshot(Path path, boolean existed, byte[] originalBytes) {
    }
}
