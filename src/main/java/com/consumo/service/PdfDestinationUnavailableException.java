package com.consumo.service;

import java.nio.file.Path;

/**
 * Thrown when the configured PDF statements save destination cannot be accessed or written to
 * (for example, an unplugged USB drive, deleted custom folder, or read-only directory).
 */
public final class PdfDestinationUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Path unavailablePath;

    public PdfDestinationUnavailableException(Path unavailablePath, String message) {
        super(message);
        this.unavailablePath = unavailablePath;
    }

    public PdfDestinationUnavailableException(Path unavailablePath, String message, Throwable cause) {
        super(message, cause);
        this.unavailablePath = unavailablePath;
    }

    public Path getUnavailablePath() {
        return unavailablePath;
    }
}
