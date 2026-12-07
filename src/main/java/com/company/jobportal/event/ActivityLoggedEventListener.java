package com.company.jobportal.event;

import com.company.jobportal.model.ActivityLog;
import com.company.jobportal.websocket.ActivityWebSocketHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Broadcasts persisted activity log entries over WebSocket strictly after the enclosing transaction commits.
 */
@Component
public class ActivityLoggedEventListener {
    private static final Logger logger = LoggerFactory.getLogger(ActivityLoggedEventListener.class);

    private final ActivityWebSocketHandler activityWebSocketHandler;

    public ActivityLoggedEventListener(ActivityWebSocketHandler activityWebSocketHandler) {
        this.activityWebSocketHandler = activityWebSocketHandler;
    }

    /**
     * Handles {@link ActivityLoggedEvent} only after transaction commit and isolates broadcast failures.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onActivityLogged(ActivityLoggedEvent event) {
        if (event == null || event.activityLog() == null) {
            return;
        }
        ActivityLog activityLog = event.activityLog();
        try {
            activityWebSocketHandler.broadcastActivity(activityLog);
        } catch (Exception ex) {
            logger.error("Failed to broadcast activity event id={} action={} after transaction commit: {}",
                    activityLog.getId(), activityLog.getAction(), ex.getMessage(), ex);
        }
    }
}
