package com.company.jobportal.repository;

import com.company.jobportal.model.JobListing;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface JobListingRepository extends JpaRepository<JobListing, Long> {
    @Override
    @EntityGraph(attributePaths = "employer")
    List<JobListing> findAll();

    @Override
    @EntityGraph(attributePaths = "employer")
    Optional<JobListing> findById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @EntityGraph(attributePaths = "employer")
    @Query("SELECT j FROM JobListing j WHERE j.id = :id")
    Optional<JobListing> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = "employer")
    List<JobListing> findByEmployerId(Long employerId);

    @EntityGraph(attributePaths = "employer")
    List<JobListing> findByEmployerIdOrderByCreatedAtDesc(Long employerId);

    @EntityGraph(attributePaths = "employer")
    Page<JobListing> findByEmployerIdOrderByCreatedAtDesc(Long employerId, Pageable pageable);

    @EntityGraph(attributePaths = "employer")
    List<JobListing> findByStatus(String status);

    @EntityGraph(attributePaths = "employer")
    List<JobListing> findByApprovalStatus(String approvalStatus);

    @EntityGraph(attributePaths = "employer")
    List<JobListing> findByStatusAndApprovalStatus(String status, String approvalStatus);

    @EntityGraph(attributePaths = "employer")
    Page<JobListing> findByStatusAndApprovalStatus(String status, String approvalStatus, Pageable pageable);

    @EntityGraph(attributePaths = "employer")
    @Query("SELECT j FROM JobListing j WHERE j.status = 'ACTIVE' AND j.approvalStatus = 'APPROVED' " +
           "AND (:keyword IS NULL OR LOWER(j.title) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
           "OR LOWER(j.description) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
           "OR LOWER(j.requirements) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
           "OR LOWER(COALESCE(j.companyName, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))) " +
           "AND (:location IS NULL OR LOWER(COALESCE(j.location, '')) LIKE LOWER(CONCAT('%', :location, '%'))) " +
           "AND (:jobType IS NULL OR LOWER(COALESCE(j.jobType, '')) LIKE LOWER(CONCAT('%', :jobType, '%'))) " +
           "ORDER BY j.createdAt DESC")
    List<JobListing> searchJobs(@Param("keyword") String keyword,
                                @Param("location") String location,
                                @Param("jobType") String jobType);

    @EntityGraph(attributePaths = "employer")
    @Query("SELECT j FROM JobListing j WHERE j.status = 'ACTIVE' AND j.approvalStatus = 'APPROVED' " +
           "AND (:keyword IS NULL OR LOWER(j.title) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
           "OR LOWER(j.description) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
           "OR LOWER(j.requirements) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
           "OR LOWER(COALESCE(j.companyName, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))) " +
           "AND (:location IS NULL OR LOWER(COALESCE(j.location, '')) LIKE LOWER(CONCAT('%', :location, '%'))) " +
           "AND (:jobType IS NULL OR LOWER(COALESCE(j.jobType, '')) LIKE LOWER(CONCAT('%', :jobType, '%'))) " +
           "ORDER BY j.createdAt DESC")
    Page<JobListing> searchJobs(@Param("keyword") String keyword,
                                @Param("location") String location,
                                @Param("jobType") String jobType,
                                Pageable pageable);

    long countByApprovalStatus(String approvalStatus);
    long countByStatus(String status);
    long countByStatusAndApprovalStatus(String status, String approvalStatus);
    long countByEmployerId(Long employerId);

    @Query("SELECT j.status, COUNT(j) FROM JobListing j GROUP BY j.status")
    List<Object[]> countJobsGroupedByStatus();

    @Query("SELECT j.approvalStatus, COUNT(j) FROM JobListing j GROUP BY j.approvalStatus")
    List<Object[]> countJobsGroupedByApprovalStatus();

    @Query("SELECT j.status, COUNT(j) FROM JobListing j WHERE j.employer.id = :employerId GROUP BY j.status")
    List<Object[]> countEmployerJobsGroupedByStatus(@Param("employerId") Long employerId);

    @Query("SELECT j.approvalStatus, COUNT(j) FROM JobListing j WHERE j.employer.id = :employerId GROUP BY j.approvalStatus")
    List<Object[]> countEmployerJobsGroupedByApprovalStatus(@Param("employerId") Long employerId);
}
