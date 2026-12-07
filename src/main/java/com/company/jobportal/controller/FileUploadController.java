package com.company.jobportal.controller;

import com.company.jobportal.dto.response.FileUploadResponse;
import com.company.jobportal.mapper.DtoMapper;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.service.FileUploadService;
import com.company.jobportal.service.UserService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/files")
public class FileUploadController {
    private final FileUploadService fileUploadService;
    private final UserService userService;

    public FileUploadController(FileUploadService fileUploadService, UserService userService) {
        this.fileUploadService = fileUploadService;
        this.userService = userService;
    }

    private User getAuthenticatedUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return null;
        }
        return userService.getUserByEmail(authentication.getName()).orElse(null);
    }

    @PreAuthorize("hasAnyRole('JOB_SEEKER', 'ADMIN')")
    @PostMapping("/upload")
    public ResponseEntity<?> uploadFile(@RequestParam("file") MultipartFile file) {
        User currentUser = getAuthenticatedUser();
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            UploadedFile uploadedFile = fileUploadService.storeFile(file, currentUser);
            FileUploadResponse response = DtoMapper.toFileUploadResponse(uploadedFile);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | SecurityException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        } catch (IOException ex) {
            return ResponseEntity.internalServerError().body(Map.of("error", "Could not upload file"));
        }
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{fileName:.+}")
    public ResponseEntity<Resource> downloadFile(@PathVariable("fileName") String fileName) {
        User currentUser = getAuthenticatedUser();
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        try {
            fileUploadService.validateSafeFileName(fileName);
        } catch (IllegalArgumentException | SecurityException ex) {
            return ResponseEntity.badRequest().build();
        }

        if (!fileUploadService.isAuthorizedToDownload(fileName, currentUser)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        Resource resource;
        try {
            resource = fileUploadService.loadFileAsResource(fileName);
        } catch (SecurityException ex) {
            return ResponseEntity.badRequest().build();
        } catch (IllegalStateException ex) {
            return ResponseEntity.notFound().build();
        }

        String lowerName = fileName.toLowerCase(Locale.ROOT);
        String contentType = "application/octet-stream";
        if (lowerName.endsWith(".pdf")) {
            contentType = "application/pdf";
        } else if (lowerName.endsWith(".doc")) {
            contentType = "application/msword";
        } else if (lowerName.endsWith(".docx")) {
            contentType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        }

        String downloadFileName = resource.getFilename() != null ? resource.getFilename() : fileName;
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(downloadFileName)
                .build();

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(resource);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleMaxSizeException(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(413).body(Map.of("error", "File size exceeds maximum limit of 10 MB"));
    }
}
