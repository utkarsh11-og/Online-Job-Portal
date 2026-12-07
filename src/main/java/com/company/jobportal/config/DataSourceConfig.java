package com.company.jobportal.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.net.URI;
import java.util.Arrays;
import java.util.Locale;

@Configuration
public class DataSourceConfig {

    private static final Logger logger = LoggerFactory.getLogger(DataSourceConfig.class);

    public enum DatabaseVendor {
        POSTGRESQL,
        MYSQL,
        H2
    }

    @Value("${DATABASE_URL:#{null}}")
    private String databaseUrl;

    @Value("${PGHOST:#{null}}")
    private String pgHost;

    @Value("${PGPORT:5432}")
    private String pgPort;

    @Value("${PGDATABASE:#{null}}")
    private String pgDatabase;

    @Value("${PGUSER:#{null}}")
    private String pgUser;

    @Value("${PGPASSWORD:#{null}}")
    private String pgPassword;

    @Value("${PGSSLMODE:require}")
    private String pgSslMode;

    @Value("${spring.datasource.url:jdbc:h2:mem:jobportal}")
    private String defaultUrl;

    @Value("${spring.datasource.driver-class-name:${spring.datasource.driverClassName:}}")
    private String defaultDriverClassName;

    @Value("${spring.datasource.username:sa}")
    private String defaultUsername;

    @Value("${spring.datasource.password:password}")
    private String defaultPassword;

    @Value("${spring.datasource.hikari.maximum-pool-size:10}")
    private int maximumPoolSize;

    @Value("${spring.datasource.hikari.minimum-idle:2}")
    private int minimumIdle;

    @Value("${spring.datasource.hikari.idle-timeout:300000}")
    private long idleTimeout;

    @Value("${spring.datasource.hikari.connection-timeout:20000}")
    private long connectionTimeout;

    @Value("${spring.datasource.hikari.max-lifetime:1800000}")
    private long maxLifetime;

    @Value("${spring.datasource.hikari.pool-name:JobPortalHikariPool}")
    private String poolName;

    private final Environment environment;

    public DataSourceConfig(Environment environment) {
        this.environment = environment;
    }

    @Bean
    @Primary
    public DataSource dataSource() {
        HikariConfig config = buildHikariConfig();
        DatabaseVendor vendor = detectVendor(config.getJdbcUrl());
        warnIfNonH2WithoutProdProfile(vendor);
        return new HikariDataSource(config);
    }

    HikariConfig buildHikariConfig() {
        HikariConfig config = new HikariConfig();

        if (databaseUrl != null && !databaseUrl.isBlank()) {
            logger.info("Configuring DataSource from DATABASE_URL");
            configureFromDatabaseUrl(config, databaseUrl.trim());
        } else if (pgHost != null && !pgHost.isBlank()) {
            logger.info("Configuring DataSource from PGHOST/PG* variables");
            if (pgDatabase == null || pgDatabase.isBlank()) {
                throw new IllegalStateException("PGDATABASE must be configured when PGHOST is set");
            }
            String sslQuery = (pgSslMode != null && !pgSslMode.isBlank()) ? "?sslmode=" + pgSslMode.trim() : "";
            config.setJdbcUrl("jdbc:postgresql://" + pgHost.trim() + ":" + pgPort.trim() + "/" + pgDatabase.trim() + sslQuery);
            config.setUsername(pgUser);
            config.setPassword(pgPassword);
            config.setDriverClassName("org.postgresql.Driver");
        } else {
            logger.info("Using configured DataSource URL: {}", sanitizeJdbcUrl(defaultUrl));
            config.setJdbcUrl(defaultUrl);
            config.setUsername(defaultUsername);
            config.setPassword(defaultPassword);
            String resolvedDriver = resolveDriverClassName(defaultUrl, defaultDriverClassName);
            if (resolvedDriver != null && !resolvedDriver.isBlank()) {
                config.setDriverClassName(resolvedDriver);
            }
        }

        config.setMaximumPoolSize(maximumPoolSize);
        config.setMinimumIdle(minimumIdle);
        config.setIdleTimeout(idleTimeout);
        config.setConnectionTimeout(connectionTimeout);
        config.setMaxLifetime(maxLifetime);
        config.setPoolName(poolName);
        return config;
    }

    private void configureFromDatabaseUrl(HikariConfig config, String rawUrl) {
        if (rawUrl.startsWith("postgres://") || rawUrl.startsWith("postgresql://")) {
            configureFromUri(config, rawUrl.replaceFirst("^postgres://", "postgresql://"), "jdbc:postgresql://", 5432, "org.postgresql.Driver");
        } else if (rawUrl.startsWith("mysql://")) {
            configureFromUri(config, rawUrl, "jdbc:mysql://", 3306, "com.mysql.cj.jdbc.Driver");
        } else {
            config.setJdbcUrl(rawUrl);
            String inferredDriver = resolveDriverClassName(rawUrl, defaultDriverClassName);
            if (inferredDriver != null && !inferredDriver.isBlank()) {
                config.setDriverClassName(inferredDriver);
            }
            if ((config.getUsername() == null || config.getUsername().isBlank()) && defaultUsername != null && !rawUrl.contains("user=")) {
                config.setUsername(defaultUsername);
            }
            if ((config.getPassword() == null || config.getPassword().isBlank()) && defaultPassword != null && !rawUrl.contains("password=")) {
                config.setPassword(defaultPassword);
            }
        }
    }

    private void configureFromUri(HikariConfig config, String normalizedUri, String jdbcPrefix, int defaultPort, String driverClassName) {
        try {
            URI uri = new URI(normalizedUri);
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : defaultPort;
            String path = uri.getPath();
            String query = uri.getQuery();
            String jdbcUrl = jdbcPrefix + host + ":" + port + path + (query != null ? "?" + query : "");
            config.setJdbcUrl(jdbcUrl);
            if (uri.getUserInfo() != null) {
                String[] parts = uri.getUserInfo().split(":", 2);
                config.setUsername(parts[0]);
                if (parts.length > 1) {
                    config.setPassword(parts[1]);
                }
            }
            config.setDriverClassName(driverClassName);
        } catch (Exception e) {
            throw new IllegalStateException("Invalid DATABASE_URL format: " + e.getMessage(), e);
        }
    }

    public static DatabaseVendor detectVendor(String jdbcUrl) {
        if (jdbcUrl == null) {
            return DatabaseVendor.H2;
        }
        String normalized = jdbcUrl.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("jdbc:postgresql:") || normalized.startsWith("postgres://") || normalized.startsWith("postgresql://")) {
            return DatabaseVendor.POSTGRESQL;
        }
        if (normalized.startsWith("jdbc:mysql:") || normalized.startsWith("mysql://")) {
            return DatabaseVendor.MYSQL;
        }
        return DatabaseVendor.H2;
    }

    public static String resolveDriverClassName(String jdbcUrl, String configuredDriver) {
        if (jdbcUrl != null) {
            String normalized = jdbcUrl.trim().toLowerCase(Locale.ROOT);
            if (normalized.startsWith("jdbc:postgresql:")) {
                return "org.postgresql.Driver";
            }
            if (normalized.startsWith("jdbc:mysql:")) {
                return "com.mysql.cj.jdbc.Driver";
            }
            if (normalized.startsWith("jdbc:h2:")) {
                return "org.h2.Driver";
            }
        }
        return configuredDriver;
    }

    private void warnIfNonH2WithoutProdProfile(DatabaseVendor vendor) {
        if (vendor == DatabaseVendor.H2 || environment == null) {
            return;
        }
        String[] activeProfiles = environment.getActiveProfiles();
        boolean prodProfileActive = Arrays.stream(activeProfiles)
                .anyMatch(p -> "prod".equalsIgnoreCase(p) || "mysql".equalsIgnoreCase(p));
        if (!prodProfileActive) {
            logger.warn("Non-H2 database ({}) detected without 'prod' or 'mysql' Spring profile active. "
                    + "Default profile is NOT production-safe; set SPRING_PROFILES_ACTIVE=prod (PostgreSQL) or mysql (MySQL).", vendor);
        }
    }

    private String sanitizeJdbcUrl(String url) {
        if (url == null) {
            return "";
        }
        int queryIdx = url.indexOf('?');
        return queryIdx >= 0 ? url.substring(0, queryIdx) : url;
    }
}
