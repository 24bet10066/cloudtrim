# CloudTrim

CloudTrim turns cloud inventory into clear, tenant-scoped FinOps actions and measurable savings.
Java rules keep every waste finding and recovery estimate deterministic; optional AI only explains what to do next.

## Architecture

```mermaid
flowchart LR
    Browser["Executive dashboard"]
    API["Spring MVC API"]
    Security["Spring Security 7 / JWT / tenant context"]
    Scanner["Read-only inventory + demo scanner"]
    Rules["Java WasteRule strategies"]
    Advisor["Spring AI advisor or deterministic fallback"]
    DB[("PostgreSQL / Flyway")]
    Browser --> API
    API --> Security
    Security --> Scanner
    Security --> Rules
    Security --> Advisor
    Scanner --> DB
    Rules --> DB
    Advisor --> DB
```

The application is a single modular Spring Boot monolith. The built-in Live Demo registers an isolated workspace,
scans 35 representative resources, and deterministically finds 14 sample waste opportunities.

## Multi-tenant security

- Every authenticated request receives its tenant ID from a verified, signed JWT claim.
- Data access and finding operations include that tenant ID; a foreign tenant's finding resolves as `404`.
- `ADMIN` users can scan and resolve or ignore findings. `VIEWER` users can view dashboards and request advisory summaries.
- The Spring AI tool set is read-only and obtains the active tenant from `TenantContext`; it cannot mutate cloud resources or findings.
- Authenticated API errors use RFC 7807 problem details. `/api/health` and `/actuator/health` are public; operational actuator endpoints require authentication.

## Deterministic FinOps and optional Spring AI

`WasteRule` implementations calculate waste in Java and persist the source finding, monthly/annual USD amounts, and a suggested CLI command. Dashboard savings, INR conversion, and the AI response's recovery totals use the same Java values; model output never changes financial calculations.

When `OPENAI_API_KEY` is configured, Spring AI can produce a structured briefing and use tenant-scoped, read-only tools. With no key or an unavailable provider, CloudTrim returns a structured deterministic briefing automatically. The application, tests, and Live Demo do not require external AI credentials.

## Run locally

Requirements: Docker with Compose. No local Maven, database, AI key, or frontend build is required to launch the stack.

```bash
docker compose up -d --build
```

Open [http://localhost:8080](http://localhost:8080) and click **Launch Live Demo**. The app and Postgres containers have health checks. Local Compose uses an explicitly development-only JWT secret; set `JWT_SECRET` before deploying anywhere persistent.

Useful endpoints:

- `GET /api/health`
- `GET /actuator/health`
- `GET /api/dashboard`
- `GET /api/findings`
- `POST /api/scan/demo` (ADMIN)
- `POST /api/ai/executive-briefing`
- `POST /api/ai/findings/{id}/remediation-guide`
- `GET /api/export/findings.csv`

## Test and build

Run the complete Maven suite and verification lifecycle:

```bash
mvn clean verify
```

Build the production image:

```bash
docker build -t cloudtrim:local .
```

## Deployment configuration

The `prod` profile reads configuration from environment variables:

| Variable | Required | Purpose |
| --- | --- | --- |
| `DATABASE_URL` | Yes | JDBC URL for PostgreSQL, for example `jdbc:postgresql://db-host:5432/cloudtrim` |
| `DATABASE_USERNAME` | Deployment-specific | Database user |
| `DATABASE_PASSWORD` | Deployment-specific | Database password |
| `JWT_SECRET` | Yes | Signing key of at least 256 bits; keep it secret and rotate deliberately |
| `PORT` | No | HTTP port (default `8080`) |
| `USD_INR` | No | Deterministic display conversion rate (default `83.00`) |
| `OPENAI_API_KEY` | No | Enables live Spring AI; leave unset for the deterministic advisor |
| `OPENAI_BASE_URL` | No | OpenAI-compatible API base URL |
| `OPENAI_MODEL` | No | Chat model name (default `gpt-4o-mini`) |

Example:

```bash
export DATABASE_URL='jdbc:postgresql://db-host:5432/cloudtrim'
export DATABASE_USERNAME='cloudtrim'
export DATABASE_PASSWORD='replace-with-a-secret'
export JWT_SECRET='replace-with-a-random-secret-at-least-32-bytes-long'
docker run --rm -p 8080:8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e DATABASE_URL -e DATABASE_USERNAME -e DATABASE_PASSWORD -e JWT_SECRET \
  -e PORT=8080 -e USD_INR=83.00 \
  cloudtrim:local
```

The runtime image uses Java 21, runs as a non-root user, and includes a health check. Database schema changes are applied with forward-only Flyway migrations.
