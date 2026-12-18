package com.consumo.service;

import java.nio.file.Path;

/**
 * Thrown when exporting a PDF with {@link com.consumo.model.PdfOverwritePolicy#FAIL_IF_EXISTS}
 * and the target PDF file already exists.
 */
public final class PdfFileAlreadyExistsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Path existingFile;

    public PdfFileAlreadyExistsException(Path existingFile, String message) {
        super(message);
        this.existingFile = existingFile;
    }

    public Path getExistingFile() {
        return existingFile;
    }
}
