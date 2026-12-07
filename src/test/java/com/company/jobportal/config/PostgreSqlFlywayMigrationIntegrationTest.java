package com.company.jobportal.config;

import com.company.jobportal.model.ActivityLog;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.Message;
import com.company.jobportal.model.SystemSetting;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import org.flywaydb.core.Flyway;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.tool.schema.Action;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PostgreSqlFlywayMigrationIntegrationTest {

    private final JobPortalFlywayMigrationStrategy strategy = new JobPortalFlywayMigrationStrategy();

    private DataSource newPostgresCompatH2DataSource(String dbName) {
        String url = "jdbc:h2:mem:" + dbName
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1";
        return new DriverManagerDataSource(url, "sa", "password");
    }

    private Flyway configurePostgresFlyway(DataSource dataSource) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/postgresql")
                .baselineOnMigrate(false)
                .load();
    }

    private void validateHibernateSchema(DataSource dataSource) {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver")
                .applySetting(AvailableSettings.DATASOURCE, dataSource)
                .applySetting(AvailableSettings.PHYSICAL_NAMING_STRATEGY,
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                .applySetting(AvailableSettings.HBM2DDL_AUTO, Action.VALIDATE.getExternalHbm2ddlName())
                .build();
        try {
            MetadataSources sources = new MetadataSources(registry)
                    .addAnnotatedClass(User.class)
                    .addAnnotatedClass(JobListing.class)
                    .addAnnotatedClass(Application.class)
                    .addAnnotatedClass(Message.class)
                    .addAnnotatedClass(ActivityLog.class)
                    .addAnnotatedClass(SystemSetting.class)
                    .addAnnotatedClass(UploadedFile.class);
            sources.buildMetadata().buildSessionFactory().close();
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void emptyDatabase_RunsV1ThroughV4_AndPassesHibernateValidation_AndRerunsCleanly() throws Exception {
        DataSource ds = newPostgresCompatH2DataSource("flyway_empty_" + UUID.randomUUID());
        Flyway flyway = configurePostgresFlyway(ds);

        strategy.migrate(flyway);

        assertEquals("5", flyway.info().current().getVersion().getVersion());
        validateHibernateSchema(ds);

        try (Connection conn = ds.getConnection();
             ResultSet tables = conn.getMetaData().getTables(null, conn.getSchema(), "uploaded_files", new String[]{"TABLE"})) {
            assertTrue(tables.next(), "uploaded_files table must exist after V2");
        }

        // Re-running strategy with existing flyway_schema_history must succeed cleanly
        strategy.migrate(flyway);
        assertEquals("5", flyway.info().current().getVersion().getVersion());
    }

    @Test
    void verifiedLegacySixTablePostgresDatabase_MissingAppUnique_BaselinesAtV1_AddsConstraintAndPreservesRows() throws Exception {
        DataSource ds = newPostgresCompatH2DataSource("flyway_legacy_" + UUID.randomUUID());

        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration/postgresql")
                .target("1")
                .load()
                .migrate();

        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            stmt.execute("INSERT INTO users (name, email, password, role, resume_url) "
                    + "VALUES ('Emp', 'emp@test.com', 'hash', 'EMPLOYER', NULL)");
            stmt.execute("INSERT INTO users (name, email, password, role, resume_url) "
                    + "VALUES ('Seeker1', 's1@test.com', 'hash', 'JOB_SEEKER', '/api/files/legacy.pdf')");
            stmt.execute("INSERT INTO users (name, email, password, role, resume_url) "
                    + "VALUES ('Seeker2', 's2@test.com', 'hash', 'JOB_SEEKER', NULL)");
            stmt.execute("INSERT INTO job_listings (title, description, requirements, salary, employer_id, status, approval_status) "
                    + "VALUES ('Backend Dev', 'Build APIs', 'Java', 120000.0, 1, 'ACTIVE', 'APPROVED')");
            stmt.execute("INSERT INTO applications (job_seeker_id, job_listing_id, resume_url, status) "
                    + "VALUES (2, 1, '/api/files/legacy.pdf', 'PENDING')");
            stmt.execute("INSERT INTO applications (job_seeker_id, job_listing_id, resume_url, status) "
                    + "VALUES (3, 1, NULL, 'REVIEWED')");

            PostgreSqlBaselineSchemaVerifier.ApplicationUniqueInspection before =
                    PostgreSqlBaselineSchemaVerifier.inspectApplicationUniqueness(
                            conn.getMetaData(), conn.getCatalog(), conn.getSchema(), "applications");
            assertEquals(PostgreSqlBaselineSchemaVerifier.ApplicationUniqueState.ABSENT, before.state());
        }

        Flyway flyway = configurePostgresFlyway(ds);
        strategy.migrate(flyway);

        assertEquals("5", flyway.info().current().getVersion().getVersion());
        validateHibernateSchema(ds);

        try (Connection conn = ds.getConnection()) {
            PostgreSqlBaselineSchemaVerifier.ApplicationUniqueInspection after =
                    PostgreSqlBaselineSchemaVerifier.inspectApplicationUniqueness(
                            conn.getMetaData(), conn.getCatalog(), conn.getSchema(), "applications");
            assertEquals(PostgreSqlBaselineSchemaVerifier.ApplicationUniqueState.PRESENT_VALID, after.state());

            try (PreparedStatement countStmt = conn.prepareStatement("SELECT COUNT(*) FROM applications");
                 ResultSet rs = countStmt.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2L, rs.getLong(1), "Both legacy application rows must be preserved");
            }
        }
    }

    @Test
    void mysqlLegacySchema_WithNonPublicSchemaName_PassesVendorAwareVerificationAndMigrates() throws Exception {
        String url = "jdbc:h2:mem:mysql_legacy_" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        DataSource ds = new DriverManagerDataSource(url, "sa", "password");

        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE SCHEMA jobportal");
        }

        String scopedUrl = url + ";INIT=SET SCHEMA jobportal";
        DataSource scopedDs = new DriverManagerDataSource(scopedUrl, "sa", "password");

        Flyway.configure()
                .dataSource(scopedDs)
                .locations("classpath:db/migration/mysql")
                .target("1")
                .load()
                .migrate();

        try (Connection conn = scopedDs.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            assertEquals("jobportal", conn.getSchema().toLowerCase());

            // Must fail if verified with PostgreSQL 'public' rule, and PASS with MySQL vendor semantics
            assertThrows(IllegalStateException.class,
                    () -> PostgreSqlBaselineSchemaVerifier.verify(conn, DataSourceConfig.DatabaseVendor.POSTGRESQL));

            PostgreSqlBaselineSchemaVerifier.ApplicationUniqueInspection inspection =
                    PostgreSqlBaselineSchemaVerifier.verify(conn, DataSourceConfig.DatabaseVendor.MYSQL);
            assertEquals(PostgreSqlBaselineSchemaVerifier.ApplicationUniqueState.ABSENT, inspection.state());
        }

        // Complete MySQL V2->V4 migrations after baselining at V1
        Flyway mysqlFlyway = Flyway.configure()
                .dataSource(scopedDs)
                .locations("classpath:db/migration/mysql")
                .baselineVersion("1")
                .load();
        mysqlFlyway.baseline();
        mysqlFlyway.migrate();

        assertEquals("5", mysqlFlyway.info().current().getVersion().getVersion());
    }

    @Test
    void legacyDatabaseWithPreExistingValidAppUniqueConstraint_BaselinesAndCompletesSafely() throws Exception {
        DataSource ds = newPostgresCompatH2DataSource("flyway_preexisting_uk_" + UUID.randomUUID());

        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration/postgresql")
                .target("1")
                .load()
                .migrate();

        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            stmt.execute("ALTER TABLE applications ADD CONSTRAINT uk_hibernate_legacy UNIQUE (job_seeker_id, job_listing_id)");

            PostgreSqlBaselineSchemaVerifier.ApplicationUniqueInspection before =
                    PostgreSqlBaselineSchemaVerifier.inspectApplicationUniqueness(
                            conn.getMetaData(), conn.getCatalog(), conn.getSchema(), "applications");
            assertEquals(PostgreSqlBaselineSchemaVerifier.ApplicationUniqueState.PRESENT_VALID, before.state());
        }

        Flyway flyway = configurePostgresFlyway(ds);
        strategy.migrate(flyway);

        assertEquals("5", flyway.info().current().getVersion().getVersion());
        validateHibernateSchema(ds);

        try (Connection conn = ds.getConnection();
             ResultSet tables = conn.getMetaData().getTables(null, conn.getSchema(), "uploaded_files", new String[]{"TABLE"})) {
            assertTrue(tables.next(), "V2 must still create uploaded_files when uk_application_seeker_job already exists");
        }
    }

    @Test
    void legacyDatabaseWithConflictingAppUniqueConstraint_AbortsStartup() throws Exception {
        DataSource ds = newPostgresCompatH2DataSource("flyway_conflict_uk_" + UUID.randomUUID());

        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration/postgresql")
                .target("1")
                .load()
                .migrate();

        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            stmt.execute("ALTER TABLE applications ADD CONSTRAINT uk_bad_seeker_only UNIQUE (job_seeker_id)");
        }

        Flyway flyway = configurePostgresFlyway(ds);
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> strategy.migrate(flyway));
        assertTrue(ex.getMessage().contains("conflicting uniqueness constraint"));
    }

    @Test
    void legacyDatabaseWithDuplicateApplications_AbortsWithoutDeletingRecords() throws Exception {
        DataSource ds = newPostgresCompatH2DataSource("flyway_dups_" + UUID.randomUUID());

        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration/postgresql")
                .target("1")
                .load()
                .migrate();

        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            stmt.execute("INSERT INTO users (name, email, password, role) VALUES ('Emp', 'emp@test.com', 'hash', 'EMPLOYER')");
            stmt.execute("INSERT INTO users (name, email, password, role) VALUES ('Seeker', 's1@test.com', 'hash', 'JOB_SEEKER')");
            stmt.execute("INSERT INTO job_listings (title, description, requirements, salary, employer_id, status, approval_status) "
                    + "VALUES ('Backend Dev', 'Build APIs', 'Java', 120000.0, 1, 'ACTIVE', 'APPROVED')");
            stmt.execute("INSERT INTO applications (job_seeker_id, job_listing_id, status) VALUES (2, 1, 'PENDING')");
            stmt.execute("INSERT INTO applications (job_seeker_id, job_listing_id, status) VALUES (2, 1, 'REVIEWED')");
        }

        Flyway flyway = configurePostgresFlyway(ds);
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> strategy.migrate(flyway));
        assertTrue(ex.getMessage().contains("uk_application_seeker_job"));
        assertTrue(ex.getMessage().contains("duplicate application records"));

        try (Connection conn = ds.getConnection();
             PreparedStatement countStmt = conn.prepareStatement("SELECT COUNT(*) FROM applications");
             ResultSet rs = countStmt.executeQuery()) {
            assertTrue(rs.next());
            assertEquals(2L, rs.getLong(1), "Duplicate application rows must never be deleted automatically");
        }
    }

    @Test
    void legacyDatabaseWithTruncatedColumnLength_AbortsStartup() throws Exception {
        DataSource ds = newPostgresCompatH2DataSource("flyway_colsize_" + UUID.randomUUID());

        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration/postgresql")
                .target("1")
                .load()
                .migrate();

        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            stmt.execute("ALTER TABLE job_listings ALTER COLUMN description VARCHAR(100) NOT NULL");
        }

        Flyway flyway = configurePostgresFlyway(ds);
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> strategy.migrate(flyway));
        assertTrue(ex.getMessage().contains("job_listings.description"));
        assertTrue(ex.getMessage().contains("required minimum 3000"));
    }

    @Test
    void legacyDatabaseWithoutAutoIncrementPrimaryKey_AbortsStartup() throws Exception {
        DataSource ds = newPostgresCompatH2DataSource("flyway_no_identity_" + UUID.randomUUID());

        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration/postgresql")
                .target("1")
                .load()
                .migrate();

        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            stmt.execute("ALTER TABLE activity_logs DROP COLUMN id");
            stmt.execute("ALTER TABLE activity_logs ADD COLUMN id BIGINT NOT NULL PRIMARY KEY");
        }

        Flyway flyway = configurePostgresFlyway(ds);
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> strategy.migrate(flyway));
        assertTrue(ex.getMessage().contains("activity_logs.id"));
        assertTrue(ex.getMessage().contains("IS_AUTOINCREMENT=NO"));
    }

    @Test
    void partialOrIncompatibleSchema_AbortsStartupWithoutBaselining() throws Exception {
        DataSource partialDs = newPostgresCompatH2DataSource("flyway_partial_" + UUID.randomUUID());
        try (Connection conn = partialDs.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE users (id BIGINT PRIMARY KEY, email VARCHAR(255) NOT NULL)");
        }
        Flyway partialFlyway = configurePostgresFlyway(partialDs);
        IllegalStateException partialEx = assertThrows(IllegalStateException.class, () -> strategy.migrate(partialFlyway));
        assertTrue(partialEx.getMessage().contains("partial/unexpected database"));

        DataSource badSchemaDs = newPostgresCompatH2DataSource("flyway_bad_schema_" + UUID.randomUUID());
        Flyway.configure()
                .dataSource(badSchemaDs)
                .locations("classpath:db/migration/postgresql")
                .target("1")
                .load()
                .migrate();
        try (Connection conn = badSchemaDs.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE flyway_schema_history");
            stmt.execute("ALTER TABLE messages ALTER COLUMN is_read DROP NOT NULL");
        }
        Flyway badFlyway = configurePostgresFlyway(badSchemaDs);
        IllegalStateException badEx = assertThrows(IllegalStateException.class, () -> strategy.migrate(badFlyway));
        assertTrue(badEx.getMessage().contains("schema verification failed"));
        assertTrue(badEx.getMessage().contains("messages.is_read"));
    }
}
