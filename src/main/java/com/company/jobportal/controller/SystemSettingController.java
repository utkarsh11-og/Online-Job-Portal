package com.company.jobportal.controller;

import com.company.jobportal.dto.request.SystemSettingUpdateRequest;
import com.company.jobportal.dto.response.SystemSettingResponse;
import com.company.jobportal.mapper.DtoMapper;
import com.company.jobportal.model.SystemSetting;
import com.company.jobportal.service.SystemSettingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/settings")
@PreAuthorize("hasRole('ADMIN')")
public class SystemSettingController {
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final SystemSettingService systemSettingService;

    public SystemSettingController(SystemSettingService systemSettingService) {
        this.systemSettingService = systemSettingService;
    }

    @GetMapping
    public ResponseEntity<List<SystemSettingResponse>> getAllSettings() {
        return ResponseEntity.ok(DtoMapper.toSystemSettingResponses(systemSettingService.getAllSettings()));
    }

    @GetMapping("/{key}")
    public ResponseEntity<SystemSettingResponse> getSettingByKey(@PathVariable("key") String key) {
        SystemSetting setting = systemSettingService.getSettingByKey(key);
        if (setting == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(DtoMapper.toSystemSettingResponse(setting));
    }

    @PutMapping("/{key}")
    public ResponseEntity<?> updateSetting(@PathVariable("key") String key, @Valid @RequestBody SystemSettingUpdateRequest body) {
        String value = body != null ? body.getValue() : null;
        String description = body != null ? body.getDescription() : null;
        String normalizedValue = validateAndNormalizeSetting(key, value);
        SystemSetting updated = systemSettingService.updateSetting(key, normalizedValue, description);
        return ResponseEntity.ok(DtoMapper.toSystemSettingResponse(updated));
    }

    @PostMapping("/bulk")
    public ResponseEntity<Map<String, String>> updateBulkSettings(@RequestBody Map<String, String> settings) {
        if (settings == null || settings.isEmpty()) {
            throw new IllegalArgumentException("Settings map must not be empty");
        }
        Map<String, String> validated = new LinkedHashMap<>();
        settings.forEach((key, val) -> validated.put(key, validateAndNormalizeSetting(key, val)));
        systemSettingService.updateSettings(validated);
        return ResponseEntity.ok(Map.of("message", "Settings updated successfully"));
    }

    private String validateAndNormalizeSetting(String key, String value) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Setting key is required");
        }
        if (value == null) {
            throw new IllegalArgumentException("Setting value is required for " + key);
        }
        String trimmed = value.trim();
        if (trimmed.length() > 1000) {
            throw new IllegalArgumentException("Setting value for " + key + " must not exceed 1000 characters");
        }
        String normalizedKey = key.trim().toUpperCase(Locale.ROOT);
        return switch (normalizedKey) {
            case "AUTO_APPROVE_JOBS", "ALLOW_REGISTRATION" -> {
                if (!"true".equalsIgnoreCase(trimmed) && !"false".equalsIgnoreCase(trimmed)) {
                    throw new IllegalArgumentException(normalizedKey + " must be 'true' or 'false'");
                }
                yield trimmed.toLowerCase(Locale.ROOT);
            }
            case "MAX_APPLICATIONS_PER_DAY" -> {
                try {
                    int parsed = Integer.parseInt(trimmed);
                    if (parsed < 1 || parsed > 10000) {
                        throw new IllegalArgumentException("MAX_APPLICATIONS_PER_DAY must be between 1 and 10000");
                    }
                    yield String.valueOf(parsed);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("MAX_APPLICATIONS_PER_DAY must be a valid positive integer");
                }
            }
            case "ADMIN_EMAIL" -> {
                if (trimmed.length() > 255 || !EMAIL_PATTERN.matcher(trimmed).matches()) {
                    throw new IllegalArgumentException("ADMIN_EMAIL must be a valid email address");
                }
                yield trimmed;
            }
            case "SITE_NAME" -> {
                if (trimmed.isEmpty() || trimmed.length() > 255) {
                    throw new IllegalArgumentException("SITE_NAME must be between 1 and 255 characters");
                }
                yield trimmed;
            }
            default -> trimmed;
        };
    }
}
