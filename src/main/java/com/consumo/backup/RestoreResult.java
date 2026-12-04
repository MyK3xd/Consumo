package com.consumo.backup;

import java.nio.file.Path;

/**
 * Summary returned after a successful backup restoration.
 */
public record RestoreResult(
        Path restoredFrom,
        Path safetyBackupDirectory,
        int restoredFileCount
) {
}
