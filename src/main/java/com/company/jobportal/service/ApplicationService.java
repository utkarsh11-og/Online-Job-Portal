package com.company.jobportal.service;

import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface ApplicationService {
    Application applyForJob(User jobSeeker, ApplicationRequest request);
    Optional<Application> getApplicationById(Long id);
    List<Application> getApplicationsByJobSeeker(Long jobSeekerId);
    Page<Application> getApplicationsByJobSeeker(Long jobSeekerId, Pageable pageable);
    List<Application> getApplicationsByJobListing(Long jobListingId);
    List<Application> getApplicationsByEmployer(Long employerId);
    Page<Application> getApplicationsByEmployer(Long employerId, Pageable pageable);
    Application updateApplicationStatus(Long applicationId, String status, User currentUser);
    Application overrideApplicationStatus(Long applicationId, String status, User adminUser);
    void deleteApplication(Long id);
    void deleteApplication(Long id, User currentUser);
    boolean hasApplied(Long jobListingId, Long jobSeekerId);
    List<Application> getAllApplications();
    Page<Application> getAllApplications(Pageable pageable);
}
