package com.company.jobportal.service;

import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileUploadServiceTest {

    @TempDir
    Path tempDir;

    @Mock
    private UploadedFileRepository uploadedFileRepository;

    @Mock
    private ApplicationRepository applicationRepository;

    private FileUploadServiceImpl fileUploadService;
    private User owner;

    @BeforeEach
    void setUp() {
        fileUploadService = new FileUploadServiceImpl(
                tempDir.toString(),
                uploadedFileRepository,
                applicationRepository
        );
        owner = new User();
        owner.setId(42L);
        owner.setEmail("seeker@example.com");
        owner.setRole("JOB_SEEKER");
    }

    private byte[] validPdfBytes() {
        return "%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    }

    private byte[] validDocBytes() {
        return new byte[]{
                (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
                (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1,
                0x00, 0x00, 0x00, 0x00
        };
    }

    private byte[] validDocxBytes() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<w:document/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    private byte[] nonWordZipBytes() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("random.txt"));
            zos.write("not a docx".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    @Test
    void storeFile_ValidPdfDocDocx_AndCaseInsensitiveExtension_Succeeds() throws IOException {
        when(uploadedFileRepository.save(any(UploadedFile.class))).thenAnswer(inv -> inv.getArgument(0));

        MockMultipartFile pdf = new MockMultipartFile(
                "file", "Resume.PDF", "application/pdf", validPdfBytes());
        UploadedFile savedPdf = fileUploadService.storeFile(pdf, owner);
        assertTrue(savedPdf.getStoredFileName().endsWith(".pdf"));
        assertTrue(Files.exists(tempDir.resolve(savedPdf.getStoredFileName())));

        MockMultipartFile doc = new MockMultipartFile(
                "file", "cv.doc", "application/msword", validDocBytes());
        UploadedFile savedDoc = fileUploadService.storeFile(doc, owner);
        assertTrue(savedDoc.getStoredFileName().endsWith(".doc"));

        MockMultipartFile docx = new MockMultipartFile(
                "file", "cv.Docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                validDocxBytes());
        UploadedFile savedDocx = fileUploadService.storeFile(docx, owner);
        assertTrue(savedDocx.getStoredFileName().endsWith(".docx"));

        Resource loaded = fileUploadService.loadFileAsResource(savedPdf.getStoredFileName());
        assertTrue(loaded.exists());
    }

    @Test
    void storeFile_DisallowedExtensions_ThrowsIllegalArgumentException() {
        MockMultipartFile html = new MockMultipartFile(
                "file", "xss.html", "text/html", "<html><script>alert(1)</script></html>".getBytes());
        MockMultipartFile svg = new MockMultipartFile(
                "file", "xss.svg", "image/svg+xml", "<svg onload=alert(1)/>".getBytes());
        MockMultipartFile exe = new MockMultipartFile(
                "file", "payload.exe", "application/octet-stream", "MZ".getBytes());

        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(html, owner));
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(svg, owner));
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(exe, owner));
    }

    @Test
    void storeFile_MimeMismatch_ThrowsIllegalArgumentException() {
        MockMultipartFile pdfWithHtmlMime = new MockMultipartFile(
                "file", "resume.pdf", "text/html", validPdfBytes());
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(pdfWithHtmlMime, owner));
    }

    @Test
    void storeFile_SpoofedContent_ThrowsIllegalArgumentException() throws IOException {
        MockMultipartFile htmlAsPdf = new MockMultipartFile(
                "file", "evil.pdf", "application/pdf", "<script>alert(1)</script>".getBytes());
        MockMultipartFile textAsDoc = new MockMultipartFile(
                "file", "evil.doc", "application/msword", "not ole2".getBytes());
        MockMultipartFile zipAsDocx = new MockMultipartFile(
                "file", "evil.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                nonWordZipBytes());

        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(htmlAsPdf, owner));
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(textAsDoc, owner));
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(zipAsDocx, owner));
    }

    @Test
    void storeFile_EmptyOrOversized_ThrowsIllegalArgumentException() {
        MockMultipartFile empty = new MockMultipartFile(
                "file", "empty.pdf", "application/pdf", new byte[0]);
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(empty, owner));

        byte[] oversized = new byte[(int) FileUploadServiceImpl.MAX_FILE_SIZE_BYTES + 1];
        System.arraycopy(validPdfBytes(), 0, oversized, 0, 5);
        MockMultipartFile bigPdf = new MockMultipartFile(
                "file", "huge.pdf", "application/pdf", oversized);
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.storeFile(bigPdf, owner));
    }

    @Test
    void pathTraversal_RejectedOnUploadAndDownload() {
        MockMultipartFile traversalUpload = new MockMultipartFile(
                "file", "../evil.pdf", "application/pdf", validPdfBytes());
        assertThrows(SecurityException.class, () -> fileUploadService.storeFile(traversalUpload, owner));

        MockMultipartFile separatorUpload = new MockMultipartFile(
                "file", "sub/evil.pdf", "application/pdf", validPdfBytes());
        assertThrows(SecurityException.class, () -> fileUploadService.storeFile(separatorUpload, owner));

        assertThrows(SecurityException.class, () -> fileUploadService.loadFileAsResource("../application.properties"));
        assertThrows(SecurityException.class, () -> fileUploadService.loadFileAsResource("sub\\secret.pdf"));
        assertThrows(IllegalArgumentException.class, () -> fileUploadService.loadFileAsResource("   "));
    }

    @Test
    void storeFile_DocxWithMoreThanMaxZipEntries_ThrowsIllegalArgumentException() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<w:document/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            for (int i = 0; i < FileUploadServiceImpl.MAX_ZIP_ENTRIES; i++) {
                zos.putNextEntry(new ZipEntry("word/extra_" + i + ".xml"));
                zos.closeEntry();
            }
        }

        MockMultipartFile manyEntriesDocx = new MockMultipartFile(
                "file", "excessive.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                baos.toByteArray());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> fileUploadService.storeFile(manyEntriesDocx, owner));
        assertTrue(ex.getMessage().contains("maximum allowed entry count"));
    }
}
