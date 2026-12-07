package com.company.jobportal.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.Hibernate;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "activity_logs")
public class ActivityLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String userEmail;

    private String userRole;

    @Column(nullable = false)
    private String action; // e.g. "USER_REGISTERED", "JOB_POSTED", "APPLICATION_SUBMITTED", "STATUS_UPDATED"

    @Column(nullable = false, length = 1000)
    private String details;

    private LocalDateTime timestamp;

    public ActivityLog(String userEmail, String userRole, String action, String details) {
        this.userEmail = userEmail;
        this.userRole = userRole;
        this.action = action;
        this.details = details;
        this.timestamp = LocalDateTime.now();
    }

    @PrePersist
    protected void onCreate() {
        if (timestamp == null) {
            timestamp = LocalDateTime.now();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ActivityLog other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }

    @Override
    public String toString() {
        return "ActivityLog(id=" + id + ", action=" + action + ", timestamp=" + timestamp + ")";
    }
}
