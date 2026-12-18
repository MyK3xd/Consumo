package com.consumo.model;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Result metadata returned after successfully exporting a print-ready PDF statement document.
 */
public record PdfExportResult(
        Path filePath,
        StatementPdfLayoutMode layoutMode,
        int pageCount,
        int statementCount,
        boolean usedDetailedFallback
) {
    public PdfExportResult {
        Objects.requireNonNull(filePath, "Exported PDF file path must not be null.");
        Objects.requireNonNull(layoutMode, "Layout mode must not be null.");
        if (pageCount <= 0) {
            throw new IllegalArgumentException("Page count must be positive.");
        }
        if (statementCount <= 0) {
            throw new IllegalArgumentException("Statement count must be positive.");
        }
    }
}
