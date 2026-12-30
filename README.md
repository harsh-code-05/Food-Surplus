# Food Surplus Redistribution Platform

A full-stack platform that connects food providers, NGOs, and customers to redistribute surplus food through donations and discounted meal reservations. Administrators review NGO onboarding, while the platform coordinates food availability, pickup windows, and collection verification.

## Features

| Role | Capabilities |
| --- | --- |
| Provider | Manage kitchen profiles and food listings, offer surplus food for donation or sale, and verify pickups. |
| NGO | Register an organization, submit a profile for approval, receive donation offers, and coordinate collection. |
| Customer | Discover nearby food listings, reserve discounted servings, view orders, and cancel eligible reservations before the sale deadline. |
| Admin | Review NGO applications and view platform impact information. |

### Engineering highlights

- JWT-based authentication, Google sign-in, Spring Security, and role-based access control.
- Location-based discovery with Leaflet maps and database-side radius filtering.
- Transactional PostgreSQL row locking for reservations, cancellation, and pickup workflows to prevent concurrent inventory inconsistencies.
- Six-character pickup codes and checks for listing status, ownership, and pickup deadlines.
- Versioned Flyway migrations, database constraints, and integration tests for critical backend workflows.
- React dashboards with protected navigation, kitchen profile management, and API error feedback.

## Technology stack

| Layer | Technologies |
| --- | --- |
| Frontend | React 19, JavaScript (ES modules and JSX), Vite 6, React Router, Leaflet, Lucide React |
| Backend | Java 21, Spring Boot 4.2.0, Spring MVC, Spring Security, Spring JDBC, Spring Data JPA/Hibernate |
| Database | PostgreSQL 18, Flyway |
| Authentication | JWT, Google sign-in |
| Build and testing | Maven Wrapper, JUnit, Spring Boot Test, npm |
| Local infrastructure | Docker Compose for PostgreSQL |

The frontend uses JavaScript and JSX, not TypeScript.

## Architecture

```text
React + JavaScript frontend (Vite)
              |
              | HTTP / REST API (JWT)
              v
Spring Boot backend
  Controllers -> Services -> Repositories
              |
              v
PostgreSQL 18 (Flyway migrations)
```

- [backend/](backend/) — Java application, REST APIs, security, persistence, migrations, and backend tests.
- [frontend/](frontend/) — React pages, components, authentication context, and API integration.
- [compose.yaml](compose.yaml) — local PostgreSQL service with persistent storage and a health check.
- [.env.example](.env.example) — backend and database configuration template.
- [frontend/.env.example](frontend/.env.example) — frontend configuration template.

## Getting started

### Prerequisites

- Java 21 JDK
- Node.js 22 and npm (recommended for local development)
- Docker with Docker Compose

Maven is downloaded automatically by the included Maven Wrapper.

### 1. Configure the backend and database

From the repository root, copy `.env.example` to `.env`. Set a local PostgreSQL password and a JWT secret of at least 32 bytes (256 bits). Use unquoted `KEY=value` entries so Docker Compose and Spring Boot can read the same file.

| Variable | Purpose |
| --- | --- |
| `POSTGRES_DB` | Database name (default: `food_surplus`) |
| `POSTGRES_USER` | Database user (default: `food_surplus`) |
| `POSTGRES_PASSWORD` | Required local database password |
| `POSTGRES_PORT` | Host database port (default: `55432`) |
| `JWT_SECRET` | Required JWT signing secret |
| `JWT_EXPIRATION_SECONDS` | Token lifetime (default: 3600 seconds) |
| `APP_CORS_ALLOWED_ORIGINS` | Allowed frontend origins (default: `http://localhost:5173`) |
| `GOOGLE_CLIENT_ID` | Google OAuth client ID for optional Google sign-in |

Never commit a populated `.env` file or real credentials.

Start PostgreSQL from the root:

```bash
docker compose up -d --wait postgres
```

The database is exposed at `127.0.0.1:55432` by default. Its data is retained in a project-specific Docker volume.

### 2. Run the Spring Boot backend

Windows PowerShell:

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

macOS/Linux:

```bash
cd backend
./mvnw spring-boot:run
```

Backend URL: `http://localhost:8080`. Flyway applies pending migrations on startup; Hibernate validates the schema instead of modifying it.

For an optional local admin account, set `ADMIN_BOOTSTRAP_ENABLED=true`, `ADMIN_BOOTSTRAP_EMAIL`, and `ADMIN_BOOTSTRAP_PASSWORD` in the root `.env` before starting the backend. `ADMIN_BOOTSTRAP_DISPLAY_NAME` is optional. Bootstrapping the same admin email is idempotent and does not promote an existing non-admin account.

### 3. Run the React frontend

Open a separate terminal at the repository root. Copy `frontend/.env.example` to `frontend/.env` and configure:

```dotenv
VITE_API_BASE_URL=http://localhost:8080
VITE_GOOGLE_CLIENT_ID=
```

For Google sign-in, set the same configured Google OAuth client ID in `GOOGLE_CLIENT_ID` on the backend and `VITE_GOOGLE_CLIENT_ID` on the frontend. The frontend client ID is public configuration; never put a client secret or JWT signing secret in a `VITE_` variable.

```bash
cd frontend
npm ci
npm run dev
```

Open `http://localhost:5173`.

## Database and consistency

Core tables include:

- `users` — accounts, roles, and kitchen profile details; email addresses are unique regardless of case.
- `ngo_profiles` — organization registration, capacity, coordinates, pickup windows, and admin verification.
- `listings` — provider food listings, donation/sale modes, servings, prices, and time windows.
- `donation_offers` — NGO offers and collection lifecycle.
- `customer_orders` — customer reservations, quantities, pickup codes, and order status.

Flyway tracks versioned migrations and validates checksums. Add a new migration instead of modifying an already-applied migration. Dated deadlines and pickup timestamps use PostgreSQL `timestamptz`; the recurring NGO pickup window uses local time of day.

PostgreSQL constraints and transactional locking protect listing inventory. The donation-offer partial unique index prevents multiple active pending/accepted offers for the same listing. Customer cancellation restores servings transactionally while the eligible sale window remains open.

## Testing and builds

Start the PostgreSQL container before running backend integration tests.

**Backend — Windows (from `backend/`):**

```powershell
.\mvnw.cmd clean verify
```

**Backend — macOS/Linux (from `backend/`):**

```bash
./mvnw clean verify
```

**Frontend (from `frontend/`):**

```bash
npm ci
npm run build
npm run preview
```

The current frontend scripts provide development, production builds, and build preview. Dedicated frontend test and lint scripts are not configured in `package.json`.

To stop the local database, run `docker compose down` from the repository root; this retains the database volume.

## Project status

The repository contains the backend and JavaScript frontend, local PostgreSQL container configuration, and backend integration tests. Docker Compose currently manages the database only. Full application containerization, automated CI/CD, and production deployment are not claimed as verified in this documentation.
