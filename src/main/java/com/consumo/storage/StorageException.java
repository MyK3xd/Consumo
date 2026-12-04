package com.consumo.storage;

/**
 * Signals an error reading, validating, or writing persisted application data.
 */
public final class StorageException extends RuntimeException {

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
