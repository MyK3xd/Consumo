package com.consumo.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;

/**
 * Shared file I/O utilities for safe atomic UTF-8 CSV reading and writing.
 */
final class CsvFileSupport {

    private CsvFileSupport() {
    }

    /**
     * Reads a UTF-8 CSV file, validates its header against {@code expectedHeader},
     * verifies column counts on every data row, and returns all data rows.
     */
    static List<List<String>> readAndValidateDataRows(Path csvFile, List<String> expectedHeader) {
        if (!Files.exists(csvFile)) {
            throw new StorageException("Required CSV file is missing: " + csvFile);
        }
        if (!Files.isRegularFile(csvFile) || !Files.isReadable(csvFile)) {
            throw new StorageException("CSV file is not readable: " + csvFile);
        }

        String rawContent;
        try {
            rawContent = Files.readString(csvFile, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new StorageException("Failed to read CSV file: " + csvFile, ex);
        }

        List<List<String>> allRows = CsvCodec.parseDocument(rawContent);
        if (allRows.isEmpty()) {
            throw new StorageException("CSV file is empty or missing its header row: " + csvFile.getFileName());
        }

        List<String> actualHeader = allRows.get(0);
        if (!expectedHeader.equals(actualHeader)) {
            throw new StorageException(
                    "Invalid CSV header in " + csvFile.getFileName()
                            + ". Expected " + expectedHeader + " but found " + actualHeader + "."
            );
        }

        List<List<String>> dataRows = allRows.subList(1, allRows.size());
        for (int i = 0; i < dataRows.size(); i++) {
            List<String> row = dataRows.get(i);
            if (row.size() != expectedHeader.size()) {
                throw new StorageException(
                        "Corrupted CSV row in " + csvFile.getFileName() + " at record " + (i + 2)
                                + ": expected " + expectedHeader.size() + " columns but found " + row.size() + "."
                );
            }
        }
        return dataRows;
    }

    /**
     * Writes UTF-8 content to a temporary file in the same directory and atomically
     * replaces {@code targetFile} so a failure never leaves a truncated file behind.
     */
    static void writeAtomically(Path targetFile, String content) {
        writeBytesAtomically(targetFile, content.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Writes raw bytes to a temporary file in the same directory and atomically
     * replaces {@code targetFile}.
     */
    static void writeBytesAtomically(Path targetFile, byte[] bytes) {
        Path parent = targetFile.getParent();
        if (parent == null) {
            throw new StorageException("Cannot resolve parent directory for file: " + targetFile);
        }

        Path tempFile = null;
        boolean moved = false;
        try {
            Files.createDirectories(parent);
            tempFile = parent.resolve("." + targetFile.getFileName() + "." + UUID.randomUUID() + ".tmp");
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } catch (IOException ex) {
            throw new StorageException("Failed to safely write file: " + targetFile, ex);
        } finally {
            if (tempFile != null && !moved) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of staging temp file
                }
            }
        }
    }
}
