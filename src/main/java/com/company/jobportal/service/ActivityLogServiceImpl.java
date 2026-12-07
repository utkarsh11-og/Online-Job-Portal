package com.company.jobportal.service;

import com.company.jobportal.event.ActivityLoggedEvent;
import com.company.jobportal.model.ActivityLog;
import com.company.jobportal.repository.ActivityLogRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ActivityLogServiceImpl implements ActivityLogService {
    private final ActivityLogRepository activityLogRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    public ActivityLogServiceImpl(ActivityLogRepository activityLogRepository,
                                  ApplicationEventPublisher applicationEventPublisher) {
        this.activityLogRepository = activityLogRepository;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    @Transactional
    public void logActivity(String userEmail, String userRole, String action, String details) {
        ActivityLog log = new ActivityLog(userEmail, userRole, action, details);
        ActivityLog saved = activityLogRepository.save(log);
        applicationEventPublisher.publishEvent(new ActivityLoggedEvent(saved));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ActivityLog> getRecentActivities() {
        return activityLogRepository.findTop50ByOrderByTimestampDesc();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ActivityLog> getActivities(Pageable pageable) {
        return activityLogRepository.findAllByOrderByTimestampDesc(pageable);
    }
}
