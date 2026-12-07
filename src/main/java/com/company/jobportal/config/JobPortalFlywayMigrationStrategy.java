package com.company.jobportal.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Controlled Flyway migration strategy for JobSphere:
 * - Existing Flyway history: validates pre-conditions (e.g. no duplicate applications before V3) and migrates normally.
 * - Empty database: runs V1, V2, V3, and V4 from scratch.
 * - Legacy 6-table database without Flyway history: verifies vendor-aware schema structure (tables, columns, types,
 *   column lengths, nullability, PKs with auto-increment/identity, FKs, unique constraints, and application uniqueness state),
 *   checks for duplicate applications when needed, baselines at V1, and executes V2, V3, and V4.
 * - Partial or unexpected database state: aborts startup immediately.
 */
@Component
public class JobPortalFlywayMigrationStrategy implements FlywayMigrationStrategy {

    private static final Logger logger = LoggerFactory.getLogger(JobPortalFlywayMigrationStrategy.class);

    @Override
    public void migrate(Flyway flyway) {
        DataSource dataSource = flyway.getConfiguration().getDataSource();
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            DataSourceConfig.DatabaseVendor vendor = DataSourceConfig.detectVendor(meta.getURL());
            String catalog = connection.getCatalog();
            String schema = connection.getSchema();
            Map<String, String> existingTables = PostgreSqlBaselineSchemaVerifier.findExistingTables(meta, catalog, schema);

            boolean hasFlywayHistory = existingTables.containsKey("flyway_schema_history");
            if (hasFlywayHistory) {
                logger.info("Existing flyway_schema_history detected ({}); running normal Flyway migration.", vendor);
                if (isMigrationPending(flyway, "3") && existingTables.containsKey("applications")) {
                    PostgreSqlBaselineSchemaVerifier.ApplicationUniqueInspection appUnique =
                            PostgreSqlBaselineSchemaVerifier.inspectApplicationUniqueness(
                                    meta, catalog, schema, existingTables.get("applications"));
                    if (appUnique.state() == PostgreSqlBaselineSchemaVerifier.ApplicationUniqueState.CONFLICTING) {
                        throw new IllegalStateException("Conflicting application uniqueness constraint: " + appUnique.detail());
                    }
                    if (appUnique.state() == PostgreSqlBaselineSchemaVerifier.ApplicationUniqueState.ABSENT) {
                        assertNoDuplicateApplications(connection, existingTables.get("applications"));
                    }
                }
                flyway.migrate();
                return;
            }

            long presentBaselineCount = PostgreSqlBaselineSchemaVerifier.BASELINE_TABLES.stream()
                    .filter(existingTables::containsKey)
                    .count();
            boolean hasUploadedFiles = existingTables.containsKey("uploaded_files");

            if (presentBaselineCount == 0 && !hasUploadedFiles) {
                logger.info("Empty database detected ({}); running full Flyway migration from V1.", vendor);
                flyway.migrate();
                return;
            }

            if (presentBaselineCount == PostgreSqlBaselineSchemaVerifier.BASELINE_TABLES.size() && !hasUploadedFiles) {
                logger.info("Legacy six-table {} database detected without flyway_schema_history; verifying baseline schema...", vendor);
                PostgreSqlBaselineSchemaVerifier.ApplicationUniqueInspection appUnique =
                        PostgreSqlBaselineSchemaVerifier.verify(connection, vendor);

                if (appUnique.state() == PostgreSqlBaselineSchemaVerifier.ApplicationUniqueState.ABSENT) {
                    assertNoDuplicateApplications(connection, existingTables.get("applications"));
                } else {
                    logger.info("Pre-existing application uniqueness constraint verified: {}", appUnique.detail());
                }

                logger.info("Schema verification passed. Baselining database at version 1 before executing V2+ migrations.");
                Flyway.configure()
                        .configuration(flyway.getConfiguration())
                        .baselineVersion("1")
                        .baselineDescription("Verified pre-DM-05 legacy baseline")
                        .load()
                        .baseline();

                flyway.migrate();
                return;
            }

            throw new IllegalStateException(
                    "Refusing to migrate or baseline partial/unexpected database without flyway_schema_history. "
                            + "Present baseline tables (" + presentBaselineCount + "/"
                            + PostgreSqlBaselineSchemaVerifier.BASELINE_TABLES.size() + "), "
                            + "uploaded_files present=" + hasUploadedFiles + ", detected tables=" + existingTables.keySet()
            );
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to inspect database metadata prior to Flyway migration", ex);
        }
    }

    private boolean isMigrationPending(Flyway flyway, String version) {
        MigrationInfo[] pending = flyway.info().pending();
        return Arrays.stream(pending)
                .anyMatch(info -> info.getVersion() != null && version.equals(info.getVersion().getVersion()));
    }

    public static void assertNoDuplicateApplications(Connection connection, String applicationsTableName) throws SQLException {
        String sql = "SELECT job_seeker_id, job_listing_id, COUNT(*) AS dup_count "
                + "FROM " + applicationsTableName + " "
                + "GROUP BY job_seeker_id, job_listing_id "
                + "HAVING COUNT(*) > 1";
        List<String> duplicates = new ArrayList<>();
        try (PreparedStatement stmt = connection.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                duplicates.add("(job_seeker_id=" + rs.getLong("job_seeker_id")
                        + ", job_listing_id=" + rs.getLong("job_listing_id")
                        + ", count=" + rs.getLong("dup_count") + ")");
            }
        }
        if (!duplicates.isEmpty()) {
            throw new IllegalStateException(
                    "Cannot apply uk_application_seeker_job: duplicate application records exist in '"
                            + applicationsTableName + "': " + String.join(", ", duplicates)
                            + ". Resolve duplicate rows manually after taking a database backup; "
                            + "JobSphere never deletes or modifies application records automatically."
            );
        }
    }
}
