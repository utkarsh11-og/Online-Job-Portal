package com.company.jobportal.service;

import com.company.jobportal.model.ActivityLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.List;

public interface ActivityLogService {
    void logActivity(String userEmail, String userRole, String action, String details);
    List<ActivityLog> getRecentActivities();
    Page<ActivityLog> getActivities(Pageable pageable);
}
