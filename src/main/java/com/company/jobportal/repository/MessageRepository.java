package com.company.jobportal.repository;

import com.company.jobportal.model.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface MessageRepository extends JpaRepository<Message, Long> {

    @EntityGraph(attributePaths = {"sender", "receiver", "jobListing"})
    @Query("SELECT m FROM Message m WHERE (m.sender.id = :user1 AND m.receiver.id = :user2) " +
           "OR (m.sender.id = :user2 AND m.receiver.id = :user1) ORDER BY m.sentAt ASC")
    List<Message> findConversation(@Param("user1") Long user1, @Param("user2") Long user2);

    @EntityGraph(attributePaths = {"sender", "receiver", "jobListing"})
    List<Message> findByReceiverIdOrderBySentAtDesc(Long receiverId);

    @EntityGraph(attributePaths = {"sender", "receiver", "jobListing"})
    Page<Message> findByReceiverIdOrderBySentAtDesc(Long receiverId, Pageable pageable);

    @EntityGraph(attributePaths = {"sender", "receiver", "jobListing"})
    List<Message> findBySenderIdOrderBySentAtDesc(Long senderId);

    long countBySenderIdOrReceiverId(Long senderId, Long receiverId);

    List<Message> findByJobListingId(Long jobListingId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Message m SET m.jobListing = null WHERE m.jobListing.id = :jobListingId")
    int detachJobListingByJobId(@Param("jobListingId") Long jobListingId);

    @Query("SELECT DISTINCT m.receiver.id FROM Message m WHERE m.sender.id = :userId UNION " +
           "SELECT DISTINCT m.sender.id FROM Message m WHERE m.receiver.id = :userId")
    List<Long> findDistinctContactUserIds(@Param("userId") Long userId);
}
