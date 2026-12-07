package com.company.jobportal.security;

import com.company.jobportal.JobPortalApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class JwtUtilsValidationTest {

    private JwtUtils createJwtUtils(String secret) {
        JwtUtils jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "SECRET", secret);
        ReflectionTestUtils.setField(jwtUtils, "jwtExpirationMs", 60_000L);
        return jwtUtils;
    }

    private String generateBase64Secret(int byteLength) {
        byte[] bytes = new byte[byteLength];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void validateJwtConfiguration_Valid32ByteBase64Secret_SucceedsAndSignsTokens() {
        String validSecret = generateBase64Secret(32);
        JwtUtils jwtUtils = createJwtUtils(validSecret);

        assertDoesNotThrow(jwtUtils::validateJwtConfiguration);

        UserDetails user = User.withUsername("admin@jobportal.com")
                .password("unused")
                .authorities("ROLE_ADMIN")
                .build();
        String token = jwtUtils.generateToken(user);
        assertTrue(jwtUtils.isTokenValid(token, user));
    }

    @Test
    void validateJwtConfiguration_NullBlankInvalidOrWeakSecret_FailsDuringInit() {
        assertThrows(IllegalStateException.class, () -> createJwtUtils(null).validateJwtConfiguration());
        assertThrows(IllegalStateException.class, () -> createJwtUtils("   ").validateJwtConfiguration());
        assertThrows(IllegalStateException.class, () -> createJwtUtils("not!valid!base64!").validateJwtConfiguration());

        String weakSecret16Bytes = generateBase64Secret(16);
        assertThrows(IllegalStateException.class, () -> createJwtUtils(weakSecret16Bytes).validateJwtConfiguration());
    }

    @Test
    void prodProfileStartup_MissingOrInvalidJwtSecret_FailsStartupImmediately() {
        // 1. Missing JWT_SECRET in prod profile must fail startup (no fallback)
        assertThrows(Exception.class, () -> {
            try (ConfigurableApplicationContext ignored = new SpringApplicationBuilder(JobPortalApplication.class)
                    .web(WebApplicationType.NONE)
                    .profiles("prod")
                    .run(
                            "--DATABASE_URL=jdbc:h2:mem:prodmissing;DB_CLOSE_DELAY=-1",
                            "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
                    )) {
                fail("Startup should fail when JWT_SECRET is missing in prod profile");
            }
        });

        // 2. Blank JWT_SECRET in prod profile must fail startup during @PostConstruct
        Throwable blankEx = assertThrows(Exception.class, () -> {
            try (ConfigurableApplicationContext ignored = new SpringApplicationBuilder(JobPortalApplication.class)
                    .web(WebApplicationType.NONE)
                    .profiles("prod")
                    .run(
                            "--JWT_SECRET=",
                            "--DATABASE_URL=jdbc:h2:mem:prodblank;DB_CLOSE_DELAY=-1",
                            "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
                    )) {
                fail("Startup should fail when JWT_SECRET is blank");
            }
        });
        assertTrue(containsMessage(blankEx, "jwt.secret"));

        // 3. Weak (< 32 bytes) JWT_SECRET in prod profile must fail startup during @PostConstruct
        String weakSecret = generateBase64Secret(16);
        Throwable weakEx = assertThrows(Exception.class, () -> {
            try (ConfigurableApplicationContext ignored = new SpringApplicationBuilder(JobPortalApplication.class)
                    .web(WebApplicationType.NONE)
                    .profiles("prod")
                    .run(
                            "--JWT_SECRET=" + weakSecret,
                            "--DATABASE_URL=jdbc:h2:mem:prodweak;DB_CLOSE_DELAY=-1",
                            "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
                    )) {
                fail("Startup should fail when JWT_SECRET decodes to fewer than 32 bytes");
            }
        });
        assertTrue(containsMessage(weakEx, "jwt.secret"));
    }

    @Test
    void prodProfileStartup_ValidSecret_Succeeds() {
        String strongSecret = generateBase64Secret(48);
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(JobPortalApplication.class)
                .web(WebApplicationType.NONE)
                .profiles("prod")
                .run(
                        "--JWT_SECRET=" + strongSecret,
                        "--DATABASE_URL=jdbc:h2:mem:prodvalid;DB_CLOSE_DELAY=-1",
                        "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
                )) {
            JwtUtils jwtUtils = ctx.getBean(JwtUtils.class);
            UserDetails user = new User("admin@jobportal.com", "pw", Collections.emptyList());
            String token = jwtUtils.generateToken(user);
            assertTrue(jwtUtils.isTokenValid(token, user));
        }
    }

    private boolean containsMessage(Throwable t, String needle) {
        Throwable cur = t;
        while (cur != null) {
            if (cur.getMessage() != null && cur.getMessage().contains(needle)) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}
