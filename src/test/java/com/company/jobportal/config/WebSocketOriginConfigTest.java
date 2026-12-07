package com.company.jobportal.config;

import com.company.jobportal.websocket.ActivityWebSocketHandler;
import com.company.jobportal.websocket.AuthenticationHandshakeInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePropertySource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class WebSocketOriginConfigTest {

    private final ActivityWebSocketHandler handler = mock(ActivityWebSocketHandler.class);
    private final AuthenticationHandshakeInterceptor interceptor = mock(AuthenticationHandshakeInterceptor.class);

    @Test
    void explicitOrigins_AcceptedAndParsed() {
        WebSocketConfig config = new WebSocketConfig(
                handler, interceptor, "http://localhost:8080, https://jobsphere.antideploy.app");

        assertArrayEquals(
                new String[]{"http://localhost:8080", "https://jobsphere.antideploy.app"},
                config.getAllowedOrigins());
    }

    @Test
    void blankOrWildcardOrigins_RejectedWithoutSilentFallback() {
        assertThrows(IllegalStateException.class, () -> new WebSocketConfig(handler, interceptor, null));
        assertThrows(IllegalStateException.class, () -> new WebSocketConfig(handler, interceptor, "   "));
        assertThrows(IllegalStateException.class, () -> new WebSocketConfig(handler, interceptor, "*"));
        assertThrows(IllegalStateException.class,
                () -> new WebSocketConfig(handler, interceptor, "http://localhost:8080, *"));
        assertThrows(IllegalStateException.class,
                () -> new WebSocketConfig(handler, interceptor, "https://*.antideploy.app"));
    }

    @Test
    void devAndProdProperties_IndependentlyConfigurableWithoutWildcardOrSharedSecret() throws Exception {
        StandardEnvironment devEnv = new StandardEnvironment();
        devEnv.getPropertySources().addFirst(new ResourcePropertySource(new ClassPathResource("application.properties")));

        StandardEnvironment prodEnv = new StandardEnvironment();
        prodEnv.getPropertySources().addFirst(new ResourcePropertySource(new ClassPathResource("application-prod.properties")));

        String devOrigins = devEnv.getProperty("websocket.allowed-origins");
        String prodOrigins = prodEnv.getProperty("websocket.allowed-origins");

        assertNotNull(devOrigins);
        assertNotNull(prodOrigins);
        assertNotEquals(devOrigins, prodOrigins);
        assertFalse(devOrigins.contains("*"));
        assertFalse(prodOrigins.contains("*"));
        assertTrue(devOrigins.contains("http://localhost:8080"));
        assertTrue(prodOrigins.contains("https://jobsphere.antideploy.app"));

        // Verify prod jwt.secret has no fallback when JWT_SECRET is absent
        assertThrows(IllegalArgumentException.class, () -> prodEnv.resolveRequiredPlaceholders("${jwt.secret}"));
        assertNotNull(devEnv.getProperty("jwt.secret"));
    }
}
