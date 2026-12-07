package com.company.jobportal.repository;

import com.company.jobportal.model.Application;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ApplicationRepository extends JpaRepository<Application, Long> {
    @Override
    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    List<Application> findAll();

    @Override
    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    Page<Application> findAll(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    Optional<Application> findById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    @Query("SELECT a FROM Application a WHERE a.id = :id")
    Optional<Application> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    List<Application> findByJobSeekerIdOrderByAppliedAtDesc(Long jobSeekerId);

    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    Page<Application> findByJobSeekerIdOrderByAppliedAtDesc(Long jobSeekerId, Pageable pageable);

    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    List<Application> findByJobListingIdOrderByAppliedAtDesc(Long jobListingId);

    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    List<Application> findByJobListingEmployerIdOrderByAppliedAtDesc(Long employerId);

    @EntityGraph(attributePaths = {"jobSeeker", "jobListing", "jobListing.employer"})
    Page<Application> findByJobListingEmployerIdOrderByAppliedAtDesc(Long employerId, Pageable pageable);

    boolean existsByJobListingIdAndJobSeekerId(Long jobListingId, Long jobSeekerId);
    Optional<Application> findByJobListingIdAndJobSeekerId(Long jobListingId, Long jobSeekerId);
    long countByStatus(String status);
    long countByJobListingEmployerId(Long employerId);
    long countByJobSeekerId(Long jobSeekerId);
    long countByJobListingId(Long jobListingId);
    long countByJobSeekerIdAndAppliedAtGreaterThanEqualAndAppliedAtLessThan(
            Long jobSeekerId, LocalDateTime startInclusive, LocalDateTime endExclusive);

    @Query("SELECT a.status, COUNT(a) FROM Application a GROUP BY a.status")
    List<Object[]> countApplicationsGroupedByStatus();

    @Query("SELECT a.status, COUNT(a) FROM Application a WHERE a.jobListing.employer.id = :employerId GROUP BY a.status")
    List<Object[]> countEmployerApplicationsGroupedByStatus(@Param("employerId") Long employerId);

    @Query("SELECT a.jobListing.title, COUNT(a) FROM Application a WHERE a.jobListing.employer.id = :employerId GROUP BY a.jobListing.id, a.jobListing.title")
    List<Object[]> countApplicantsPerJobByEmployerId(@Param("employerId") Long employerId);

    @Query("SELECT a.status, COUNT(a) FROM Application a WHERE a.jobSeeker.id = :jobSeekerId GROUP BY a.status")
    List<Object[]> countJobSeekerApplicationsGroupedByStatus(@Param("jobSeekerId") Long jobSeekerId);

    @Query("SELECT CASE WHEN COUNT(a) > 0 THEN true ELSE false END FROM Application a " +
           "WHERE a.resumeUrl IS NOT NULL " +
           "AND (TRIM(a.resumeUrl) = :fileUrl OR TRIM(a.resumeUrl) = :fileName)")
    boolean existsByResumeReference(@Param("fileUrl") String fileUrl,
                                    @Param("fileName") String fileName);

    @Query("SELECT CASE WHEN COUNT(a) > 0 THEN true ELSE false END FROM Application a " +
           "WHERE a.jobListing.employer.id = :employerId " +
           "AND a.jobSeeker.id = :fileOwnerId " +
           "AND (a.resumeUrl = :fileUrl OR a.resumeUrl = :fileName)")
    boolean existsForEmployerAndResume(@Param("employerId") Long employerId,
                                       @Param("fileOwnerId") Long fileOwnerId,
                                       @Param("fileUrl") String fileUrl,
                                       @Param("fileName") String fileName);
}
