package com.company.jobportal.repository;

import com.company.jobportal.model.UploadedFile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UploadedFileRepository extends JpaRepository<UploadedFile, Long> {
    @EntityGraph(attributePaths = "owner")
    Optional<UploadedFile> findByStoredFileName(String storedFileName);

    List<UploadedFile> findByOwnerId(Long ownerId);
}
