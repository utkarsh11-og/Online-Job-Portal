package com.company.jobportal.repository;

import com.company.jobportal.model.User;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    List<User> findByRole(String role);
    long countByRole(String role);

    @Query("SELECT u.role, COUNT(u) FROM User u GROUP BY u.role")
    List<Object[]> countUsersGroupedByRole();

    @Query("SELECT CASE WHEN COUNT(u) > 0 THEN true ELSE false END FROM User u " +
           "WHERE u.id <> :excludedUserId AND u.resumeUrl IS NOT NULL " +
           "AND (TRIM(u.resumeUrl) = :fileUrl OR TRIM(u.resumeUrl) = :fileName)")
    boolean existsByIdNotAndResumeReference(@Param("excludedUserId") Long excludedUserId,
                                            @Param("fileUrl") String fileUrl,
                                            @Param("fileName") String fileName);

    @Query("SELECT CASE WHEN COUNT(u) > 0 THEN true ELSE false END FROM User u " +
           "WHERE u.resumeUrl IS NOT NULL " +
           "AND (TRIM(u.resumeUrl) = :fileUrl OR TRIM(u.resumeUrl) = :fileName)")
    boolean existsByResumeReference(@Param("fileUrl") String fileUrl,
                                    @Param("fileName") String fileName);
}
