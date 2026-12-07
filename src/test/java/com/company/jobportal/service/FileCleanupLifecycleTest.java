package com.company.jobportal.service;

import com.company.jobportal.event.FileCleanupEventListener;
import com.company.jobportal.event.FileDeletedEvent;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FileCleanupLifecycleTest {

    @TempDir
    Path tempDir;

    @Mock
    private UploadedFileRepository uploadedFileRepository;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private FileUploadServiceImpl fileUploadService;
    private User owner;

    @BeforeEach
    void setUp() {
        fileUploadService = new FileUploadServiceImpl(
                tempDir.toString(),
                uploadedFileRepository,
                applicationRepository,
                userRepository,
                applicationEventPublisher
        );
        owner = new User();
        owner.setId(55L);
        owner.setEmail("owner@dm03test.com");
        owner.setRole("JOB_SEEKER");
    }

    private MockMultipartFile validPdf() {
        return new MockMultipartFile(
                "file",
                "resume.pdf",
                "application/pdf",
                "%PDF-1.4\n1 0 obj\n%%EOF".getBytes(StandardCharsets.US_ASCII)
        );
    }

    @Test
    void storeFile_WhenMetadataSaveFails_DeletesWrittenPhysicalFileAndRethrowsOriginalError() throws IOException {
        when(uploadedFileRepository.save(any(UploadedFile.class)))
                .thenThrow(new DataAccessResourceFailureException("Simulated DB failure during save"));

        assertThrows(DataAccessResourceFailureException.class,
                () -> fileUploadService.storeFile(validPdf(), owner));

        try (Stream<Path> files = Files.list(tempDir)) {
            List<Path> remaining = files.toList();
            assertTrue(remaining.isEmpty(), "Physical file should have been cleaned up on metadata save failure");
        }
    }

    @Test
    void deletePhysicalFile_PathTraversalAttemptThrowsSecurityExceptionWithoutTouchingOutsideFiles() throws IOException {
        Path outsideFile = Files.createTempFile("dm03-outside-", ".pdf");
        try {
            String relativeTraversal = "../" + outsideFile.getFileName();
            assertThrows(SecurityException.class, () -> fileUploadService.deletePhysicalFile(relativeTraversal));
            assertThrows(SecurityException.class, () -> fileUploadService.deletePhysicalFile("..\\outside.pdf"));
            assertTrue(Files.exists(outsideFile));
        } finally {
            Files.deleteIfExists(outsideFile);
        }
    }

    @Test
    void listener_IsolatesIoExceptionAndConfiguresAfterCommitWithoutFallback() throws Exception {
        FileUploadService mockService = mock(FileUploadService.class);
        doThrow(new IOException("Simulated filesystem lock")).when(mockService).deletePhysicalFile("abc.pdf");
        FileCleanupEventListener listener = new FileCleanupEventListener(mockService);

        assertDoesNotThrow(() -> listener.onFileDeleted(new FileDeletedEvent("abc.pdf")));
        verify(mockService, times(1)).deletePhysicalFile("abc.pdf");

        Method method = FileCleanupEventListener.class.getMethod("onFileDeleted", FileDeletedEvent.class);
        TransactionalEventListener annotation = method.getAnnotation(TransactionalEventListener.class);
        assertNotNull(annotation);
        assertEquals(TransactionPhase.AFTER_COMMIT, annotation.phase());
        assertFalse(annotation.fallbackExecution());
    }

    @Test
    void deleteMetadataIfUnreferenced_DoesNotDeleteWhenSimilarOrExactReferenceExists() {
        UploadedFile file = new UploadedFile();
        file.setId(10L);
        file.setStoredFileName("resume_ab.pdf");

        when(applicationRepository.existsByResumeReference("/api/files/resume_ab.pdf", "resume_ab.pdf"))
                .thenReturn(false);
        when(userRepository.existsByIdNotAndResumeReference(55L, "/api/files/resume_ab.pdf", "resume_ab.pdf"))
                .thenReturn(true);

        boolean deleted = fileUploadService.deleteMetadataIfUnreferenced(file, 55L);
        assertFalse(deleted);
        verify(uploadedFileRepository, never()).delete(any());
        verify(applicationEventPublisher, never()).publishEvent(any());
    }
}
