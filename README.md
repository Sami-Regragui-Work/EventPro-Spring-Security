# 🔐 EventPro API — Spring Security

A Spring Boot REST API for event ticketing — organizers publish events, clients reserve and pay for tickets, control agents scan tickets at the door, and administrators get an overview — secured end to end with Spring Security: HTTP Basic authentication against database-backed users, BCrypt password hashing, role-based authorization (`ADMIN`, `ORGANIZER`, `AGENT_CONTROLE`, `CLIENT`), and ownership checks on every owner-scoped resource so callers can never reach another user's events or reservations. The project also ships a Docker Compose stack, a Jenkins CI pipeline with SonarQube analysis and JaCoCo coverage, a Postman collection, and French study notes documenting the security design.

> **Authentication model:** HTTP Basic on every request, stateless sessions, no JWT and no form login — credentials travel in the `Authorization` header and are verified against the `users` table.

---

## 📋 Table of Contents

-   [Overview](#overview)
-   [Key Features](#key-features)
-   [Technologies Used](#technologies-used)
-   [Project Structure](#project-structure)
-   [Architecture & Domain Model](#architecture--domain-model)
-   [Getting Started](#installation)
-   [Configuration Reference](#configuration-reference)
-   [Verify It Works](#verify-it-works)
-   [API Endpoints](#api-endpoints)
-   [Security Design](#security-design)
-   [Testing](#testing)
-   [CI/CD](#cicd)
-   [Troubleshooting](#troubleshooting)
-   [Documentation & Tooling](#documentation--tooling)
-   [Performance Criteria](#performance-criteria)
-   [Author](#author)
-   [License](#license)

---

## <div id="overview">🎯 Overview</div>

EventPro models the full life of a ticketed event — draft event, priced ticket categories, reservation, payment, check-in scan, sales reporting — and this iteration's focus is protecting that domain: who may call each route, and whose data they may touch once authenticated.

**Main objectives:**

-   Authenticate every non-public request with HTTP Basic, verified against database users (no in-memory user store).
-   Authorize by role at the route level, then by ownership in the service layer (BOLA protection): owner-scoped routes take the caller id from the authenticated principal, never from the URL.
-   Return a consistent JSON error contract for `401`/`403` and business errors alike, without leaking whether an account exists.
-   Keep the ticketing rules intact: event/reservation/payment/ticket state machines, stock and quota checks, promotions, idempotent payment confirmation, refunds on cancellation, and scheduled expiry/completion jobs.
-   Prove it with tests: an authorization matrix, ownership tests, and error-contract tests, plus a CI pipeline that runs them and gates on SonarQube quality.

**Domain model:** `User` (joined-table inheritance: `Administrator`, `Organizer`, `Client`, `ControlAgent` — the subclass determines the single role), `Event`, `TicketCategory`, `EventTicketCategory`, `Reservation` + `ReservationLine`, `Ticket`, `Payment`, `Promotion`, and `Refund`.

---

## <div id="key-features">🛠 Key Features</div>

**1. Authentication**

-   HTTP Basic (`realm="EventPro"`) on every request except public routes (published events, Swagger UI/OpenAPI, actuator health).
-   Database-backed users through `DatabaseUserDetailsService`; passwords stored as BCrypt hashes on `users.password` and never exposed in responses.
-   Stateless sessions (`SessionCreationPolicy.STATELESS`); CSRF disabled because there is no cookie session to forge.
-   Unknown user and wrong password produce identical `401` bodies (no user enumeration), with a `WWW-Authenticate` challenge header.
-   `GET /api/v1/auth/me` returns the currently authenticated user.

**2. Authorization & Ownership (BOLA)**

-   Route rules by role in `SecurityConfig`; any other actuator endpoint beyond health requires `ADMIN`.
-   Owner-scoped routes (`/organizers/me/**`, `/clients/me/**`, `/reservations/**`) derive the caller from the principal (`CurrentUser`), so there is no owner id in the path to tamper with.
-   Services compare the caller with the resource owner; foreign resources answer `404` (hidden) rather than `403`.
-   Organizers manage only their own events, ticket categories, and promotions — admin follows the same ownership rule on events (no bypass). Clients read/pay/cancel only their own reservations; admin may read any reservation/payment but never initiate or confirm a payment.
-   CORS allows the Angular dev origin (`http://localhost:4200`) with `Authorization`/`Content-Type` headers and exposes `WWW-Authenticate`.

**3. Event & Ticket Management**

-   Event lifecycle enforced by state machine: `DRAFT → PUBLISHED → COMPLETED`, cancellation from draft or published; public listing/detail of published events with available seats.
-   Shared ticket-category catalog (find-or-create by name) and per-event categories with price, quantity, and reserved/sold/available stock reporting.
-   Promotion codes per event (percentage or fixed discount) with validity checks.

**4. Reservations, Payments & Check-In**

-   Clients create reservations (event id in the body) with generated reference codes and payment-pending expiration.
-   Payment initiation is repeat-safe; confirmation requires an idempotency key. Cancelling a reservation triggers the refund flow — there is no separate `/refunds` endpoint.
-   Control agents (and admin) scan ticket codes at check-in; already-used or cancelled tickets are rejected.
-   Scheduled jobs expire unpaid reservations and complete finished events (every 60 s, using an injected `Clock`).

**5. Dashboards**

-   Organizer sales (tickets sold, revenue per event), admin overview, and admin reservation history.

**6. Cross-Cutting Concerns**

-   Bean Validation, MapStruct DTO mapping, a typed exception hierarchy mapped by a global handler to a consistent `ErrorResponse` (`timestamp`, `status`, `error`, `message`, `path`).
-   Versioned API under `/api/v1` (centralized in `ApiPaths`), springdoc OpenAPI/Swagger UI with a declared `basicAuth` scheme, Actuator health.
-   Idempotent dev-account seeder for the `local`/`docker` profiles (one account per role).

---

## <div id="technologies-used">💻 Technologies Used</div>

| Layer | Technology | Version / notes |
| --- | --- | --- |
| Language | Java | 25 (`java.version` in `pom.xml`; JDK 25 required to build and run) |
| Framework | Spring Boot | 4.1.1 (parent POM) — `webmvc`, `data-jpa`, `validation`, `security`, `actuator` starters |
| Security | Spring Security | 7 (via `spring-boot-starter-security`) — HTTP Basic, BCrypt, stateless sessions, role + ownership authorization |
| Web server | Apache Tomcat (embedded) | 11.0.29 (pinned in `pom.xml`) |
| Persistence | Spring Data JPA / Hibernate | Schema by Hibernate (`ddl-auto: update`); no Flyway/Liquibase |
| Database | PostgreSQL | 18.6 in the compose stack (`postgres:18.6`); any supported server works locally. JDBC driver 42.7.15 |
| Mapping / boilerplate | MapStruct 1.6.3 / Lombok | Compile-time DTO mapping; annotation processing wired in the POM |
| API docs | springdoc-openapi | 3.1.1, with a declared `basicAuth` scheme in Swagger UI |
| Build | Maven | 3.10.0 via the included wrapper (`mvnw`); JaCoCo 0.8.16 coverage, Sonar scanner plugin 5.9.0.7382, Failsafe for `*IT` tests |
| Tests | JUnit / Spring Security Test / Testcontainers | Unit, authorization-matrix/ownership ITs, PostgreSQL-backed service ITs |
| Containers | Docker / Docker Compose | Multi-stage `Dockerfile` (`eclipse-temurin:25-jdk` build → `25-jre` runtime); compose stack with secret-file DB password + healthcheck |
| CI/CD | Jenkins + SonarQube | `Jenkinsfile` pipeline; reproducible Jenkins/SonarQube/registry/Mailpit stack in `ci/` (JCasC) |

---

## <div id="project-structure">📁 Project Structure</div>

```
📦 EventPro-Spring-Security
├── pom.xml
├── Dockerfile
├── docker-compose.yml
├── Jenkinsfile
├── ci/                       # Jenkins + SonarQube compose stack (JCasC)
├── docs/security/            # French study notes, Mermaid diagrams, cURL test guide
├── postman/                  # EventPro-BasicAuth Postman collection
├── .env.example
└── src
    ├── main
    │   ├── java/com/eventpro
    │   │   ├── EventproApiApplication.java
    │   │   ├── advice/          # GlobalExceptionHandler
    │   │   ├── config/          # SecurityConfig, OpenApiConfig, dev-account seeder, Clock
    │   │   ├── controller/      # ApiPaths, Auth/Admin, dashboards, events, tickets, ...
    │   │   ├── domain/          # CodeGenerator, EventDates, enums (state machines)
    │   │   ├── dto/             # request / response (incl. auth)
    │   │   ├── entity/          # Event, reservations, tickets, transactions, users
    │   │   ├── exception/       # badrequest, conflict, notfound, internalservererror
    │   │   ├── mapper/          # MapStruct mappers
    │   │   ├── repository/      # Spring Data JPA repositories
    │   │   ├── scheduler/       # ReservationExpiryJob, EventCompletionJob
    │   │   ├── security/        # Role, DatabaseUserDetailsService, CurrentUser, handlers
    │   │   └── service/         # Business logic + ownership checks
    │   └── resources
    │       ├── application.yaml          # Shared configuration (default profile: local)
    │       ├── application-local.yaml    # Local DB auto-create + dev accounts
    │       └── application-docker.yaml   # Docker profile (secrets via config tree)
    └── test/java/com/eventpro   # Controller, service IT, security and domain tests
```

**Descriptions:**

-   **config/SecurityConfig.java**: The filter chain — HTTP Basic, stateless sessions, CSRF/CORS policy, and the route authorization matrix.
-   **security/**: `Role` (derived from the JPA user subclass), `DatabaseUserDetailsService`, `EventProUserDetails`, `CurrentUser` principal resolution, and the JSON `401`/`403` handlers.
-   **service/**: Business rules plus ownership comparison against the authenticated caller.
-   **docs/security/**: Study notes from security fundamentals to providers/encoders, with sequence/flow diagrams.

---

## <div id="architecture--domain-model">🏗 Architecture & Domain Model</div>

**Layers** (dependencies point downwards only):

```
HTTP request (Authorization: Basic ...)
  → security/      SecurityConfig filter chain (route rules) → DatabaseUserDetailsService (BCrypt check
                   against users.password) → CurrentUser principal; JSON 401/403 handlers
  → controller/    REST endpoints under /api/v1 (ApiPaths), @Valid DTOs; caller id from the principal, never the URL
  → service/       business rules + ownership (BOLA) checks against the authenticated caller
  → repository/    Spring Data JPA interfaces (+ EventSalesProjection for dashboard aggregates)
  → PostgreSQL     tables created/updated by Hibernate (ddl-auto: update)
Cross-cutting: dto/, mapper/ (MapStruct), advice/GlobalExceptionHandler, exception/ (typed hierarchy),
               scheduler/ (expiry/completion jobs), config/ (SecurityConfig, OpenApiConfig, Clock,
               database auto-create, dev-account seeder), domain/ (enums/state machines, CodeGenerator)
```

**Entities** (JPA, `entity/`): `User` (abstract, joined-table inheritance over `users` + `administrators` / `organizers` / `clients` / `control_agents`; shared `id`, `name`, unique `email`, BCrypt `password` — the subclass determines the single role), `Event`, `TicketCategory` (shared catalog), `EventTicketCategory` (price/stock/quota of a category on an event), `Reservation` + `ReservationLine`, `Ticket` (scannable code), `Payment` (idempotency key), `Promotion` (percentage/fixed discount code), `Refund` (created by cancellation). Status enums in `domain/enums/` encode the allowed transitions; illegal ones return typed `409` conflicts.

---

## <div id="installation">📥 Getting Started</div>

Two supported ways to run the API: **locally** with your own PostgreSQL (Option A), or **fully containerized** with Docker Compose (Option B). Both end with the API on `http://localhost:8080`, the schema created by Hibernate, and one seeded dev account per role.

### Prerequisites

| Tool | Version | Needed for |
| --- | --- | --- |
| JDK | **25** (e.g. Eclipse Temurin 25) — check with `java -version` | Option A build/run and tests (older JDKs fail compilation) |
| PostgreSQL server | Any supported release, on `localhost:5432` | Option A only (Option B brings its own `postgres:18.6`) |
| Docker + Compose v2 | Any recent version, daemon running | Option B, and the Testcontainers integration tests |
| Git | Any recent version | Cloning |
| Maven | — | Not needed: `./mvnw` downloads Maven 3.10.0 itself (first run needs network) |

### Step 1 — Clone

```bash
git clone "https://github.com/Sami-Regragui-Work/EventPro-Spring-Security.git"
cd EventPro-Spring-Security
```

### Option A — Run locally against your PostgreSQL

**A1. Prepare the database (choose one):**

- *Let the app create it:* the default `local` profile sets `app.database.auto-create: true` — on startup the app connects to the built-in `postgres` database and creates `epa_db` if missing. The user in `.env` needs the `CREATEDB` privilege (the `postgres` superuser has it). The app creates the *database*, not the server or the user.
- *Create user + database yourself (recommended, least privilege)* — as a PostgreSQL superuser (`psql -U postgres`), with your own placeholders:

    ```sql
    CREATE USER <db_user> WITH PASSWORD '<db_password>';
    CREATE DATABASE epa_db OWNER <db_user>;
    ```

**A2. Configure credentials.** The `local` profile imports `.env` from the project root:

```bash
cp .env.example .env
```

```dotenv
DB_USERNAME=<db_user>        # default in .env.example: postgres
DB_PASSWORD=<db_password>    # your PostgreSQL password — never commit .env (it is git-ignored)
DB_NAME=epa_db               # optional; defaults to epa_db
```

**A3. Build and run:**

```bash
./mvnw spring-boot:run
# …or: ./mvnw clean package -DskipTests && java -jar target/eventpro_api-0.0.1-SNAPSHOT.jar
```

Default profile is `local`; override with `SPRING_PROFILES_ACTIVE=<profile>` or `--spring.profiles.active=<profile>`. Different port: `SERVER_PORT=8081 ./mvnw spring-boot:run`.

### Option B — Run with Docker Compose (app + PostgreSQL)

**B1. Create the database secret file.** Compose mounts `secrets/db.password.txt` as a Docker secret: PostgreSQL reads it via `POSTGRES_PASSWORD_FILE`, and the API reads the same secret as `spring.datasource.password` through Spring's config-tree import (`/run/secrets/`). The file is git-ignored; only `secrets/db.password.example.txt` is committed. Create it with a password **you choose** (no trailing newline needed):

```bash
printf '%s' '<choose-a-database-password>' > secrets/db.password.txt
```

**B2. Start the stack:**

```bash
docker compose up --build        # add -d to run detached; Ctrl-C / docker compose down to stop
```

What happens: the multi-stage `Dockerfile` builds the jar with `eclipse-temurin:25-jdk` (tests skipped — CI's job) and ships it on `eclipse-temurin:25-jre`; PostgreSQL 18.6 starts with database `epa_db`, user `postgres`, a `pgdata` volume, and a `pg_isready` healthcheck; the API (`SPRING_PROFILES_ACTIVE=docker`, host `postgres`, auto-create off because compose already created the DB) starts only once PostgreSQL is healthy, published on `8080:8080`. PostgreSQL itself is **not** published to the host — reach it via `docker compose exec postgres psql -U postgres -d epa_db`.

> ⚠️ The secret only sets the password when the `pgdata` volume is first initialized. Changing `secrets/db.password.txt` afterwards desynchronizes the API from the database — either keep the original password or reset with `docker compose down -v` (destroys all data) and start again.

### Development accounts (seeded, `local` + `docker` profiles)

On startup the idempotent seeder (`DevAccountSeeder`, only when `app.dev-accounts.enabled=true`) creates one account per role if the email does not exist yet, storing BCrypt hashes:

| Email | Role |
| --- | --- |
| `admin@eventpro.dev` | `ADMIN` |
| `orga@eventpro.dev` | `ORGANIZER` |
| `agent@eventpro.dev` | `AGENT_CONTROLE` |
| `client@eventpro.dev` | `CLIENT` |

Passwords are **not** listed here: read them from `app.dev-accounts.accounts` in `src/main/resources/application-local.yaml` (same values in `application-docker.yaml`). These are development-only credentials — never reuse them outside local development, and disable the seeder (`--app.dev-accounts.enabled=false`) anywhere else. Changing a password in the YAML does not update an already-seeded account (the seeder skips existing emails); delete the user row or reset the database to re-seed.

### Useful URLs

| URL | Purpose | Auth |
| --- | --- | --- |
| `http://localhost:8080/api/v1/...` | REST API | HTTP Basic (except public event listing/detail) |
| `http://localhost:8080/swagger-ui/index.html` | Swagger UI — click **Authorize** and enter a dev account | UI public; calls use your credentials |
| `http://localhost:8080/v3/api-docs` | OpenAPI document | Public |
| `http://localhost:8080/actuator/health` | Health check | Public |
| `http://localhost:8080/actuator/**` | Other actuator endpoints | `ADMIN` |

---

## <div id="configuration-reference">⚙️ Configuration Reference</div>

Configuration lives in `src/main/resources/`: `application.yaml` (shared) + one file per profile. **Never put real passwords in these files or in git** — `.env` locally, secret files in Docker/CI (`secrets/*.example.txt` show the expected formats; real secret files are git-ignored).

| Setting | Where | Default / meaning |
| --- | --- | --- |
| `spring.profiles.default` | `application.yaml` | `local` |
| `DB_NAME` → `app.database.name` | `.env` / environment | `epa_db` (compose hard-codes `epa_db` / user `postgres`) |
| `DB_USERNAME` → `spring.datasource.username` | `.env` / environment | `postgres` |
| `DB_PASSWORD` → `spring.datasource.password` | `.env` (local); `/run/secrets/spring.datasource.password` secret (docker) | Must be supplied; no usable default |
| `app.database.host` / `port` | profile file / `application.yaml` | `localhost` (`local`) or `postgres` (`docker`) / `5432` |
| `app.database.auto-create` | profile file | `true` (`local`) / `false` (`docker`) |
| `app.dev-accounts.enabled` + `accounts` | profile files | `true` in `local`/`docker`; forced `false` in tests via Surefire/Failsafe system properties |
| `spring.jpa.hibernate.ddl-auto` | `application.yaml` | `update` (creates/alters tables, never drops) |
| `spring.jpa.show-sql` | `application.yaml` | `true` (development SQL logging) |
| `hibernate.default_batch_fetch_size` | `application.yaml` | `50` |
| `spring.data.web.pageable.max-page-size` | `application.yaml` | `100` |
| `server.port` | not set in files | `8080` (override with `SERVER_PORT`; compose maps `8080:8080`) |

---

## <div id="verify-it-works">✅ Verify It Works</div>

Replace `<password>` with the account's password from `application-local.yaml` (see [Development accounts](#installation)). Dates must be in the future, sales window before the event start.

```bash
BASE=http://localhost:8080/api/v1
ORGA='orga@eventpro.dev:<password>'
CLIENT='client@eventpro.dev:<password>'
AGENT='agent@eventpro.dev:<password>'
ADMIN='admin@eventpro.dev:<password>'

# 1. Health (public) + who am I (authenticated)
curl -s http://localhost:8080/actuator/health
curl -s -u "$ORGA" $BASE/auth/me

# 2. Unauthenticated call to a protected route -> 401 with WWW-Authenticate
curl -si $BASE/organizers/me | head -n 5

# 3. Organizer creates a draft event -> note the returned "id" as EVENT_ID
curl -s -u "$ORGA" -X POST $BASE/events \
  -H 'Content-Type: application/json' \
  -d '{
        "title": "Demo Concert",
        "description": "Smoke-test event",
        "location": "Rabat",
        "startDate": "2027-06-01T20:00:00Z",
        "endDate": "2027-06-01T23:00:00Z",
        "salesOpeningDate": "2027-01-01T00:00:00Z",
        "salesClosingDate": "2027-06-01T19:00:00Z",
        "capacity": 100
      }'

# 4. Attach a ticket category -> note the returned "id" as EVENT_TICKET_CATEGORY_ID, then publish
curl -s -u "$ORGA" -X POST $BASE/events/<EVENT_ID>/ticket-categories \
  -H 'Content-Type: application/json' \
  -d '{"name":"Standard","unitPrice":50.00,"totalQuantity":100,"maxQuotaPerClient":4}'
curl -s -u "$ORGA" -X POST $BASE/events/<EVENT_ID>/publish

# 5. Public listing (no credentials needed)
curl -s $BASE/events

# 6. Client reserves (eventId in the body) -> note the returned "reference"
curl -s -u "$CLIENT" -X POST $BASE/reservations \
  -H 'Content-Type: application/json' \
  -d '{"eventId":<EVENT_ID>,"reservationLines":[{"eventTicketCategoryId":<EVENT_TICKET_CATEGORY_ID>,"quantity":2}]}'

# 7. Initiate + confirm payment (idempotency key makes retries safe)
curl -s -u "$CLIENT" -X POST $BASE/reservations/<REFERENCE>/payment
curl -s -u "$CLIENT" -X POST $BASE/reservations/<REFERENCE>/payment/confirm \
  -H 'Content-Type: application/json' \
  -d '{"idempotencyKey":"<unique-key-per-payment-attempt>"}'

# 8. Check-in with the issued ticket code (agent role); a second scan returns 409
curl -s -u "$AGENT" -X POST $BASE/check-in/scan \
  -H 'Content-Type: application/json' -d '{"code":"<ticket_code>"}'

# 9. Dashboards
curl -s -u "$ORGA"  $BASE/organizers/me/dashboard/sales
curl -s -u "$ADMIN" $BASE/admin/dashboard
```

Ownership check worth trying: repeat step 6's reservation read (`GET $BASE/reservations/<REFERENCE>`) as the organizer — a foreign resource answers `404`, not `403` (BOLA protection). The full T01–T13 access matrix is in `docs/security/tests-curl.md`, and `postman/EventPro-BasicAuth.postman_collection.json` runs the same flow folder by folder.

---

## <div id="api-endpoints">🔌 API Endpoints</div>

All routes are under `/api/v1`.

| Capability | Route | Allowed |
| --- | --- | --- |
| List / detail published events | `GET /events`, `GET /events/{id}` | anyone |
| Create event | `POST /events` | `ORGANIZER`, `ADMIN` (own) |
| My events | `GET /organizers/me/events` | `ORGANIZER` |
| Update / publish / cancel / end | `PATCH /events/{id}`, `POST /events/{id}/publish\|cancel\|end` | `ORGANIZER` (own), `ADMIN` (own) |
| Event ticket categories | `GET/POST /events/{id}/ticket-categories`, `PATCH/DELETE /events/{id}/ticket-categories/{categoryId}` | `ORGANIZER` (own), `ADMIN` (own) |
| Promotions | `GET/POST /events/{id}/promotions`, `DELETE /events/{id}/promotions/{promotionId}` | `ORGANIZER` (own), `ADMIN` (own) |
| Category catalog | `GET/POST /ticket-categories` | `ORGANIZER`, `ADMIN` |
| Organizer profile + sales | `GET /organizers/me`, `GET /organizers/me/dashboard/sales` | `ORGANIZER` |
| Client profile | `GET /clients/me` | `CLIENT` |
| Create reservation | `POST /reservations` (`eventId` in the body) | `CLIENT` |
| Read / cancel reservation | `GET /reservations/{reference}`, `POST /reservations/{reference}/cancel` | `CLIENT` (own), `ADMIN` |
| Payments | `POST /reservations/{reference}/payment`, `POST /reservations/{reference}/payment/confirm`, `GET /reservations/{reference}/payment` | `CLIENT` (own); `ADMIN` read-only |
| Check-in | `POST /check-in/scan` | `AGENT_CONTROLE`, `ADMIN` |
| Current user | `GET /auth/me` | any authenticated |
| Admin overview | `GET /admin/dashboard` | `ADMIN` |
| Admin reservation history | `GET /admin/dashboard/reservations` | `ADMIN` |
| Admin users/profiles | `GET /admin/users`, `GET /admin/organizers/{id}`, `GET /admin/clients/{id}` | `ADMIN` |
| Health | `GET /actuator/health` | anyone |
| Other actuator endpoints | `/actuator/**` | `ADMIN` |

---

## <div id="security-design">🛡️ Security Design</div>

-   **Authentication**: HTTP Basic on every request except public routes; stateless sessions; CSRF disabled (no cookie session exists to protect).
-   **Passwords**: BCrypt hashes on `users.password`; password fields are never serialized in API responses.
-   **Roles**: `ADMIN`, `ORGANIZER`, `AGENT_CONTROLE`, `CLIENT` — one role per account, derived from the JPA subclass by `Role.of(user)`.
-   **Ownership (BOLA)**: the caller id comes from the authenticated principal, never from the path; services compare it with the resource owner and answer `404` for foreign resources.
-   **Errors**: `401` with `WWW-Authenticate: Basic realm="EventPro"` and the project `ErrorResponse` JSON body; `403` JSON body for authenticated-but-forbidden requests; identical bodies for unknown user vs wrong password.
-   **CORS**: `http://localhost:4200` (Angular dev) with `Authorization`/`Content-Type`; exposes `WWW-Authenticate`.
-   **Swagger**: public UI/document with a declared `basicAuth` HTTP Basic scheme.

**Deviations from the original security brief:**

-   **Users are database-backed**, not an `InMemoryUserDetailsManager`: a single source of truth, so an authenticated account always has a database row and an id — which controllers and ownership checks need (`CurrentUser.id()`). In-memory users would require a parallel identity map.
-   **Payments/refunds live under their reservation** (`/reservations/{reference}/payment[/confirm]`), matching the existing domain; publishing stays `POST /events/{id}/publish`.
-   **No `/refunds` endpoint**: cancelling a reservation triggers the refund; refunds are not a separate resource.
-   **Admin cannot create an event on behalf of an organizer**: an event always has an owner; admin-created events belong to the admin.

---

## <div id="testing">🧪 Testing</div>

```bash
# Unit + controller tests (Surefire)
./mvnw test

# Full build: unit + integration tests (Failsafe *IT, Testcontainers PostgreSQL — Docker daemon required)
./mvnw clean verify

# One class / one security IT
./mvnw test -Dtest=RoleTest
./mvnw verify -Dit.test=RouteAccessMatrixIT
```

Tests never touch your dev database or dev accounts: integration tests get a throwaway PostgreSQL container, and Surefire/Failsafe force `app.database.auto-create=false` and `app.dev-accounts.enabled=false`. JaCoCo writes unit coverage to `target/site/jacoco/` and integration coverage to `target/site/jacoco-it/`; test reports land in `target/surefire-reports/` and `target/failsafe-reports/`.

Beyond controller/service/domain tests, the security suite (`src/test/java/com/eventpro/security/`) covers the authorization matrix (one test per route rule: `RouteAccessMatrixIT`, `SecurityAccessMatrixIT`), ownership/BOLA cases (`OwnershipBolaIT`, `ServiceAccessDeniedIT`), the `401`/`403` error contract (`BasicAuthChallengeIT`), password non-exposure (`PasswordNotExposedIT`), and the security building blocks (`Role`, `EventProUserDetails`, `DatabaseUserDetailsService`, dev-account binding/seeding).

---

## <div id="cicd">🚀 CI/CD</div>

The `Jenkinsfile` pipeline (JDK 25, SCM polling, no concurrent builds) runs:

1.  **Test** — unit + integration tests (`clean verify`, Testcontainers).
2.  **Sonar analysis** — SonarQube scan waiting on the quality gate.
3.  **Coverage** — JaCoCo report publication.
4.  **Package** — archive the built jar as a fingerprinted artifact.
5.  **Docker image / Publish** — build the image tagged with the short commit hash (plus `latest`) and push it to the configured registry.

JUnit results are always published; failures send an email notification. Pipeline assumptions: a Jenkins tool installation named `temurin-25`, a SonarQube server configured in Jenkins as `sonarqube`, a Docker daemon reachable from the agent, and a registry at `localhost:5000` (images are pushed as `localhost:5000/eventpro-api:<short-sha>` and `:latest`).

**Reproducing the CI environment (`ci/`):** `ci/docker-compose.yml` starts Jenkins (JCasC from `ci/jenkins/casc.yaml`, setup wizard disabled), SonarQube (community) with its own PostgreSQL 16 database and a one-shot admin-password initializer, Mailpit (SMTP capture for the failure emails), and a local Docker registry. Before the first start you must create the secret files it mounts (git-ignored; see the `secrets/*.example.txt` templates — choose your own values, never commit the real files):

```bash
printf '%s' '<choose-a-jenkins-admin-password>' > secrets/jenkins.password.txt
printf '%s' '<choose-a-sonar-db-password>'      > secrets/sonar.db.password.txt
printf '%s' '<choose-a-sonar-admin-password>'   > secrets/sonar.admin.password.txt
printf '%s' '<sonar-token-generated-in-sonarqube>' > secrets/sonar.token.txt
# plus secrets/github_deploy_key (SSH private key Jenkins uses to poll/clone the repo)
```

The Jenkins container bind-mounts a host JDK 25 (`JAVA_HOME`, default `~/.jdks/temurin-25.0.5`) and the host Docker socket (set `DOCKER_GID` to your docker group's id if it differs from the default), so Testcontainers and `docker build` work from inside the pipeline. Ports (all overridable via environment): Jenkins `8081` (`JENKINS_HTTP_PORT`), SonarQube `9000` (`SONAR_HTTP_PORT`), Mailpit UI `8025`, registry `5000`.

```bash
docker compose -f ci/docker-compose.yml up --build -d
```

SonarQube's first boot is slow (healthcheck `start_period` is 120 s); the `sonar-init` service waits for it and sets the admin password from the secret. Generate the Sonar token in the SonarQube UI after first login, put it in `secrets/sonar.token.txt`, and restart the stack so Jenkins picks it up.

---

## <div id="documentation--tooling">📚 Documentation & Tooling</div>

-   **Study notes**: `docs/security/` — French notes from security fundamentals and Spring Security architecture through Basic authentication, CSRF/CORS/sessions, form login, and `UserDetails`/providers/encoders, with Mermaid diagrams (filter chain, Basic auth sequence, CSRF/CORS flows).
-   **cURL test guide**: `docs/security/tests-curl.md` — the T01–T13 access matrix, data setup, ownership checks, and error contract.
-   **Postman collection**: `postman/EventPro-BasicAuth.postman_collection.json` — import it, start the app, then run the folders in order (public → organizer → client → agent → admin).

---

## <div id="troubleshooting">🧯 Troubleshooting</div>

| Symptom | Likely cause & fix |
| --- | --- |
| Compilation errors / `Unsupported class file major version` | Wrong JDK — this project needs **JDK 25**. Check `java -version` and `JAVA_HOME` (Docker/CI already pin Temurin 25). |
| `Connection to localhost:5432 refused` (local run) | PostgreSQL not running on 5432, or you launched from outside the project root so `.env` was not found. Start PostgreSQL; run `./mvnw` from the repo root. |
| `password authentication failed` (local) | `.env` credentials don't match PostgreSQL — fix `DB_USERNAME`/`DB_PASSWORD` or recreate the user (Option A1). |
| `permission denied to create database` | Auto-create needs `CREATEDB`. Grant it, use the `postgres` superuser locally, or pre-create `epa_db` (Option A1). |
| `docker compose up` fails: secret file not found | `secrets/db.password.txt` does not exist yet — create it as in Option B1 (only the `.example.txt` template is committed). |
| API container cannot log in to PostgreSQL after you changed the secret | The password was fixed when the `pgdata` volume was first initialized. Restore the original secret, change the password inside PostgreSQL, or reset with `docker compose down -v` (data loss) and start fresh. |
| `401` on every authenticated call | Wrong email/password pair, or the dev accounts were never seeded (seeder disabled, or a non-`local`/`docker` profile). Passwords live in `application-local.yaml` / `application-docker.yaml`; unknown user and wrong password intentionally return identical `401` bodies. |
| Changed a dev password in YAML but login still uses the old one | The seeder is idempotent and skips existing emails. Delete that user row (or reset the database/volume) and restart to re-seed. |
| `403` although logged in | Authenticated but wrong role for the route — check the [endpoint table](#api-endpoints). A *foreign* resource (someone else's event/reservation) returns `404` by design, not `403`. |
| `Port 8080 was already in use` | Local app and compose stack (or two copies) running together. Stop one, or use `SERVER_PORT=8081` locally. |
| Integration tests fail to start containers | Docker daemon not running (Testcontainers). Start Docker, or run only `./mvnw test`. |
| Jenkins pipeline fails at Sonar / publish stage | The `sonarqube` server config, Sonar token secret, `temurin-25` tool, or `localhost:5000` registry is missing — see the CI prerequisites above. |
| Tables look stale after pulling new code | `ddl-auto: update` never drops/renames. For a clean dev slate, drop/recreate `epa_db` locally or `docker compose down -v`. |

---

## <div id="performance-criteria">⚙️ Performance Criteria</div>

-   Every non-public route requires authentication; every route rule is covered by an authorization-matrix test.
-   Ownership is enforced in the service layer, so a valid role alone never grants access to another user's data.
-   Illegal state transitions, insufficient stock, and quota violations are rejected with typed conflict errors; unpaid reservations expire automatically.
-   Payment initiation/confirmation are idempotent, so client retries are safe.
-   List endpoints are paginated with a capped page size (100); Hibernate batch fetching avoids one query per row on dashboard pages.
-   CI gates on tests plus the SonarQube quality gate before packaging and publishing the Docker image.

---

## <div id="author">👤 Author</div>

Sami Regragui

---

## <div id="license">📄 License</div>

Educational and open for internal/professional/commercial adaptation with this README attached.

---

**Tech stack:** Java 25 | Spring Boot 4.1 | Spring Security 7 (HTTP Basic, BCrypt) | Spring Data JPA | PostgreSQL | MapStruct | springdoc-openapi | Testcontainers | Docker | Jenkins | SonarQube
**Goal:** A rule-driven event ticketing API where authentication, role authorization, and ownership checks protect every route and every user's data.
