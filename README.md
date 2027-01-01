# CloudTrim

[Open the cost review](https://24bet10066.github.io/cloudtrim/) · [Browser checks](https://github.com/24bet10066/cloudtrim/actions/workflows/public.yml) · [ARM64 deployment tests](https://github.com/24bet10066/cloudtrim/actions/workflows/vm.yml)

An idle machine is easy to flag. Deciding whether to switch it off takes more context.
CloudTrim reads AWS or Azure inventory CSVs and shows which resources to investigate first.

**Try a cost review in one minute**

1. Choose **AWS · Startup**. The sample contains 12 resources. Four findings account for an estimated $372.65 a month.
2. Inspect **analytics-dev-large**. The rule estimates a 55% reduction on a $420 monthly development database. Check the workload and owner before resizing.
3. Mark it resolved. The remaining estimate falls to $141.65. Export the three open findings to hand off to the team.

The public page runs inside your browser. No cloud login, saved accounts or real infrastructure changes.
The $231 difference is a reviewed estimate. Check the next bill before reporting savings.
The Spring Boot deployment below adds authenticated workspaces, PostgreSQL history and optional AI explanations.

## Review a saved workspace

[CI](https://github.com/24bet10066/cloudtrim/actions/workflows/ci.yml) runs the packaged Spring app in Chrome with outside requests blocked. It creates a workspace, imports the AWS sample, resolves the $231 finding and signs in again. The open filter should show three results. The authenticated export includes the full history, including the resolved row.

The dashboard groups the open estimates by rule and environment. Marking an issue resolved records a decision. The legacy API fields `realizedSavingsUsd` and `realizedSavingsInr` total estimates from resolved records and do not measure billing changes.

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
`ReadOnlyCloudScanner` is the pluggable Strategy adapter seam for future read-only AWS/Azure SDK inventory integrations.

The project uses Spring Boot **4.2.0** and Spring AI **2.1.0**.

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

Open [http://localhost:8080](http://localhost:8080). Choose **Create workspace** to import your inventory, or **Try sample data** for a separate example workspace. The API rejects attempts to mix the two with HTTP 409. If a legacy workspace already contains both, export its findings and import the original inventory into a fresh workspace. Existing records are preserved.

Local Compose uses a development-only JWT secret. For a persistent installation use the VM configuration below.

Useful endpoints:

- `GET /api/health`
- `GET /actuator/health`
- `GET /api/dashboard`
- `GET /api/findings`
- `POST /api/scan/demo` (ADMIN)
- `POST /api/scans/import-csv` (ADMIN, multipart field `file`)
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

### Single VM with HTTPS

Use a dedicated checkout on a Linux VM with Docker Compose v2, Bash, OpenSSL, Python 3 and curl. Point a DNS hostname at the VM. Publish TCP 80 and 443 for Caddy and restrict SSH to trusted operators. Leave the app and database ports private.

```bash
bash scripts/start-vm.sh cloudtrim.example.org
```

Replace the example hostname with your own. On first launch the script generates a private `.env` and retains it for restarts. Protect this file with the backups. The script checks HTTPS and database availability at `/actuator/health`. The separate `/api/health` endpoint only checks the process.

Before updating, record the running Git revision and take a PostgreSQL backup outside the checkout.

```bash
umask 077
backup="$HOME/cloudtrim-$(date -u +%Y%m%dT%H%M%SZ).dump"
docker compose -f compose.vm.yml exec -T postgres pg_dump -U cloudtrim -Fc cloudtrim > "$backup"
```

Keep an encrypted copy off the VM. Test restoration in an isolated database before a release. To roll back a compatible schema, check out the recorded revision and rerun the startup script with the same hostname and environment. If migrations are incompatible, first restore the backup in a separate database and validate it. Keep the original volume intact.

For a release check, use an external browser to create a workspace, import a sanitized CSV, check the totals, resolve a finding, sign back in and export it. Confirm a second workspace sees none of those findings. The [ARM64 workflow](.github/workflows/vm.yml) exercises this API path with test fixtures and a disposable database. Its outage and cleanup steps are for CI only.

### Scheduled checks

| When | What runs | What to check |
| --- | --- | --- |
| Daily at 02:00 UTC (07:30 IST) | Spring re-evaluates each workspace's stored inventory while the server is running. | Look for the scan count, failures, new findings and duration in the application log. |
| Daily at 07:53 IST | GitHub Actions opens the public page at mobile width, checks the Azure sample, imports the AWS fixture, resolves a finding and reads the export. | See the browser run for load time and the failed step, if any. |
| Monday at 06:47 IST | A temporary ARM64 stack verifies TLS, PostgreSQL recovery, restarts and scheduled scans. | The test uses a five-second cron only in CI. It removes the stack afterwards. |

Set `SCAN_CRON` (six Spring fields) and `SCAN_ZONE` in the VM's `.env` to change the scan window. Use `SCAN_CRON=-` to disable it.
Each workspace has its own transaction. The scanner shares the import lock, continues after a workspace fails and leaves reviewed findings closed until a new observation arrives. It does not fetch new provider data or replay a missed cron run after downtime.

After verifying a live VM, set the GitHub Actions repository variable `CLOUDTRIM_PUBLIC_URL` to its public HTTPS origin. The browser job will then also require `/actuator/health` to return HTTP 200 and `UP`. An unset variable skips that check. Scheduled runs can be delayed. They do not keep a sleeping service warm.

### Environment variables

The `prod` profile reads configuration from environment variables:

| Variable | Required | Purpose |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` | Yes | JDBC URL for PostgreSQL; use `?sslmode=require` for Neon |
| `SPRING_DATASOURCE_USERNAME` | Yes | Database user |
| `SPRING_DATASOURCE_PASSWORD` | Yes | Database password |
| `JWT_SECRET` | Yes | Signing key of at least 256 bits; keep it secret and rotate deliberately |
| `PORT` | No | HTTP port (default `8080`) |
| `JWT_EXPIRATION_MINUTES` | No | Access-token lifetime in minutes (default `60`) |
| `USD_INR` | No | Deterministic display conversion rate (default `83.00`) |
| `OPENAI_API_KEY` | No | Enables live Spring AI; leave unset for the deterministic advisor |
| `OPENAI_BASE_URL` | No | OpenAI-compatible API base URL |
| `OPENAI_MODEL` | No | Chat model name (default `gpt-4o-mini`) |

The environment template is [.env.example](./.env.example). `CORS_ALLOWED_ORIGINS` is not needed for the same-origin dashboard.

### Live CSV inventory import

Sign in as an `ADMIN`, choose **Import Cloud CSV**, and select an AWS or Azure inventory export. The upload is validated,
scoped to the authenticated tenant, upserted into its provider-specific CSV import account, evaluated by the same four
deterministic waste rules, and recorded in that day's savings snapshot. The dashboard refreshes its costs and findings immediately.
Request a briefing when needed. Importing a file never triggers an AI call. A CSV must contain one provider and these headers:

```text
provider,resource_type,external_id,name,region,environment,status,monthly_cost_usd
```

Accepted resource types are `VM`, `STORAGE_VOLUME`, `PUBLIC_IP`, and `DATABASE`. Optional metadata columns are
`average_cpu_percent`, `running_days`, `size_gb`, `tier`, `running24x7`, and `attachment_status`.
Sample files: [AWS startup export](./samples/aws-startup-export.csv) and [Azure non-production export](./samples/azure-nonprod-export.csv).
Remediation commands are suggestions only and are never run by CloudTrim; review them before execution.

### Dashboard assets

The app serves its own stylesheet and renders the cost breakdowns as labelled bars. There are no runtime CDN dependencies. After changing utility classes in the dashboard, regenerate the checked-in stylesheet from the repository root.

```bash
npx --yes tailwindcss@3.4.19 -i scripts/dashboard.css --content src/main/resources/static/index.html --minify -o src/main/resources/static/dashboard.css
```

### Container configuration

For local Docker Compose, copy `.env.example` to `.env` and set your values. Example production container invocation:

```bash
export JWT_SECRET='replace-with-a-random-secret-at-least-32-bytes-long'
docker run --rm -p 8080:8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e SPRING_DATASOURCE_URL='jdbc:postgresql://db-host/cloudtrim?sslmode=require' \
  -e SPRING_DATASOURCE_USERNAME -e SPRING_DATASOURCE_PASSWORD -e JWT_SECRET \
  -e PORT=8080 \
  cloudtrim:local
```

The runtime image uses Java 21, runs as a non-root user, and includes a health check. Database schema changes are applied with forward-only Flyway migrations.
