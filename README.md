# Food Surplus

Food Surplus helps providers donate surplus food to NGOs. This milestone sets up the Java 21 backend and PostgreSQL schema for Phase 1.

## Local setup

Use a Java 21 JDK and Docker with Compose. The Maven Wrapper downloads the pinned Maven version and dependencies on the first build.

If you are setting up the workspace for the first time, copy `.env.example` to `.env` at the root and replace `POSTGRES_PASSWORD` and `JWT_SECRET` (at least 32 bytes / 256 bits) with local values. Use unquoted `KEY=value` entries so Docker Compose and Spring Boot can read the same file. The default database is `food_surplus` on `127.0.0.1:55432`. Compose stores its data in a project-specific Docker volume.

To bootstrap a local `ADMIN` account on startup, opt in via `.env` or environment variables by setting `ADMIN_BOOTSTRAP_ENABLED=true`, `ADMIN_BOOTSTRAP_EMAIL`, `ADMIN_BOOTSTRAP_PASSWORD`, and optional `ADMIN_BOOTSTRAP_DISPLAY_NAME`. Rerunning with the same admin email is idempotent and never promotes an existing `PROVIDER` or `NGO` account.

From the workspace root, start PostgreSQL and run the build and integration check.

```powershell
docker compose up -d --wait postgres
Set-Location backend
.\mvnw.cmd clean verify
```

On macOS or Linux, run `cd backend` and `./mvnw clean verify` after starting PostgreSQL. The build starts Spring Boot against the local database, applies any pending Flyway migrations, and runs the offer constraint test. The test rolls back its fixture rows.

To run the backend from `backend/`, use `./mvnw spring-boot:run` or `.\mvnw.cmd spring-boot:run` on Windows. From the root, use `docker compose down` to stop PostgreSQL and retain its data.

## Schema

- `users` stores account details and roles. PostgreSQL enforces unique email addresses regardless of case.
- `ngo_profiles` allows one profile per NGO account and enforces unique registration numbers, positive capacity, valid coordinates, and an ordered daily pickup window. Approval or rejection records an admin reviewer and review time.
- `listings` stores a provider's food and pickup details. Servings must be positive and pickup must end by the safe-till time. The `mode` column accepts `DONATE` in Phase 1. A future migration can enable `SELL` on the same table.
- `donation_offers` records offers to individual NGOs. An `ACCEPTED` offer records the claim to the entire listing, including the agreed pickup window and response time.

Deadlines, dated pickup times, and review and response times use `timestamptz`. The backend uses UTC for its default JVM and JDBC time zone, so connections work across hosts that use different time-zone names. The recurring NGO pickup window uses local time of day.

## Migrations and offer history

Flyway runs versioned SQL in order, records which versions ran, and checks their contents on later starts. Every environment can apply the same schema changes, including PostgreSQL-specific indexes. Hibernate is configured to validate mappings without writing the schema. Add a new migration for each schema change after `V1` has run.

The partial unique index allows one row per listing among offers with status `PENDING` or `ACCEPTED`, including when two database sessions try to write at the same time. Changing an offer to `EXPIRED` removes it from that index and keeps its row for history. Its deadline passing leaves it `PENDING` until the status changes. The separate unique constraint on the listing–NGO pair still requires a replacement offer to go to a different NGO.
