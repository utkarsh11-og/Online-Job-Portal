package com.company.jobportal.service;

import com.company.jobportal.event.ActivityLoggedEvent;
import com.company.jobportal.event.ActivityLoggedEventListener;
import com.company.jobportal.model.ActivityLog;
import com.company.jobportal.repository.ActivityLogRepository;
import com.company.jobportal.websocket.ActivityWebSocketHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ActivityLogServiceAndListenerTest {

    @Mock
    private ActivityLogRepository activityLogRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @InjectMocks
    private ActivityLogServiceImpl activityLogService;

    @Mock
    private ActivityWebSocketHandler activityWebSocketHandler;

    @InjectMocks
    private ActivityLoggedEventListener activityLoggedEventListener;

    @Test
    void logActivity_PersistsLogAndPublishesActivityLoggedEvent() {
        when(activityLogRepository.save(any(ActivityLog.class))).thenAnswer(invocation -> {
            ActivityLog arg = invocation.getArgument(0);
            arg.setId(42L);
            return arg;
        });

        activityLogService.logActivity("admin@jobportal.com", "ADMIN", "TEST_ACTION", "Test details");

        verify(activityLogRepository, times(1)).save(any(ActivityLog.class));

        ArgumentCaptor<Object> eventCaptor = ArgumentCaptor.forClass(Object.class);
        verify(applicationEventPublisher, times(1)).publishEvent(eventCaptor.capture());

        assertInstanceOf(ActivityLoggedEvent.class, eventCaptor.getValue());
        ActivityLoggedEvent published = (ActivityLoggedEvent) eventCaptor.getValue();
        assertNotNull(published.activityLog());
        assertEquals(42L, published.activityLog().getId());
        assertEquals("TEST_ACTION", published.activityLog().getAction());
        assertEquals("Test details", published.activityLog().getDetails());
    }

    @Test
    void onActivityLogged_InvokesWebSocketBroadcast() {
        ActivityLog log = new ActivityLog("admin@jobportal.com", "ADMIN", "JOB_POSTED", "Created job");
        log.setId(7L);

        activityLoggedEventListener.onActivityLogged(new ActivityLoggedEvent(log));

        verify(activityWebSocketHandler, times(1)).broadcastActivity(log);
    }

    @Test
    void onActivityLogged_NullEventOrNullLog_DoesNotInvokeHandler() {
        activityLoggedEventListener.onActivityLogged(null);
        activityLoggedEventListener.onActivityLogged(new ActivityLoggedEvent(null));

        verifyNoInteractions(activityWebSocketHandler);
    }

    @Test
    void onActivityLogged_RuntimeExceptionFromWebSocket_IsIsolatedAndNotRethrown() {
        ActivityLog log = new ActivityLog("admin@jobportal.com", "ADMIN", "JOB_POSTED", "Created job");
        log.setId(9L);
        doThrow(new RuntimeException("Simulated WS session failure"))
                .when(activityWebSocketHandler).broadcastActivity(log);

        assertDoesNotThrow(() -> activityLoggedEventListener.onActivityLogged(new ActivityLoggedEvent(log)));
        verify(activityWebSocketHandler, times(1)).broadcastActivity(log);
    }

    @Test
    void listenerMethod_ConfiguredForAfterCommitWithoutFallbackExecution() throws NoSuchMethodException {
        Method method = ActivityLoggedEventListener.class.getMethod("onActivityLogged", ActivityLoggedEvent.class);
        TransactionalEventListener annotation = method.getAnnotation(TransactionalEventListener.class);

        assertNotNull(annotation);
        assertEquals(TransactionPhase.AFTER_COMMIT, annotation.phase());
        assertFalse(annotation.fallbackExecution());
    }
}
