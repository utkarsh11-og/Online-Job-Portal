package com.company.jobportal.config;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Verifies that an existing pre-Flyway database matches the expected six-table baseline schema
 * (vendor-aware schema/catalog, tables, columns, compatible JDBC types, column sizes, nullability,
 * primary keys with auto-increment/identity metadata, foreign keys, unique constraints, and
 * pre-existing applications uniqueness state) before allowing Flyway baselining at version 1.
 */
public final class PostgreSqlBaselineSchemaVerifier {

    public static final List<String> BASELINE_TABLES = List.of(
            "users",
            "job_listings",
            "applications",
            "messages",
            "activity_logs",
            "system_settings"
    );

    public enum ColumnKind {
        BIGINT,
        STRING,
        DOUBLE,
        BOOLEAN,
        TIMESTAMP
    }

    public enum ApplicationUniqueState {
        ABSENT,
        PRESENT_VALID,
        CONFLICTING
    }

    public record ApplicationUniqueInspection(ApplicationUniqueState state, String detail) {}

    private record ExpectedColumn(String name, ColumnKind kind, boolean nullable, Integer minLength) {}
    private record ExpectedForeignKey(String fkColumn, String targetTable, String targetColumn) {}
    private record TableExpectation(
            List<ExpectedColumn> columns,
            String primaryKeyColumn,
            List<ExpectedForeignKey> foreignKeys,
            List<String> uniqueColumns
    ) {}

    private static final Map<String, TableExpectation> EXPECTED_SCHEMA = buildExpectations();

    private PostgreSqlBaselineSchemaVerifier() {
    }

    private static Map<String, TableExpectation> buildExpectations() {
        Map<String, TableExpectation> map = new LinkedHashMap<>();

        map.put("users", new TableExpectation(
                List.of(
                        new ExpectedColumn("id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("name", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("email", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("password", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("role", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("headline", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("skills", ColumnKind.STRING, true, 1000),
                        new ExpectedColumn("resume_url", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("phone", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("created_at", ColumnKind.TIMESTAMP, true, null),
                        new ExpectedColumn("updated_at", ColumnKind.TIMESTAMP, true, null)
                ),
                "id",
                List.of(),
                List.of("email")
        ));

        map.put("job_listings", new TableExpectation(
                List.of(
                        new ExpectedColumn("id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("title", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("description", ColumnKind.STRING, false, 3000),
                        new ExpectedColumn("requirements", ColumnKind.STRING, false, 2000),
                        new ExpectedColumn("salary", ColumnKind.DOUBLE, false, null),
                        new ExpectedColumn("company_name", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("location", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("job_type", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("employer_id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("status", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("approval_status", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("created_at", ColumnKind.TIMESTAMP, true, null),
                        new ExpectedColumn("updated_at", ColumnKind.TIMESTAMP, true, null)
                ),
                "id",
                List.of(new ExpectedForeignKey("employer_id", "users", "id")),
                List.of()
        ));

        map.put("applications", new TableExpectation(
                List.of(
                        new ExpectedColumn("id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("job_seeker_id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("job_listing_id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("resume_url", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("cover_letter", ColumnKind.STRING, true, 2000),
                        new ExpectedColumn("status", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("applied_at", ColumnKind.TIMESTAMP, true, null),
                        new ExpectedColumn("updated_at", ColumnKind.TIMESTAMP, true, null)
                ),
                "id",
                List.of(
                        new ExpectedForeignKey("job_seeker_id", "users", "id"),
                        new ExpectedForeignKey("job_listing_id", "job_listings", "id")
                ),
                List.of()
        ));

        map.put("messages", new TableExpectation(
                List.of(
                        new ExpectedColumn("id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("sender_id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("receiver_id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("job_listing_id", ColumnKind.BIGINT, true, null),
                        new ExpectedColumn("content", ColumnKind.STRING, false, 3000),
                        new ExpectedColumn("is_read", ColumnKind.BOOLEAN, false, null),
                        new ExpectedColumn("sent_at", ColumnKind.TIMESTAMP, true, null)
                ),
                "id",
                List.of(
                        new ExpectedForeignKey("sender_id", "users", "id"),
                        new ExpectedForeignKey("receiver_id", "users", "id"),
                        new ExpectedForeignKey("job_listing_id", "job_listings", "id")
                ),
                List.of()
        ));

        map.put("activity_logs", new TableExpectation(
                List.of(
                        new ExpectedColumn("id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("user_email", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("user_role", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("action", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("details", ColumnKind.STRING, false, 1000),
                        new ExpectedColumn("timestamp", ColumnKind.TIMESTAMP, true, null)
                ),
                "id",
                List.of(),
                List.of()
        ));

        map.put("system_settings", new TableExpectation(
                List.of(
                        new ExpectedColumn("id", ColumnKind.BIGINT, false, null),
                        new ExpectedColumn("setting_key", ColumnKind.STRING, false, 255),
                        new ExpectedColumn("setting_value", ColumnKind.STRING, false, 1000),
                        new ExpectedColumn("description", ColumnKind.STRING, true, 255),
                        new ExpectedColumn("updated_at", ColumnKind.TIMESTAMP, true, null)
                ),
                "id",
                List.of(),
                List.of("setting_key")
        ));

        return Map.copyOf(map);
    }

    public static void verify(Connection connection) throws SQLException {
        DataSourceConfig.DatabaseVendor vendor = DataSourceConfig.detectVendor(connection.getMetaData().getURL());
        verify(connection, vendor);
    }

    public static ApplicationUniqueInspection verify(Connection connection,
                                                     DataSourceConfig.DatabaseVendor vendor) throws SQLException {
        List<String> errors = new ArrayList<>();
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        String schema = connection.getSchema();

        validateNamespace(vendor, catalog, schema, errors);

        Map<String, String> existingTables = findExistingTables(meta, catalog, schema);
        if (existingTables.containsKey("uploaded_files")) {
            errors.add("Unexpected table 'uploaded_files' already exists without flyway_schema_history");
        }

        for (Map.Entry<String, TableExpectation> entry : EXPECTED_SCHEMA.entrySet()) {
            String expectedTableLower = entry.getKey();
            String actualTableName = existingTables.get(expectedTableLower);
            if (actualTableName == null) {
                errors.add("Missing required baseline table: " + expectedTableLower);
                continue;
            }
            verifyTable(meta, vendor, catalog, schema, actualTableName, entry.getValue(), errors);
        }

        ApplicationUniqueInspection appUnique = new ApplicationUniqueInspection(ApplicationUniqueState.ABSENT, "not checked");
        if (existingTables.containsKey("applications")) {
            appUnique = inspectApplicationUniqueness(meta, catalog, schema, existingTables.get("applications"));
            if (appUnique.state() == ApplicationUniqueState.CONFLICTING) {
                errors.add("applications: conflicting uniqueness constraint — " + appUnique.detail());
            }
        }

        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "Refusing to baseline existing database; schema verification failed:\n - "
                            + String.join("\n - ", errors)
            );
        }
        return appUnique;
    }

    private static void validateNamespace(DataSourceConfig.DatabaseVendor vendor,
                                          String catalog,
                                          String schema,
                                          List<String> errors) {
        if (vendor == DataSourceConfig.DatabaseVendor.MYSQL) {
            boolean hasCatalog = catalog != null && !catalog.isBlank();
            boolean hasSchema = schema != null && !schema.isBlank();
            if (!hasCatalog && !hasSchema) {
                errors.add("MySQL connection has neither catalog nor schema selected");
            }
            return;
        }
        if (schema == null || !"public".equalsIgnoreCase(schema)) {
            errors.add("Expected PostgreSQL schema 'public' (case-insensitive), but connected schema is '" + schema + "'");
        }
    }

    public static Map<String, String> findExistingTables(DatabaseMetaData meta, String catalog, String schema) throws SQLException {
        Map<String, String> tables = new LinkedHashMap<>();
        try (ResultSet rs = meta.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String tableName = rs.getString("TABLE_NAME");
                if (tableName != null) {
                    tables.put(tableName.toLowerCase(Locale.ROOT), tableName);
                }
            }
        }
        return tables;
    }

    public static ApplicationUniqueInspection inspectApplicationUniqueness(DatabaseMetaData meta,
                                                                           String catalog,
                                                                           String schema,
                                                                           String applicationsTableName) throws SQLException {
        Map<String, Set<String>> indexColumns = new LinkedHashMap<>();
        Map<String, Boolean> indexUniqueness = new LinkedHashMap<>();

        try (ResultSet rs = meta.getIndexInfo(catalog, schema, applicationsTableName, false, false)) {
            while (rs.next()) {
                String indexName = rs.getString("INDEX_NAME");
                String colName = rs.getString("COLUMN_NAME");
                if (indexName == null || colName == null) {
                    continue;
                }
                String normalizedIndex = indexName.toLowerCase(Locale.ROOT);
                boolean isUnique = !rs.getBoolean("NON_UNIQUE");
                indexColumns.computeIfAbsent(normalizedIndex, k -> new LinkedHashSet<>())
                        .add(colName.toLowerCase(Locale.ROOT));
                indexUniqueness.put(normalizedIndex, isUnique);
            }
        }

        Set<String> expectedPair = Set.of("job_seeker_id", "job_listing_id");
        boolean foundValidPairUnique = false;

        for (Map.Entry<String, Set<String>> entry : indexColumns.entrySet()) {
            String indexName = entry.getKey();
            Set<String> cols = entry.getValue();
            boolean isUnique = Boolean.TRUE.equals(indexUniqueness.get(indexName));

            if ("uk_application_seeker_job".equals(indexName)) {
                if (!isUnique || !cols.equals(expectedPair)) {
                    return new ApplicationUniqueInspection(
                            ApplicationUniqueState.CONFLICTING,
                            "Constraint/index 'uk_application_seeker_job' exists with columns " + cols
                                    + " and unique=" + isUnique + " instead of unique (job_seeker_id, job_listing_id)"
                    );
                }
                foundValidPairUnique = true;
                continue;
            }

            if (isUnique && cols.equals(expectedPair)) {
                foundValidPairUnique = true;
                continue;
            }

            if (isUnique && (cols.contains("job_seeker_id") || cols.contains("job_listing_id"))) {
                return new ApplicationUniqueInspection(
                        ApplicationUniqueState.CONFLICTING,
                        "Unexpected unique constraint/index '" + indexName + "' on columns " + cols
                                + " conflicts with (job_seeker_id, job_listing_id)"
                );
            }
        }

        if (foundValidPairUnique) {
            return new ApplicationUniqueInspection(
                    ApplicationUniqueState.PRESENT_VALID,
                    "Unique constraint/index on (job_seeker_id, job_listing_id) already present"
            );
        }
        return new ApplicationUniqueInspection(
                ApplicationUniqueState.ABSENT,
                "No uniqueness constraint on (job_seeker_id, job_listing_id) yet"
        );
    }

    private static void verifyTable(DatabaseMetaData meta,
                                    DataSourceConfig.DatabaseVendor vendor,
                                    String catalog,
                                    String schema,
                                    String actualTableName,
                                    TableExpectation expectation,
                                    List<String> errors) throws SQLException {
        Map<String, ColumnMetadata> actualColumns = readColumns(meta, catalog, schema, actualTableName);
        for (ExpectedColumn expectedCol : expectation.columns()) {
            ColumnMetadata actualCol = actualColumns.get(expectedCol.name());
            if (actualCol == null) {
                errors.add(actualTableName + ": missing column '" + expectedCol.name() + "'");
                continue;
            }
            if (!isCompatibleType(expectedCol.kind(), actualCol.jdbcType(), actualCol.typeName())) {
                errors.add(actualTableName + "." + expectedCol.name()
                        + ": incompatible data type '" + actualCol.typeName() + "' (jdbcType=" + actualCol.jdbcType()
                        + "), expected " + expectedCol.kind());
            }
            if (expectedCol.minLength() != null && !isCompatibleColumnSize(actualCol, expectedCol.minLength())) {
                errors.add(actualTableName + "." + expectedCol.name()
                        + ": column length " + actualCol.columnSize()
                        + " is smaller than required minimum " + expectedCol.minLength());
            }
            if (actualCol.nullable() != expectedCol.nullable()) {
                errors.add(actualTableName + "." + expectedCol.name()
                        + ": nullability mismatch (actual nullable=" + actualCol.nullable()
                        + ", expected nullable=" + expectedCol.nullable() + ")");
            }
            if (expectedCol.name().equals(expectation.primaryKeyColumn())) {
                validateAutoIncrement(actualTableName, actualCol, vendor, errors);
            }
        }

        Set<String> pkColumns = readPrimaryKeyColumns(meta, catalog, schema, actualTableName);
        if (!pkColumns.equals(Set.of(expectation.primaryKeyColumn()))) {
            errors.add(actualTableName + ": primary key mismatch (actual=" + pkColumns
                    + ", expected=[" + expectation.primaryKeyColumn() + "])");
        }

        Set<String> actualForeignKeys = readForeignKeys(meta, catalog, schema, actualTableName);
        for (ExpectedForeignKey fk : expectation.foreignKeys()) {
            String key = fk.fkColumn() + "->" + fk.targetTable() + "." + fk.targetColumn();
            if (!actualForeignKeys.contains(key)) {
                errors.add(actualTableName + ": missing foreign key " + key);
            }
        }

        Set<String> uniqueCols = readSingleColumnUniqueIndexes(meta, catalog, schema, actualTableName);
        for (String uniqueCol : expectation.uniqueColumns()) {
            if (!uniqueCols.contains(uniqueCol)) {
                errors.add(actualTableName + ": missing unique constraint/index on column '" + uniqueCol + "'");
            }
        }
    }

    private static void validateAutoIncrement(String tableName,
                                              ColumnMetadata idColumn,
                                              DataSourceConfig.DatabaseVendor vendor,
                                              List<String> errors) {
        String autoInc = idColumn.isAutoIncrement() == null ? "" : idColumn.isAutoIncrement().trim();
        if ("NO".equalsIgnoreCase(autoInc)) {
            errors.add(tableName + ".id: primary key is not auto-increment/identity (IS_AUTOINCREMENT=NO)");
            return;
        }
        if (vendor == DataSourceConfig.DatabaseVendor.MYSQL && !"YES".equalsIgnoreCase(autoInc)) {
            errors.add(tableName + ".id: MySQL primary key must report IS_AUTOINCREMENT=YES (actual='" + autoInc + "')");
        }
    }

    private static boolean isCompatibleColumnSize(ColumnMetadata col, int minLength) {
        String normalized = col.typeName() == null ? "" : col.typeName().trim().toLowerCase(Locale.ROOT);
        if (normalized.contains("text") || col.jdbcType() == Types.CLOB || col.jdbcType() == Types.LONGVARCHAR) {
            return true;
        }
        return col.columnSize() >= minLength;
    }

    private record ColumnMetadata(int jdbcType, String typeName, int columnSize, boolean nullable, String isAutoIncrement) {}

    private static Map<String, ColumnMetadata> readColumns(DatabaseMetaData meta,
                                                           String catalog,
                                                           String schema,
                                                           String tableName) throws SQLException {
        Map<String, ColumnMetadata> cols = new LinkedHashMap<>();
        try (ResultSet rs = meta.getColumns(catalog, schema, tableName, null)) {
            while (rs.next()) {
                String colName = rs.getString("COLUMN_NAME");
                if (colName == null) {
                    continue;
                }
                int jdbcType = rs.getInt("DATA_TYPE");
                String typeName = rs.getString("TYPE_NAME");
                int columnSize = rs.getInt("COLUMN_SIZE");
                String isNullable = rs.getString("IS_NULLABLE");
                boolean nullable = !"NO".equalsIgnoreCase(isNullable);
                String isAutoIncrement = rs.getString("IS_AUTOINCREMENT");
                cols.put(colName.toLowerCase(Locale.ROOT),
                        new ColumnMetadata(jdbcType, typeName, columnSize, nullable, isAutoIncrement));
            }
        }
        return cols;
    }

    private static Set<String> readPrimaryKeyColumns(DatabaseMetaData meta,
                                                     String catalog,
                                                     String schema,
                                                     String tableName) throws SQLException {
        Set<String> pkCols = new LinkedHashSet<>();
        try (ResultSet rs = meta.getPrimaryKeys(catalog, schema, tableName)) {
            while (rs.next()) {
                String col = rs.getString("COLUMN_NAME");
                if (col != null) {
                    pkCols.add(col.toLowerCase(Locale.ROOT));
                }
            }
        }
        return pkCols;
    }

    private static Set<String> readForeignKeys(DatabaseMetaData meta,
                                               String catalog,
                                               String schema,
                                               String tableName) throws SQLException {
        Set<String> fks = new LinkedHashSet<>();
        try (ResultSet rs = meta.getImportedKeys(catalog, schema, tableName)) {
            while (rs.next()) {
                String fkCol = rs.getString("FKCOLUMN_NAME");
                String pkTable = rs.getString("PKTABLE_NAME");
                String pkCol = rs.getString("PKCOLUMN_NAME");
                if (fkCol != null && pkTable != null && pkCol != null) {
                    fks.add(fkCol.toLowerCase(Locale.ROOT) + "->"
                            + pkTable.toLowerCase(Locale.ROOT) + "."
                            + pkCol.toLowerCase(Locale.ROOT));
                }
            }
        }
        return fks;
    }

    private static Set<String> readSingleColumnUniqueIndexes(DatabaseMetaData meta,
                                                             String catalog,
                                                             String schema,
                                                             String tableName) throws SQLException {
        Map<String, List<String>> indexColumns = new LinkedHashMap<>();
        try (ResultSet rs = meta.getIndexInfo(catalog, schema, tableName, true, false)) {
            while (rs.next()) {
                String indexName = rs.getString("INDEX_NAME");
                String colName = rs.getString("COLUMN_NAME");
                if (indexName == null || colName == null) {
                    continue;
                }
                indexColumns.computeIfAbsent(indexName.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                        .add(colName.toLowerCase(Locale.ROOT));
            }
        }
        Set<String> singleUniqueCols = new LinkedHashSet<>();
        for (List<String> cols : indexColumns.values()) {
            if (cols.size() == 1) {
                singleUniqueCols.add(cols.get(0));
            }
        }
        return singleUniqueCols;
    }

    static boolean isCompatibleType(ColumnKind kind, int jdbcType, String typeName) {
        String normalized = typeName == null ? "" : typeName.trim().toLowerCase(Locale.ROOT);
        return switch (kind) {
            case BIGINT -> jdbcType == Types.BIGINT || jdbcType == Types.INTEGER
                    || normalized.contains("int8") || normalized.contains("bigint");
            case STRING -> jdbcType == Types.VARCHAR || jdbcType == Types.LONGVARCHAR
                    || jdbcType == Types.NVARCHAR || jdbcType == Types.CHAR || jdbcType == Types.CLOB
                    || normalized.contains("varchar") || normalized.contains("text");
            case DOUBLE -> jdbcType == Types.DOUBLE || jdbcType == Types.FLOAT
                    || jdbcType == Types.REAL || jdbcType == Types.NUMERIC || jdbcType == Types.DECIMAL
                    || normalized.contains("double") || normalized.contains("float8");
            case BOOLEAN -> jdbcType == Types.BOOLEAN || jdbcType == Types.BIT
                    || normalized.contains("bool") || normalized.contains("bit");
            case TIMESTAMP -> jdbcType == Types.TIMESTAMP || jdbcType == Types.TIMESTAMP_WITH_TIMEZONE
                    || normalized.contains("timestamp") || normalized.contains("datetime");
        };
    }
}
