package com.company.jobportal.config;

import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Statement;
import java.util.Map;

/**
 * Shared migration logic for Flyway V3: ensures (job_seeker_id, job_listing_id) uniqueness on applications
 * without failing when an exact valid constraint is already present, while aborting on conflicts or duplicates.
 */
public final class ApplicationUniqueConstraintMigrationHelper {

    private static final Logger logger = LoggerFactory.getLogger(ApplicationUniqueConstraintMigrationHelper.class);

    private ApplicationUniqueConstraintMigrationHelper() {
    }

    public static void execute(Context context) throws Exception {
        Connection connection = context.getConnection();
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        String schema = connection.getSchema();

        Map<String, String> tables = PostgreSqlBaselineSchemaVerifier.findExistingTables(meta, catalog, schema);
        String applicationsTable = tables.get("applications");
        if (applicationsTable == null) {
            throw new IllegalStateException("Cannot execute V3 migration: 'applications' table does not exist");
        }

        PostgreSqlBaselineSchemaVerifier.ApplicationUniqueInspection inspection =
                PostgreSqlBaselineSchemaVerifier.inspectApplicationUniqueness(meta, catalog, schema, applicationsTable);

        switch (inspection.state()) {
            case PRESENT_VALID -> {
                logger.info("V3: Expected uniqueness constraint on (job_seeker_id, job_listing_id) already exists; "
                        + "recording V3 without re-adding constraint.");
            }
            case CONFLICTING -> {
                throw new IllegalStateException("V3 aborted due to conflicting application uniqueness constraint: "
                        + inspection.detail());
            }
            case ABSENT -> {
                JobPortalFlywayMigrationStrategy.assertNoDuplicateApplications(connection, applicationsTable);
                try (Statement stmt = connection.createStatement()) {
                    stmt.execute("ALTER TABLE " + applicationsTable
                            + " ADD CONSTRAINT uk_application_seeker_job UNIQUE (job_seeker_id, job_listing_id)");
                }
                logger.info("V3: Added unique constraint uk_application_seeker_job on {}(job_seeker_id, job_listing_id).",
                        applicationsTable);
            }
        }
    }
}
