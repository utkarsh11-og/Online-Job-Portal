package com.company.jobportal.event;

/**
 * Domain event published when an {@link com.company.jobportal.model.UploadedFile} metadata record
 * is deleted inside an active transaction so physical storage cleanup runs after commit.
 */
public record FileDeletedEvent(String storedFileName) {
}
