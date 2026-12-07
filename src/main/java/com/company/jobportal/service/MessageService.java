package com.company.jobportal.service;

import com.company.jobportal.dto.MessageRequest;
import com.company.jobportal.model.Message;
import com.company.jobportal.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface MessageService {
    Message sendMessage(User sender, MessageRequest request);
    List<Message> getConversation(Long userId1, Long userId2);
    List<User> getRecentContacts(Long userId);
    List<Message> getInbox(Long userId);
    Page<Message> getInbox(Long userId, Pageable pageable);
    void detachJobListing(Long jobListingId);
}
