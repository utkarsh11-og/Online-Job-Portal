package com.company.jobportal.service;

import com.company.jobportal.dto.MessageRequest;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.Message;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.MessageRepository;
import com.company.jobportal.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class MessageServiceImpl implements MessageService {

    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final JobListingRepository jobListingRepository;
    private final ActivityLogService activityLogService;

    public MessageServiceImpl(MessageRepository messageRepository,
                              UserRepository userRepository,
                              JobListingRepository jobListingRepository,
                              ActivityLogService activityLogService) {
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.jobListingRepository = jobListingRepository;
        this.activityLogService = activityLogService;
    }

    @Override
    @Transactional
    public Message sendMessage(User sender, MessageRequest request) {
        User receiver = userRepository.findById(request.getReceiverId())
                .orElseThrow(() -> new RuntimeException("Receiver not found with ID: " + request.getReceiverId()));

        JobListing jobListing = null;
        if (request.getJobListingId() != null) {
            jobListing = jobListingRepository.findById(request.getJobListingId()).orElse(null);
        }

        Message message = new Message();
        message.setSender(sender);
        message.setReceiver(receiver);
        message.setJobListing(jobListing);
        message.setContent(request.getContent());

        Message saved = messageRepository.save(message);
        activityLogService.logActivity(sender.getEmail(), sender.getRole(),
                "MESSAGE_SENT", "Sent message to " + receiver.getName());
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Message> getConversation(Long userId1, Long userId2) {
        return messageRepository.findConversation(userId1, userId2);
    }

    @Override
    @Transactional(readOnly = true)
    public List<User> getRecentContacts(Long userId) {
        List<Long> contactIds = messageRepository.findDistinctContactUserIds(userId);
        List<Long> filteredIds = contactIds.stream()
                .filter(id -> id != null && !id.equals(userId))
                .toList();
        if (filteredIds.isEmpty()) {
            return List.of();
        }
        return userRepository.findAllById(filteredIds);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Message> getInbox(Long userId) {
        return messageRepository.findByReceiverIdOrderBySentAtDesc(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Message> getInbox(Long userId, Pageable pageable) {
        return messageRepository.findByReceiverIdOrderBySentAtDesc(userId, pageable);
    }

    @Override
    @Transactional
    public void detachJobListing(Long jobListingId) {
        messageRepository.detachJobListingByJobId(jobListingId);
    }
}
