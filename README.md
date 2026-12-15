# ClinicFlow | MediQueue

A role-based, full-stack outpatient department (OPD) management system that connects patient registration, doctor-specific queues and clinical consultations in a single workflow.

**Status:** Functional Phase 3 MVP — manually tested by the developer. Automated testing and production hardening are pending.

## Features

- **Authentication:** clinic ID and mobile login, BCrypt password verification, JWT authentication and role-based access control.
- **Patient management:** registration, mobile-number search and patient details.
- **Doctor management:** registration, profile updates and activation/deactivation.
- **Queue management:** walk-in and online token types, doctor-wise queues, call next, skip, no-show and cancellation.
- **Consultations:** one-click start, automatic navigation, active visit recovery after refresh, persistent clinical notes and completion.
- **Dashboard:** queue statistics and automatic refresh every five seconds; doctor-specific views.
- **Clinic settings:** online booking availability, daily token limits and OPD timings.
- **Waiting room:** display currently called patients and queue information.

## Technology stack

| Layer | Technology |
|---|---|
| Frontend | React 19, TypeScript, Vite, CSS, Tailwind CSS |
| Backend | Java 21, Spring Boot, Spring MVC |
| Persistence | Spring Data JPA, Hibernate, PostgreSQL |
| Security | Spring Security, JWT (JJWT), BCrypt |
| API client | Axios, REST |
| Tooling | Maven Wrapper, npm, Git, Postman |

## Architecture

```mermaid
flowchart TD
    U[Owner / Receptionist / Doctor] --> F[React frontend]
    F -->|REST / Bearer JWT| S[Spring Security]
    S --> C[REST controllers]
    C --> B[Business services]
    B --> R[JPA repositories]
    R --> D[(PostgreSQL)]
```

## Consultation workflow

```mermaid
stateDiagram-v2
    [*] --> WAITING: Generate token
    WAITING --> CALLED: Call next
    CALLED --> IN_PROGRESS: Start visit
    IN_PROGRESS --> COMPLETED: Save notes and complete visit
    WAITING --> SKIPPED
    CALLED --> SKIPPED
    CALLED --> NO_SHOW
    WAITING --> CANCELLED
```

Starting a consultation creates a visit and updates the token in a transaction. Completing it requires saved clinical notes and updates both the visit and token. Doctor-level pessimistic locking and unique database indexes protect the consultation lifecycle. The frontend restores active consultations from the backend and polls queue/dashboard data every five seconds rather than using WebSockets.

## Roles

| Role | Responsibilities |
|---|---|
| OWNER | Clinic overview, doctor management, settings and token generation |
| RECEPTION | Patient registration, token generation, skip and cancellation |
| DOCTOR | Own queue actions, consultation start/resume, clinical notes and completion |

Doctor-specific UI filtering complements backend authorization for consultation mutations. Clinic-wide read permissions are not equivalent to strict doctor-only data isolation.

## Database model

```mermaid
erDiagram
    CLINICS ||--o{ USERS : contains
    CLINICS ||--o{ DOCTORS : contains
    CLINICS ||--o{ PATIENTS : registers
    CLINICS ||--o| CLINIC_SETTINGS : configures
    USERS o|--o| DOCTORS : links
    CLINICS ||--o{ TOKENS : issues
    DOCTORS ||--o{ TOKENS : receives
    PATIENTS ||--o{ TOKENS : receives
    TOKENS ||--o| VISITS : creates
    VISITS ||--o| VISIT_NOTES : records
```

## Repository structure

```text
ClinicFlow/
├── clinic-backend/
│   ├── src/main/java/com/clinic/
│   │   ├── config/
│   │   ├── controller/
│   │   ├── dto/
│   │   ├── entity/
│   │   ├── repository/
│   │   ├── security/
│   │   └── service/
│   ├── src/main/resources/
│   ├── src/test/
│   └── pom.xml
├── frontend/
│   ├── src/components/
│   ├── src/context/
│   ├── src/pages/
│   ├── src/services/
│   └── package.json
├── database/schema.sql
└── README.md
```

## Local setup

Prerequisites: Java 21, Node.js compatible with the installed Vite version, npm, PostgreSQL and Git. Maven Wrapper is included.

```bash
git clone https://github.com/ManasBhat3166/ClinicFlow.git
cd ClinicFlow
```

Create a database and apply the schema using pgAdmin or psql:

```sql
CREATE DATABASE clinic_db;
```

```bash
psql -U postgres -d clinic_db -f database/schema.sql
```

For Phase 3, ensure the following indexes are present (resolve existing duplicate records before applying):

```sql
CREATE UNIQUE INDEX IF NOT EXISTS uq_visits_token_id ON visits(token_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_doctor_active_visit ON visits(clinic_id, doctor_id) WHERE completed_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_visit_notes_visit_id ON visit_notes(visit_id);
```

A fresh database also needs clinic, user and doctor records, clinic settings and BCrypt password hashes for login. The original schema does not seed accounts. Use your local provisioning procedure; do not insert plaintext passwords. Ensure any later schema changes in your development database are included in the repository before distributing it.

### Backend

Create a local `clinic-backend/src/main/resources/application.properties`:

```properties
spring.datasource.url=${DB_URL}
spring.datasource.username=${DB_USERNAME}
spring.datasource.password=${DB_PASSWORD}
spring.jpa.hibernate.ddl-auto=none
app.jwt.secret=${JWT_SECRET}
app.jwt.expiration=${JWT_EXPIRATION:86400000}
```

Set the environment variables in your terminal. `DB_URL` should be `jdbc:postgresql://localhost:5432/clinic_db`. `JWT_SECRET` must be a strong Base64-encoded key of at least 32 random bytes. Do not commit credentials. The JWT property prefix must match `JwtService`.

```powershell
cd clinic-backend
.\mvnw.cmd spring-boot:run
```

On Linux/macOS use `./mvnw spring-boot:run` instead.

Health endpoint: `http://localhost:8080/api/health`.

### Frontend

In another terminal, from the repository root:

```bash
cd frontend
npm ci
npm run dev
```

Create `frontend/.env` if a custom API URL is required:

```env
VITE_API_BASE_URL=http://localhost:8080/api
```

Open `http://localhost:5173`.

## Selected REST endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/auth/login` | Authenticate |
| POST | `/api/tokens` | Generate token |
| GET | `/api/tokens/clinic-queue` | Today's clinic queue |
| GET | `/api/tokens/queue` | Doctor queue |
| POST | `/api/tokens/call-next` | Call next patient |
| PATCH | `/api/tokens/{tokenId}/status` | Skip, no-show or cancel |
| POST | `/api/visits/start` | Start consultation |
| GET | `/api/visits/active` | Restore active visit |
| POST | `/api/visit-notes` | Save clinical notes |
| GET | `/api/visit-notes/{visitId}` | Retrieve notes |
| PATCH | `/api/visits/{visitId}/complete` | Complete consultation |
| GET | `/api/visits/patient/{patientId}` | Patient visit history |

Protected endpoints require a Bearer JWT and appropriate role/ownership checks. Queue endpoints use clinic and/or doctor query parameters; active visits use clinicId and userId.

## Testing and build

```powershell
# From clinic-backend
.\mvnw.cmd test
```

```bash
# From frontend
npm run build
npm run lint
```

The original repository contains a Spring context smoke test. Expanded unit, integration, authorization and concurrency tests are planned; no automated pass count or coverage is claimed. Use a separate test database for integration tests.

## Security and limitations

- Clinic-level access checks and doctor ownership checks on consultation actions.
- Transactional updates and database integrity constraints.
- Keep local secrets out of version control.
- Production security review, audit logging, backup strategy, HTTPS and medical-data privacy safeguards are pending.
- Use synthetic patient data for demonstrations. This MVP is not certified or ready for clinical production use.

## Roadmap

- Automated unit and integration testing
- Reproducible database migrations and demo provisioning
- Docker containerization and deployment
- Structured digital prescriptions and printable PDFs
- Appointment scheduling and notifications

## Author

**Manas Bhat** — [GitHub](https://github.com/ManasBhat3166)
