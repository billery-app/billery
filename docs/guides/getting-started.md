# Getting Started

> **Audience:** new contributors. Assumes basic familiarity with
> Java 25, Spring Boot, and Vue 3.
> **Scope:** the fastest path from a fresh clone to a working
> dev environment. For day-to-day commands see
> [`AGENTS.md`](../../AGENTS.md). For testing see
> [`testing.md`](./testing.md).

## 1. Prerequisites

- **Java 25** (Temurin recommended). One version everywhere: the pom compiles
  with `<release>25</release>`, the CI workflows, the Docker image and the
  desktop runtime (`scripts/build-desktop.*`) use Temurin 25; the CI uses
  Node 24 like the Docker image. Build a desktop runtime with a JDK of at least
  25.0.5.1 (OpenJDK advisory of 2026-11-17, "Java4Shell"): `build-desktop.*`
  jlinks the JDK it runs on
- **Maven 3.9+**
- **Node.js** `^20.19.0 || >=22.12.0` (per `package.json:engines`)
- **Docker** with Compose v2 (for the full-stack dev DB and
  containerised builds)
- **Git**

The frontend has no native-build dependency. The backend has no
native-build dependency either; `java.awt.headless=true` is set
in the Docker entrypoint to suppress AWT display access.

## 2. Clone and inspect

```bash
git clone <repo-url> billery
cd billery
ls
```

The repo layout (top level):

| Path | What |
|------|------|
| `backend/` | Java 25 / Spring Boot backend |
| `frontend/` | Vue 3 / Vite frontend |
| `XRechnung/` | Notes on the XRechnung specification and the KoSIT validator; the validator itself is fetched by `scripts/fetch-kosit-validator.sh` (CI job `xrechnung`) |
| `docs/` | All developer documentation (architecture, guides, reference, operations) |
| `docker-compose.yml` | Full-stack Compose (PostgreSQL + backend, optional frontend) |
| [`../../AGENTS.md`](../../AGENTS.md) | AI agent guide (lives at the repo root for visibility to agents). |

## 3. Read the architecture overview

Before you touch code, read [`../architecture/overview.md`](../architecture/overview.md).
The full architecture series is 7 chapters; reading the first
three (`overview`, `backend`, `frontend`) takes about 20 minutes
and saves hours of "where does this live" questions later.

## 4. Start the database

For the **dev workflow** (recommended — full demo data 2023-2026):

```bash
cd backend
docker compose up -d postgres
```

This starts an empty development PostgreSQL on `localhost:5432` with the
credentials from `backend/docker-compose.yml` (`billery` / `billery123`); the backend creates
the schema with Flyway when it starts (step 5). To get the full 2023-2026
demo dataset (100 customers, 30 articles, 30 services, 15 equipment, 1 420 documents,
234 dunning letters, ~3 700 line items, ~4 000 history entries, ~400 payment rows), put this into `backend/.env`:

```env
LOAD_DEMO_DATA=true
```

The backend then loads `dummies.sql` on start, but only into a database
without customers, so your own data is never overwritten and the load runs
once per volume.

To re-seed from scratch, drop the volume and restart the backend:

```bash
cd backend
docker compose down -v
docker compose up -d postgres
```

For the **full-stack / production-like layout** (root compose, no
demo dummies — schema only):

```bash
# from the repo root
cp .env.example .env
# Set DB_PASSWORD to a new non-default secret in .env before starting:
docker compose up -d
```

This starts PostgreSQL and the backend; the backend migrates the empty
database with Flyway, so the customer table is empty. It never loads demo
data unless `LOAD_DEMO_DATA=true` is set. Use this for
behaviour tests where you want a clean DB. Before you can render a PDF,
enter your company details under Einstellungen → Firmendaten → Stammdaten & Logo. Otherwise the download
returns a message instead of a document.

## 5. Start the backend

```bash
cd backend
SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
```

The backend starts on `http://localhost:8080`. On first start it
runs Flyway (`SchemaMigrator`: creates the schema from
`db/migration/0.3/V1__baseline.sql` on an empty database and applies later
migrations); `DatabaseMigration.runMigrations` (idempotent steps for
H2 installs from v0.3.0 on, e.g. `owner.logo_url`) only runs on H2. Health check: `GET http://localhost:8080/api/health`.
Swagger UI: `http://localhost:8080/swagger-ui.html`.

## 6. Start the frontend

In a second terminal:

```bash
cd frontend
npm install
npm run dev
```

Vite serves the SPA on `http://localhost:5173`. The dev server
proxies nothing — the API base URL is configured by
`VITE_API_BASE_URL` (default `http://localhost:8080`).

## 7. Issue a test invoice

1. Open `http://localhost:5173`.
2. Enter your company details under **Settings → Company details → Company details & logo**.
3. **Customers** → add a test customer.
4. **Articles & Services** → add a test article or service.
5. **Templates** → review the default templates (the seed
   templates in `V1__baseline.sql` are loaded on first start).
6. **Invoices** → create an invoice, pick a customer, add line
   items, save.
7. Click **Export PDF** → `GET /api/invoices/{id}/pdf` returns the
   PDF generated by Flying Saucer from the block template.

## 8. Next steps

- [`../../AGENTS.md`](../../AGENTS.md) — the checks before a push and the
  architecture rules that are easy to get wrong; commands in detail in
  [`testing.md`](./testing.md).
- [`testing.md`](./testing.md) — how the test suites are organised
  and how to add a test.
- [`extending.md`](./extending.md) — recipes for adding a new
  block, variable, entity, API endpoint, or document type.
- [`../architecture/`](../architecture/) — the deep-dive.

If anything goes wrong, check
[`../operations/ops-gotchas.md`](../operations/ops-gotchas.md)
first.
