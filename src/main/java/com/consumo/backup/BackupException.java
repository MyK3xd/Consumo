package com.consumo.backup;

/**
 * Signals an error during backup creation, validation, or restoration.
 */
public final class BackupException extends RuntimeException {

    public BackupException(String message) {
        super(message);
    }

    public BackupException(String message, Throwable cause) {
        super(message, cause);
    }
}
