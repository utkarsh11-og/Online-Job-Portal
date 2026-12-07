package com.company.jobportal.service;

import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface JobListingService {
    JobListing createJobListing(JobListing jobListing);
    Optional<JobListing> getJobListingById(Long id);
    List<JobListing> getAllJobListings();
    List<JobListing> getJobListingsByEmployerId(Long employerId);
    Page<JobListing> getJobListingsByEmployerId(Long employerId, Pageable pageable);
    List<JobListing> getJobListingsByStatus(String status);
    List<JobListing> getApprovedJobListings();
    Page<JobListing> getApprovedJobListings(Pageable pageable);
    List<JobListing> getPendingJobListings();
    List<JobListing> searchJobs(String keyword, String location, String jobType);
    Page<JobListing> searchJobs(String keyword, String location, String jobType, Pageable pageable);
    List<JobListing> getRecommendations(User jobSeeker);
    JobListing updateApprovalStatus(Long id, String approvalStatus);
    JobListing updateJobListing(JobListing jobListing);
    JobListing updateJobListing(Long id, JobListing jobListingDetails, User currentUser);
    void deleteJobListing(Long id);
    void deleteJobListing(Long id, User currentUser);
}