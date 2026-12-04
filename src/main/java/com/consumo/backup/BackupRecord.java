package com.consumo.backup;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Describes a discovered timestamped backup snapshot under {@code backup-data/YYYY-MM-DD/HH-mm-ss/}.
 */
public record BackupRecord(
        Path directory,
        LocalDateTime timestamp,
        String displayLabel,
        List<String> fileNames
) {
    @Override
    public String toString() {
        return displayLabel;
    }
}
