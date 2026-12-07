package com.company.jobportal.config;

import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.MessageRepository;
import com.company.jobportal.repository.UserRepository;
import com.company.jobportal.service.ActivityLogService;
import com.zaxxer.hikari.HikariConfig;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DataSourceAndProfileConfigTest {

    @Test
    void detectVendorAndDriver_HandlesPostgresMysqlAndH2() {
        assertEquals(DataSourceConfig.DatabaseVendor.POSTGRESQL,
                DataSourceConfig.detectVendor("postgres://user:pass@ep-cool.neon.tech:5432/neondb?sslmode=require"));
        assertEquals(DataSourceConfig.DatabaseVendor.MYSQL,
                DataSourceConfig.detectVendor("jdbc:mysql://localhost:3306/jobportal?serverTimezone=UTC"));
        assertEquals(DataSourceConfig.DatabaseVendor.H2,
                DataSourceConfig.detectVendor("jdbc:h2:mem:jobportal"));

        assertEquals("org.postgresql.Driver",
                DataSourceConfig.resolveDriverClassName("jdbc:postgresql://localhost:5432/neondb", "org.h2.Driver"));
        assertEquals("com.mysql.cj.jdbc.Driver",
                DataSourceConfig.resolveDriverClassName("jdbc:mysql://localhost:3306/jobportal", "org.h2.Driver"));
        assertEquals("org.h2.Driver",
                DataSourceConfig.resolveDriverClassName("jdbc:h2:mem:jobportal", ""));
    }

    @Test
    void dataSourceConfig_ParsesDatabaseUrlAndHonorsMysqlFallbackDriver() {
        DataSourceConfig pgConfig = new DataSourceConfig(new MockEnvironment());
        ReflectionTestUtils.setField(pgConfig, "databaseUrl",
                "postgres://neonuser:secret@ep-demo.neon.tech:5432/neondb?sslmode=require");
        ReflectionTestUtils.setField(pgConfig, "pgPort", "5432");
        ReflectionTestUtils.setField(pgConfig, "pgSslMode", "require");
        ReflectionTestUtils.setField(pgConfig, "maximumPoolSize", 20);
        ReflectionTestUtils.setField(pgConfig, "minimumIdle", 5);
        ReflectionTestUtils.setField(pgConfig, "idleTimeout", 300000L);
        ReflectionTestUtils.setField(pgConfig, "connectionTimeout", 20000L);
        ReflectionTestUtils.setField(pgConfig, "maxLifetime", 1200000L);
        ReflectionTestUtils.setField(pgConfig, "poolName", "JobPortalProdHikariPool");

        HikariConfig pgHikari = pgConfig.buildHikariConfig();
        assertEquals("jdbc:postgresql://ep-demo.neon.tech:5432/neondb?sslmode=require", pgHikari.getJdbcUrl());
        assertEquals("org.postgresql.Driver", pgHikari.getDriverClassName());
        assertEquals("neonuser", pgHikari.getUsername());
        assertEquals("secret", pgHikari.getPassword());
        assertEquals(20, pgHikari.getMaximumPoolSize());
        assertEquals("JobPortalProdHikariPool", pgHikari.getPoolName());

        DataSourceConfig mysqlConfig = new DataSourceConfig(new MockEnvironment());
        ReflectionTestUtils.setField(mysqlConfig, "defaultUrl", "jdbc:mysql://db.internal:3306/jobportal");
        ReflectionTestUtils.setField(mysqlConfig, "defaultDriverClassName", "com.mysql.cj.jdbc.Driver");
        ReflectionTestUtils.setField(mysqlConfig, "defaultUsername", "jobuser");
        ReflectionTestUtils.setField(mysqlConfig, "defaultPassword", "jobpass");
        ReflectionTestUtils.setField(mysqlConfig, "maximumPoolSize", 10);
        ReflectionTestUtils.setField(mysqlConfig, "minimumIdle", 2);
        ReflectionTestUtils.setField(mysqlConfig, "idleTimeout", 300000L);
        ReflectionTestUtils.setField(mysqlConfig, "connectionTimeout", 20000L);
        ReflectionTestUtils.setField(mysqlConfig, "maxLifetime", 1800000L);
        ReflectionTestUtils.setField(mysqlConfig, "poolName", "JobPortalMySqlHikariPool");

        HikariConfig mysqlHikari = mysqlConfig.buildHikariConfig();
        assertEquals("jdbc:mysql://db.internal:3306/jobportal", mysqlHikari.getJdbcUrl());
        assertEquals("com.mysql.cj.jdbc.Driver", mysqlHikari.getDriverClassName());
    }

    @Test
    void productionProfiles_EnforceSecurityValidationAndVendorSpecificMigrations() throws Exception {
        Properties prod = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-prod.properties"));
        assertEquals("org.postgresql.Driver", prod.getProperty("spring.datasource.driver-class-name"));
        assertEquals("validate", prod.getProperty("spring.jpa.hibernate.ddl-auto"));
        assertEquals("true", prod.getProperty("spring.flyway.enabled"));
        assertEquals("false", prod.getProperty("spring.flyway.baseline-on-migrate"));
        assertEquals("classpath:db/migration/postgresql", prod.getProperty("spring.flyway.locations"));
        assertEquals("false", prod.getProperty("spring.h2.console.enabled"));
        assertEquals("false", prod.getProperty("app.demo-data.enabled"));
        assertEquals("${JWT_SECRET}", prod.getProperty("jwt.secret"));
        assertEquals("${APP_TIMEZONE:UTC}", prod.getProperty("app.timezone"));

        Properties mysql = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-mysql.properties"));
        assertEquals("com.mysql.cj.jdbc.Driver", mysql.getProperty("spring.datasource.driver-class-name"));
        assertEquals("validate", mysql.getProperty("spring.jpa.hibernate.ddl-auto"));
        assertEquals("true", mysql.getProperty("spring.flyway.enabled"));
        assertEquals("false", mysql.getProperty("spring.flyway.baseline-on-migrate"));
        assertEquals("classpath:db/migration/mysql", mysql.getProperty("spring.flyway.locations"));
        assertEquals("false", mysql.getProperty("spring.h2.console.enabled"));
        assertEquals("false", mysql.getProperty("app.demo-data.enabled"));
        assertEquals("${JWT_SECRET}", mysql.getProperty("jwt.secret"));
        assertEquals("${APP_TIMEZONE:UTC}", mysql.getProperty("app.timezone"));
    }

    @Test
    void dataInitializer_SkipsDemoSeedingOnNonH2Database() throws Exception {
        UserRepository userRepo = mock(UserRepository.class);
        JobListingRepository jobRepo = mock(JobListingRepository.class);
        ApplicationRepository appRepo = mock(ApplicationRepository.class);
        MessageRepository msgRepo = mock(MessageRepository.class);
        BCryptPasswordEncoder encoder = mock(BCryptPasswordEncoder.class);
        ActivityLogService activityLogService = mock(ActivityLogService.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);

        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getURL()).thenReturn("jdbc:postgresql://ep-neon.tech:5432/neondb");

        DataInitializer initializer = new DataInitializer(
                userRepo, jobRepo, appRepo, msgRepo, encoder, activityLogService, dataSource);
        initializer.run();

        verify(userRepo, never()).count();
        verify(userRepo, never()).save(any());
        verify(jobRepo, never()).save(any());
        verify(appRepo, never()).save(any());
    }
}
