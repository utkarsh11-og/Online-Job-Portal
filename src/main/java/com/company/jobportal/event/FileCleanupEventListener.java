package com.company.jobportal.event;

import com.company.jobportal.service.FileUploadService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Deletes physical uploaded files strictly after transaction commit, isolating I/O failures.
 */
@Component
public class FileCleanupEventListener {
    private static final Logger logger = LoggerFactory.getLogger(FileCleanupEventListener.class);

    private final FileUploadService fileUploadService;

    public FileCleanupEventListener(FileUploadService fileUploadService) {
        this.fileUploadService = fileUploadService;
    }

    /**
     * Deletes the physical file only after the enclosing database transaction commits.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onFileDeleted(FileDeletedEvent event) {
        if (event == null || event.storedFileName() == null || event.storedFileName().isBlank()) {
            return;
        }
        try {
            fileUploadService.deletePhysicalFile(event.storedFileName());
        } catch (Exception ex) {
            logger.error("Failed to delete physical file '{}' after commit (manual cleanup may be required): {}",
                    event.storedFileName(), ex.getMessage(), ex);
        }
    }
}
