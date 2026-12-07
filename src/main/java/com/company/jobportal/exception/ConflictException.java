package com.company.jobportal.exception;

/**
 * Thrown when an operation conflicts with existing dependent records or state (HTTP 409).
 */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
