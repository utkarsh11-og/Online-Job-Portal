package com.company.jobportal.service;

import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Optional;

public interface FileUploadService {
    UploadedFile storeFile(MultipartFile file, User owner) throws IOException;
    Resource loadFileAsResource(String fileName);
    boolean isAuthorizedToDownload(String fileName, User user);
    Optional<UploadedFile> getFileMetadata(String fileName);
    void validateSafeFileName(String fileName);
    boolean hasRemainingReferences(String storedFileName, Long excludedUserId);
    boolean deleteMetadataIfUnreferenced(UploadedFile uploadedFile, Long excludedUserId);
    void deletePhysicalFile(String storedFileName) throws IOException;
}
