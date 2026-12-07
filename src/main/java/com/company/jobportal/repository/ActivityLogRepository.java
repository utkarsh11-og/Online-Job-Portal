package com.company.jobportal.repository;

import com.company.jobportal.model.ActivityLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;

public interface ActivityLogRepository extends JpaRepository<ActivityLog, Long> {
    List<ActivityLog> findTop50ByOrderByTimestampDesc();

    Page<ActivityLog> findAllByOrderByTimestampDesc(Pageable pageable);

    List<ActivityLog> findByTimestampAfterOrderByTimestampDesc(LocalDateTime since);

    @Query("SELECT COUNT(DISTINCT a.userEmail) FROM ActivityLog a WHERE a.timestamp >= :since AND a.userEmail IS NOT NULL")
    long countDistinctActiveUsersSince(@Param("since") LocalDateTime since);

    @Query("SELECT COUNT(a) FROM ActivityLog a WHERE a.timestamp >= :since")
    long countActivitiesSince(@Param("since") LocalDateTime since);

    @Query("SELECT a.action, COUNT(a) FROM ActivityLog a WHERE a.timestamp >= :since AND a.action IS NOT NULL GROUP BY a.action")
    List<Object[]> countActionsSince(@Param("since") LocalDateTime since);

    @Query("SELECT a.timestamp FROM ActivityLog a WHERE a.timestamp >= :since AND a.timestamp IS NOT NULL")
    List<LocalDateTime> findTimestampsSince(@Param("since") LocalDateTime since);
}
