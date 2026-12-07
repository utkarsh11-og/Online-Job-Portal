package com.company.jobportal.exception;

/**
 * Thrown when a requested domain resource cannot be located (HTTP 404).
 */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
