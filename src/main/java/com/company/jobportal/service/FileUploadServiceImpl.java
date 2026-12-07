package com.company.jobportal.service;

import com.company.jobportal.event.FileDeletedEvent;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
public class FileUploadServiceImpl implements FileUploadService {

    private static final Logger logger = LoggerFactory.getLogger(FileUploadServiceImpl.class);

    public static final long MAX_FILE_SIZE_BYTES = 10L * 1024 * 1024;
    public static final int MAX_ZIP_ENTRIES = 1000;

    private static final Map<String, String> ALLOWED_EXTENSION_MIME = Map.of(
            ".pdf", "application/pdf",
            ".doc", "application/msword",
            ".docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    );

    private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] OLE2_SIGNATURE = new byte[]{
            (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
            (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1
    };
    private static final byte[] ZIP_SIGNATURE = new byte[]{0x50, 0x4B, 0x03, 0x04};

    private final Path fileStorageLocation;
    private final UploadedFileRepository uploadedFileRepository;
    private final ApplicationRepository applicationRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    public FileUploadServiceImpl(
            String uploadDir,
            UploadedFileRepository uploadedFileRepository,
            ApplicationRepository applicationRepository) {
        this(uploadDir, uploadedFileRepository, applicationRepository, null, null);
    }

    @Autowired
    public FileUploadServiceImpl(
            @Value("${file.upload-dir:./uploads/resumes}") String uploadDir,
            UploadedFileRepository uploadedFileRepository,
            ApplicationRepository applicationRepository,
            UserRepository userRepository,
            ApplicationEventPublisher applicationEventPublisher) {
        this.fileStorageLocation = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.uploadedFileRepository = uploadedFileRepository;
        this.applicationRepository = applicationRepository;
        this.userRepository = userRepository;
        this.applicationEventPublisher = applicationEventPublisher;
        try {
            Files.createDirectories(this.fileStorageLocation);
        } catch (Exception ex) {
            throw new RuntimeException("Could not create directory for uploads", ex);
        }
    }

    @Override
    public UploadedFile storeFile(MultipartFile file, User owner) throws IOException {
        if (owner == null || owner.getId() == null) {
            throw new SecurityException("Authenticated owner is required to upload files");
        }
        if (file == null || file.isEmpty() || file.getSize() <= 0) {
            throw new IllegalArgumentException("File cannot be empty");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new IllegalArgumentException("File size exceeds maximum limit of 10 MB");
        }

        String originalFileName = file.getOriginalFilename();
        validateSafeFileName(originalFileName);

        String normalizedExtension = extractAllowedExtension(originalFileName);
        String expectedMime = ALLOWED_EXTENSION_MIME.get(normalizedExtension);
        String providedMime = normalizeMimeType(file.getContentType());
        if (providedMime == null || !expectedMime.equals(providedMime)) {
            throw new IllegalArgumentException("Invalid or mismatched MIME type for " + normalizedExtension + " file");
        }

        byte[] content = readBoundedBytes(file.getInputStream());
        if (content.length == 0) {
            throw new IllegalArgumentException("File cannot be empty");
        }
        if (content.length > MAX_FILE_SIZE_BYTES) {
            throw new IllegalArgumentException("File size exceeds maximum limit of 10 MB");
        }

        validateFileSignature(normalizedExtension, content);

        String storedFileName = UUID.randomUUID() + normalizedExtension;
        Path targetLocation = resolveSafeStoragePath(storedFileName);

        Files.copy(new ByteArrayInputStream(content), targetLocation, StandardCopyOption.REPLACE_EXISTING);

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != TransactionSynchronization.STATUS_COMMITTED) {
                        deletePhysicalFileSafely(targetLocation, storedFileName);
                    }
                }
            });
        }

        UploadedFile uploadedFile = new UploadedFile();
        uploadedFile.setStoredFileName(storedFileName);
        uploadedFile.setOriginalFileName(originalFileName.trim());
        uploadedFile.setContentType(expectedMime);
        uploadedFile.setFileSize(content.length);
        uploadedFile.setOwner(owner);
        try {
            return uploadedFileRepository.save(uploadedFile);
        } catch (RuntimeException | Error ex) {
            deletePhysicalFileSafely(targetLocation, storedFileName);
            throw ex;
        }
    }

    @Override
    public Resource loadFileAsResource(String fileName) {
        validateSafeFileName(fileName);
        try {
            Path filePath = resolveSafeStoragePath(fileName);
            Resource resource = new UrlResource(filePath.toUri());
            if (resource.exists() && Files.isRegularFile(filePath)) {
                return resource;
            }
            throw new IllegalStateException("File not found: " + fileName);
        } catch (MalformedURLException ex) {
            throw new IllegalStateException("File not found: " + fileName, ex);
        }
    }

    @Override
    public boolean isAuthorizedToDownload(String fileName, User user) {
        if (user == null || user.getId() == null) {
            return false;
        }
        if ("ADMIN".equalsIgnoreCase(user.getRole())) {
            return true;
        }

        Optional<UploadedFile> metadataOpt = uploadedFileRepository.findByStoredFileName(fileName);
        if (metadataOpt.isEmpty()) {
            return false;
        }

        UploadedFile metadata = metadataOpt.get();
        if (metadata.getOwner() != null && metadata.getOwner().getId().equals(user.getId())) {
            return true;
        }

        if ("EMPLOYER".equalsIgnoreCase(user.getRole()) && metadata.getOwner() != null) {
            String fileUrl = "/api/files/" + fileName;
            return applicationRepository.existsForEmployerAndResume(
                    user.getId(), metadata.getOwner().getId(), fileUrl, fileName);
        }

        return false;
    }

    @Override
    public Optional<UploadedFile> getFileMetadata(String fileName) {
        return uploadedFileRepository.findByStoredFileName(fileName);
    }

    @Override
    public void validateSafeFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("Filename cannot be blank");
        }
        if (fileName.contains("\0")
                || fileName.contains("..")
                || fileName.contains("/")
                || fileName.contains("\\")) {
            throw new SecurityException("Invalid filename containing path traversal or separator characters");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasRemainingReferences(String storedFileName, Long excludedUserId) {
        validateSafeFileName(storedFileName);
        String normalizedFileName = storedFileName.trim();
        String fileUrl = "/api/files/" + normalizedFileName;

        if (applicationRepository.existsByResumeReference(fileUrl, normalizedFileName)) {
            return true;
        }
        if (userRepository == null) {
            return false;
        }
        if (excludedUserId != null) {
            return userRepository.existsByIdNotAndResumeReference(excludedUserId, fileUrl, normalizedFileName);
        }
        return userRepository.existsByResumeReference(fileUrl, normalizedFileName);
    }

    @Override
    @Transactional
    public boolean deleteMetadataIfUnreferenced(UploadedFile uploadedFile, Long excludedUserId) {
        if (uploadedFile == null || uploadedFile.getStoredFileName() == null) {
            return false;
        }
        if (hasRemainingReferences(uploadedFile.getStoredFileName(), excludedUserId)) {
            return false;
        }
        uploadedFileRepository.delete(uploadedFile);
        if (applicationEventPublisher != null) {
            applicationEventPublisher.publishEvent(new FileDeletedEvent(uploadedFile.getStoredFileName()));
        }
        return true;
    }

    @Override
    public void deletePhysicalFile(String storedFileName) throws IOException {
        Path targetLocation = resolveSafeStoragePath(storedFileName);
        Files.deleteIfExists(targetLocation);
    }

    private Path resolveSafeStoragePath(String fileName) {
        validateSafeFileName(fileName);
        Path resolved = this.fileStorageLocation.resolve(fileName.trim()).toAbsolutePath().normalize();
        if (!resolved.startsWith(this.fileStorageLocation)) {
            throw new SecurityException("Invalid storage path outside upload directory");
        }
        return resolved;
    }

    private void deletePhysicalFileSafely(Path targetLocation, String storedFileName) {
        try {
            Files.deleteIfExists(targetLocation);
        } catch (Exception cleanupEx) {
            logger.error("Failed to delete orphaned uploaded file '{}' during failure compensation: {}",
                    storedFileName, cleanupEx.getMessage(), cleanupEx);
        }
    }

    private String extractAllowedExtension(String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        if (lastDot <= 0 || lastDot == fileName.length() - 1) {
            throw new IllegalArgumentException("File must have a valid extension (.pdf, .doc, .docx)");
        }
        String ext = fileName.substring(lastDot).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSION_MIME.containsKey(ext)) {
            throw new IllegalArgumentException("Unsupported file extension. Allowed types: PDF, DOC, DOCX");
        }
        return ext;
    }

    private String normalizeMimeType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String base = (semicolon >= 0 ? contentType.substring(0, semicolon) : contentType);
        return base.trim().toLowerCase(Locale.ROOT);
    }

    private byte[] readBoundedBytes(InputStream inputStream) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long total = 0;
        int read;
        while ((read = inputStream.read(chunk)) != -1) {
            total += read;
            if (total > MAX_FILE_SIZE_BYTES) {
                throw new IllegalArgumentException("File size exceeds maximum limit of 10 MB");
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private void validateFileSignature(String extension, byte[] content) {
        switch (extension) {
            case ".pdf" -> {
                if (!startsWith(content, PDF_SIGNATURE)) {
                    throw new IllegalArgumentException("File content does not match PDF signature");
                }
            }
            case ".doc" -> {
                if (!startsWith(content, OLE2_SIGNATURE)) {
                    throw new IllegalArgumentException("File content does not match DOC (OLE2) signature");
                }
            }
            case ".docx" -> validateDocxContent(content);
            default -> throw new IllegalArgumentException("Unsupported file extension");
        }
    }

    private void validateDocxContent(byte[] content) {
        if (!startsWith(content, ZIP_SIGNATURE)) {
            throw new IllegalArgumentException("File content does not match DOCX (ZIP) signature");
        }
        boolean hasContentTypes = false;
        boolean hasWordEntry = false;
        int entryCount = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw new IllegalArgumentException("DOCX archive exceeds maximum allowed entry count of " + MAX_ZIP_ENTRIES);
                }
                String name = entry.getName();
                if ("[Content_Types].xml".equals(name)) {
                    hasContentTypes = true;
                } else if (name != null && name.startsWith("word/") && !entry.isDirectory()) {
                    hasWordEntry = true;
                }
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid DOCX archive structure", e);
        }
        if (!hasContentTypes || !hasWordEntry) {
            throw new IllegalArgumentException("DOCX archive is missing required Word document entries");
        }
    }

    private boolean startsWith(byte[] content, byte[] prefix) {
        if (content.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
