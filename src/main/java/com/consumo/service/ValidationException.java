package com.consumo.service;

/**
 * Signals a business rule or input validation failure in the service layer.
 */
public final class ValidationException extends RuntimeException {

    public ValidationException(String message) {
        super(message);
    }
}
