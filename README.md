# 🔐 EventPro API — Spring Security

A Spring Boot REST API for event ticketing — organizers publish events, clients reserve and pay for tickets, control agents scan tickets at the door, and administrators get an overview — secured end to end with Spring Security: HTTP Basic authentication against database-backed users, BCrypt password hashing, role-based authorization (`ADMIN`, `ORGANIZER`, `AGENT_CONTROLE`, `CLIENT`), and ownership checks on every owner-scoped resource so callers can never reach another user's events or reservations. The project also ships a Docker Compose stack, a Jenkins CI pipeline with SonarQube analysis and JaCoCo coverage, a Postman collection, and French study notes documenting the security design.

> **Authentication model:** HTTP Basic on every request, stateless sessions, no JWT and no form login — credentials travel in the `Authorization` header and are verified against the `users` table.

---

## 📋 Table of Contents

-   [Overview](#overview)
-   [Key Features](#key-features)
-   [Technologies Used](#technologies-used)
-   [Project Structure](#project-structure)
-   [Installation](#installation)
-   [API Endpoints](#api-endpoints)
-   [Security Design](#security-design)
-   [Testing](#testing)
-   [CI/CD](#cicd)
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

-   **Java 25**: Language level set in `pom.xml`
-   **Spring Boot 4.1.1**: WebMVC, Data JPA, Validation, Actuator starters
-   **Spring Security 7** (`spring-boot-starter-security`): HTTP Basic, BCrypt, role-based route rules
-   **PostgreSQL**: Database via Spring Data JPA / Hibernate (`ddl-auto: update`); PostgreSQL 18.6 in the compose stack
-   **MapStruct 1.6.3** / **Lombok**: DTO mapping and boilerplate reduction
-   **springdoc-openapi 3.1.1**: OpenAPI document and Swagger UI
-   **Maven** (wrapper included): Build, with JaCoCo coverage and SonarQube analysis configured in the POM
-   **JUnit / Spring Security Test / Testcontainers**: Unit, security, and PostgreSQL-backed integration tests
-   **Docker / Docker Compose**: API image plus PostgreSQL with secret-file password and healthcheck
-   **Jenkins**: CI pipeline (tests, Sonar quality gate, coverage, packaging, Docker image publish)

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

## <div id="installation">📥 Installation</div>

**Requirements:**

-   JDK 25 and PostgreSQL on `localhost:5432` (local run), or
-   Docker with Compose (container run and Testcontainers integration tests)

**Option A — run locally:**

1. Clone the repository
    ```bash
    git clone "https://github.com/Sami-Regragui-Work/EventPro-Spring-Security.git"
    cd EventPro-Spring-Security
    ```
2. Copy `.env.example` to `.env` and fill in your PostgreSQL credentials (`DB_USERNAME`, `DB_PASSWORD`, `DB_NAME`, default database `epa_db`). The default `local` profile creates the database/schema and seeds the dev accounts.
3. Run the application
    ```bash
    ./mvnw spring-boot:run
    ```

**Option B — run with Docker Compose:**

```bash
docker compose up --build
```

This builds the API image and starts PostgreSQL (healthchecked; the API waits for it). The API runs with the `docker` profile on `http://localhost:8080`, and the database password is read from a secret file under `secrets/` (see the `*.example.txt` templates there — never commit real secret files).

**Useful URLs:**

| URL | Purpose |
| --- | --- |
| `http://localhost:8080/api/v1/...` | REST API |
| `http://localhost:8080/swagger-ui/index.html` | Swagger UI (use **Authorize** with a dev account) |
| `http://localhost:8080/v3/api-docs` | OpenAPI document |
| `http://localhost:8080/actuator/health` | Health check (public) |

**Development accounts** (`local` and `docker` profiles only): one seeded account per role — `admin@eventpro.dev` (`ADMIN`), `orga@eventpro.dev` (`ORGANIZER`), `agent@eventpro.dev` (`AGENT_CONTROLE`), `client@eventpro.dev` (`CLIENT`). Their passwords are defined in the profile configuration files; the seeder is idempotent (creates an account only when the email does not exist). These are dev-only credentials — disable the seeder (`app.dev-accounts.enabled`) and never reuse them outside local development.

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
# Unit tests
./mvnw test

# Full build: unit + integration (Testcontainers — Docker required)
./mvnw clean verify
```

Beyond controller/service/domain tests, the security suite covers the authorization matrix (one test per route rule), ownership/BOLA cases, the `401`/`403` error contract, password non-exposure, and the security building blocks (`Role`, `EventProUserDetails`, `DatabaseUserDetailsService`, dev-account binding/seeding).

---

## <div id="cicd">🚀 CI/CD</div>

The `Jenkinsfile` pipeline (JDK 25, SCM polling, no concurrent builds) runs:

1.  **Test** — unit + integration tests (`clean verify`, Testcontainers).
2.  **Sonar analysis** — SonarQube scan waiting on the quality gate.
3.  **Coverage** — JaCoCo report publication.
4.  **Package** — archive the built jar as a fingerprinted artifact.
5.  **Docker image / Publish** — build the image tagged with the short commit hash (plus `latest`) and push it to the configured registry.

JUnit results are always published; failures send an email notification. The `ci/` directory contains the Jenkins + SonarQube compose stack with configuration-as-code to reproduce the environment.

---

## <div id="documentation--tooling">📚 Documentation & Tooling</div>

-   **Study notes**: `docs/security/` — French notes from security fundamentals and Spring Security architecture through Basic authentication, CSRF/CORS/sessions, form login, and `UserDetails`/providers/encoders, with Mermaid diagrams (filter chain, Basic auth sequence, CSRF/CORS flows).
-   **cURL test guide**: `docs/security/tests-curl.md` — the T01–T13 access matrix, data setup, ownership checks, and error contract.
-   **Postman collection**: `postman/EventPro-BasicAuth.postman_collection.json` — import it, start the app, then run the folders in order (public → organizer → client → agent → admin).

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
