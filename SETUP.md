# JobSphere Setup Guide

This guide covers local development setup and profile-specific configuration for **H2**, **PostgreSQL**, and **MySQL**.

---

## 1. Java Setup (Java 21+ / Java 26+)

`pom.xml` configures `<java.version>21</java.version>` for Maven compiler source/target bytecode and has been compiled and tested with JDK 27.0.1 (compatible with JDK 21, 26, and 27).

1. Install **JDK 26** (or JDK 21+ LTS / JDK 27) and set `JAVA_HOME`:
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Java\jdk-26"
   $env:Path = "$env:JAVA_HOME\bin;$env:Path"
   ```
2. Verify installation:
   ```powershell
   java -version
   ```

---

## 2. Maven Setup

Apache Maven `3.8+` (`3.10.0` verified) is required.

1. Verify Maven and its active JDK:
   ```powershell
   mvn -version
   ```
2. Compile and run the full test suite:
   ```powershell
   mvn test
   ```

---

## 3. Local H2 Configuration (Default Development/Test Mode)

By default (`src/main/resources/application.properties`), JobSphere runs in **non-production local mode**:
- **Database:** `jdbc:h2:mem:jobportal` (in-memory, reset on restart)
- **Credentials:** username `sa`, password `password`
- **H2 Console:** enabled at `/h2-console`
- **Hibernate:** `spring.jpa.hibernate.ddl-auto=update`, `spring.jpa.open-in-view=false`
- **Flyway:** `spring.flyway.enabled=false`
- **Demo Seeding:** `app.demo-data.enabled=true` (`DataInitializer` seeds demo accounts, jobs, applications, messages, and logs only on H2)
- **Server Port:** `${PORT:8080}`
- **Dev JWT Secret:** fallback dev secret configured in `application.properties` (never reuse in production)
- **WebSocket Allowed Origins:** `http://localhost:8080,http://127.0.0.1:8080,http://localhost:8081`

Start in local H2 mode:
```powershell
mvn spring-boot:run
```

Start on an alternate port with an isolated upload directory:
```powershell
mvn spring-boot:run '-Dspring-boot.run.arguments=--server.port=8081 --file.upload-dir=target/test-uploads'
```

---

## 4. PostgreSQL Configuration (`prod` Profile)

`src/main/resources/application-prod.properties` configures PostgreSQL for production-style deployments:
- **Hibernate:** `spring.jpa.hibernate.ddl-auto=validate`
- **Flyway:** `spring.flyway.enabled=true`, `spring.flyway.baseline-on-migrate=false`, `spring.flyway.locations=classpath:db/migration/postgresql`
- **Security:** `spring.h2.console.enabled=false`, `app.demo-data.enabled=false`
- **No default `JWT_SECRET`:** startup fails immediately if `JWT_SECRET` is missing, blank, invalid Base64, or shorter than 32 decoded bytes.

`DataSourceConfig` supports either `DATABASE_URL` / `SPRING_DATASOURCE_URL` or individual `PGHOST` / `PGPORT` / `PGDATABASE` / `PGUSER` / `PGPASSWORD` / `PGSSLMODE` variables.

Example startup (PowerShell):
```powershell
$env:SPRING_PROFILES_ACTIVE = "prod"
$env:DATABASE_URL = "postgresql://user:password@localhost:5432/jobportal?sslmode=disable"
$env:JWT_SECRET = "<32+-byte-base64-secret>"
$env:WS_ALLOWED_ORIGINS = "https://your-domain.example"
mvn spring-boot:run
```

> **Note:** Flyway PostgreSQL migrations have been tested in H2 PostgreSQL compatibility mode, not against a live PostgreSQL 17 runtime in this repository.

---

## 5. MySQL Configuration (`mysql` Profile)

`src/main/resources/application-mysql.properties` configures MySQL when `SPRING_PROFILES_ACTIVE=mysql`:
- **Driver:** `com.mysql.cj.jdbc.Driver`
- **JDBC URL:** `jdbc:mysql://${DB_HOST:localhost}:${DB_PORT:3306}/${DB_NAME:jobportal}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC`
- **Hibernate:** `spring.jpa.hibernate.ddl-auto=validate`
- **Flyway:** `spring.flyway.enabled=true`, `spring.flyway.baseline-on-migrate=false`, `spring.flyway.locations=classpath:db/migration/mysql`
- **H2 Console / Demo Data:** disabled (`false`)

Example startup (PowerShell):
```powershell
$env:SPRING_PROFILES_ACTIVE = "mysql"
$env:DB_HOST = "localhost"
$env:DB_PORT = "3306"
$env:DB_NAME = "jobportal"
$env:DB_USER = "root"
$env:DB_PASSWORD = "<db-password>"
$env:JWT_SECRET = "<32+-byte-base64-secret>"
$env:WS_ALLOWED_ORIGINS = "http://localhost:8080"
mvn spring-boot:run
```

> **Note:** Flyway MySQL migrations and schema verification have not yet been executed against a live MySQL 8 instance in this workspace.

---

## 6. Environment Variables Summary

| Variable | Local H2 Default | Required in `prod` / `mysql` | Purpose |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | *(default)* | Yes (`prod` or `mysql`) | Selects DB vendor & security settings |
| `PORT` | `8080` | Optional | HTTP server port |
| `JWT_SECRET` | Dev fallback in `application.properties` | **Yes** | Base64-encoded HMAC key (>= 32 bytes) |
| `WS_ALLOWED_ORIGINS` | `http://localhost:8080,http://127.0.0.1:8080,http://localhost:8081` | **Recommended** | Explicit comma-separated WebSocket origins (no `*`) |
| `DATABASE_URL` / `SPRING_DATASOURCE_URL` | `jdbc:h2:mem:jobportal` | Yes (or `PG*` / `DB_*`) | Database connection URI |
| `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD`, `PGSSLMODE` | — | Optional alternative (`prod`) | PostgreSQL connection components |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | — | Optional alternative (`mysql`) | MySQL connection components |
| `APP_TIMEZONE` | System/UTC (`TimeConfig`) | Optional (`UTC` default) | Application `Clock` timezone for dashboard queries |
| `file.upload-dir` | `./uploads/resumes` | Optional | Filesystem root for uploaded resumes |
