# Billery

[![Docs](https://billery-app.github.io/billery/badges/docs.svg)](https://billery-app.github.io/billery/doxygen) [![Backend](https://billery-app.github.io/billery/badges/backend-coverage.svg)](https://billery-app.github.io/billery/jacoco/) [![Frontend](https://billery-app.github.io/billery/badges/frontend-coverage.svg)](https://billery-app.github.io/billery/coverage/) [![Swagger UI](https://img.shields.io/badge/swagger-ui-blue)](https://billery-app.github.io/billery/swagger/)

Self-hosted invoicing application for German freelancers and small businesses. Manages customers, articles, services, and the issuing company, and produces invoices, offers and cost calculations from user-defined templates.

![image](docs/images/landingpage.png)

## Features

**Documents**
- Invoices, offers and cost calculations
- [Progress billing](docs/reference/document-types.md#progress-billing) from an accepted offer with percentage or fixed advances, separate invoices for completed work, and a final invoice that deducts paid advances
- [Job costing](docs/reference/document-types.md#job-costing) compares offers and cost calculations with invoiced work, including quantity changes and estimated margins on materials
- GoBD-oriented invoice flow: drafts get their number only when issued, issued invoices are frozen (no edit, no delete), corrections via Stornorechnung with its own number series
- Payment tracking with partial payments and reversals (status derived from payments), audit trail per document
- Payment reminders and dunning letters (Zahlungserinnerung, 1. and 2. Mahnung) from an overdue invoice: from your own template, with an optional fee, frozen when created, sent through your own mail account and recorded in the invoice's history; a list filter shows the invoices due for their next stage, nothing is sent automatically
- VAT rate per line (19 % / 7 %), totals per rate; tax treatments Kleinunternehmer (§ 19), reverse charge (§ 13b) and tax-exempt (§ 4) with the required invoice notes
- Status tracking (draft, sent, partially paid, paid, accepted, rejected, cancelled, overdue, converted) with per-type transition rules; offers carry a validity date and a filter for expired ones
- Document number series with your own scheme per type (prefix, year, month, counter width), previewed before saving
- Recurring invoices: a plan repeats an invoice monthly, quarterly or yearly as a draft; nothing is issued or sent by itself
- Convert an accepted offer into an invoice draft, or a cost calculation into an offer, in one step that keeps items, service period and tax treatment
- Quick line entry: quantity and price fields calculate (`3,5 × 4,2` on Enter), the last price billed to the customer is shown next to a catalog line, and lines of the customer's earlier documents can be taken over
- Reminder of forgotten lines: the editor suggests what at least half of your invoices with an item also bill ("usually billed too: on 4 of 6 invoices")

**Contacts and catalog**
- Customers as a person or a company (company name, contact person), with address fields
- Article and service catalog with net price, tax rate, and unit; raise or lower prices of chosen entries by a percentage with a preview and rounding
- Unbilled work (offene Posten) per customer: note work and material as it happens or time it with a timer (billed in quarter hours), then take it over into an invoice, where it counts as billed until that line or draft is removed
- Owner (issuing company) profile used in templates and exports

**Templates**
- Start gallery with style presets (Modern, Klassisch, Minimal, Leer)
- Simple mode for the whole document: logo, accent color, font, text size, arrangement, optional parts, margins
- Block editor (header, sender / recipient address, document data, line items, totals, payment, notes, footer) with outline, drag and drop, half-width blocks side by side, undo/redo
- Configuration panel per block; variables shown as labelled chips (inserted with `@` or a searchable picker) instead of `{{variable}}` syntax
- Live preview with sample data, the company data or the real document, plus an exact PDF preview from the server
- Validation before saving (required blocks, unknown variables)
- Multiple templates per document type; default templates seeded on first start

**Output**
- PDF export (HTML rendered to PDF/A-3b with embedded fonts)
- ZUGFeRD / Factur-X: the PDF of an issued invoice or Stornorechnung carries the XRechnung (CII syntax) as embedded `xrechnung.xml`; a test compares the XML with the page and with the UBL XRechnung
- XRechnung 3.0 e-invoice (UBL) for issued invoices and Stornorechnungen, built from the data frozen at issue and checked in CI against the official KoSIT validator
- Send documents to the customer by mail from the document view, through the company's own SMTP accounts (several, one default, passwords stored encrypted), with editable templates per document type; an invoice draft is issued on sending after a confirmation, and the dispatch is recorded in the document's history
- GoBD data export (§ 147 Abs. 6 AO): ZIP with CSV tables, GDPdU `index.xml`, PDFs and XRechnungs; process documentation in `docs/operations/verfahrensdokumentation.md`
- Templates and documents as DOCX or ODT that look like their PDF: export a template to edit its texts in Word or LibreOffice and import it again, or start a new template from an ordinary letter; a document's file is an editable copy, the PDF and XRechnung stay the record
- Company export and import: everything a company has, as one file (optionally encrypted), to move between the desktop app, a self-hosted server and the cloud
- File upload endpoint for logos and attachments

**Search and reporting**
- Global search across customers, invoices, articles, and services (Cmd+K / Ctrl+K)
- Invoice statistics (revenue, tax breakdown, status counts)

**Self-hosting and deployment**
- Web stack: Spring Boot 4.2 (Java 25) backend, Vue 3 (Vite) frontend
- PostgreSQL 17 in production, H2 for the self-contained desktop mode
- Docker Compose stack (root) and a database-only Compose file
- Short introductory tour (five stations, skippable, again under Einstellungen → App & Hilfe → Hilfe) and a public demo mode (`BILLERY_DEMO=true`, see `docs/operations/demo.md`)
- Optional Tauri 2 desktop shell (`app-desktop/`) that talks to the backend
- Desktop installers built with Tauri (`scripts/build-desktop.sh`), bundling the backend JAR, a jlink'd JRE and H2
- REST API with Swagger UI at `/swagger-ui.html` and OpenAPI JSON at `/v3/api-docs`

## Installation

Billery is published as a ready-made Docker image (`ghcr.io/billery-app/billery`, one tag per
[release](https://github.com/billery-app/billery/releases), plus `latest`). Nothing has to be
built: download the Compose file, set two secrets and start it.

**Requirements:** Docker Engine 28 or newer with Compose v2, about 1.5 GB of memory. Older
engines let hosts in the same local network reach ports published on `127.0.0.1`, and the app has
no login of its own.

```bash
mkdir billery && cd billery
curl -fsSLO https://raw.githubusercontent.com/billery-app/billery/main/deploy/selfhost/docker-compose.yml
curl -fsSL https://raw.githubusercontent.com/billery-app/billery/main/deploy/selfhost/.env.example -o .env

# in .env: the database password and the key for stored mail passwords
sed -i "s|^DB_PASSWORD=.*|DB_PASSWORD=$(openssl rand -base64 24)|" .env
sed -i "s|^BILLERY_SECRETS_KEY=.*|BILLERY_SECRETS_KEY=$(openssl rand -base64 32)|" .env
chmod 600 .env   # the secrets: readable for you only

docker compose up -d
```

- App (SPA + API on one origin): `http://localhost:8080`. On the first start a short tour shows
  the main steps; Einstellungen → App & Hilfe → Hilfe starts it again.
- Pin a version for a real install: `BILLERY_VERSION=0.3.0` in `.env`.
- **Update:** change `BILLERY_VERSION`, then `docker compose pull && docker compose up -d`. The
  backend migrates the database on start; back up first ([`backup-restore.md`](./docs/operations/backup-restore.md)).
  Einstellungen → App & Hilfe → Updates tells you when a new version exists (it asks GitHub at most every 12 hours;
  `BILLERY_UPDATE_CHECK=false` switches that off). The whole procedure: [`updating.md`](./docs/operations/updating.md).
- Only the image, without Compose: `docker pull ghcr.io/billery-app/billery:latest` (it needs a
  PostgreSQL 17 database, see [`deployment.md`](./docs/operations/deployment.md)).
- Keep `BILLERY_SECRETS_KEY` with your other secrets: a new key makes the stored mail passwords
  unreadable.
- A public demo instance: [`docs/operations/demo.md`](./docs/operations/demo.md).

**Building from source** (development, or a change of your own): in a clone of this repository,
`cp .env.example .env`, set `DB_PASSWORD`, then `docker compose up --build`. The root
`docker-compose.yml` builds the same image from the code.

### Running it safely

The stack brings up PostgreSQL and the backend image, which also serves the built frontend. Self-host mode has no login of its own: it is published on `127.0.0.1` only by default. API writes require a same-origin `Origin` or `Referer`; the backend also sets CSP, nosniff, frame-protection, and HTTPS-only HSTS headers. Behind a TLS proxy, forward the actual `X-Forwarded-Proto` / `-Host` values and keep the backend private. See [`docs/operations/deployment.md`](./docs/operations/deployment.md#behind-a-reverse-proxy) for the browser-auth and proxy requirements. Backend settings are read from environment variables (see `backend/env.example`).

## Local development

**Prerequisites**

- Java 25 (Temurin)
- Maven 3.9+
- Node.js 24 (as in CI; at least `22.12.0`, which Vitest needs)
- Docker with Compose v2

**1. Start the database**

```bash
cd backend
docker compose up -d postgres
```

The development-only PostgreSQL listens on `localhost:5432` (`billery` /
`billery123`).

**2. Start the backend** (terminal 1)

```bash
cd backend
SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
```

Backend runs at `http://localhost:8080`. On first start Flyway creates the schema from `db/migration/0.3/V1__baseline.sql` (the hand-rolled idempotent migrations only apply to the H2 desktop database). For demo data put `LOAD_DEMO_DATA=true` into `backend/.env`. Health: `GET /api/health`. Swagger UI: `http://localhost:8080/swagger-ui.html`.

**3. Start the frontend** (terminal 2)

```bash
cd frontend
npm install
npm run dev
```

Vite serves the SPA at `http://localhost:5173`. The API base URL defaults to `http://localhost:8080`; override with `VITE_API_BASE_URL`.

**4. Issue a test invoice**

Open `http://localhost:5173`, fill in the owner profile, add a customer and an article, then create an invoice and export it as PDF.

**Tests, format, and lint**

```bash
# Backend (from backend/)
mvn test                 # run unit tests
mvn spotless:apply       # auto-format (Google Java Format)
mvn spotless:check       # format check
mvn pmd:check            # static analysis
mvn verify               # everything CI runs: tests, coverage, Spotless, PMD

# Frontend (from frontend/)
npm run test:run         # single Vitest run
npm run test:coverage    # Vitest with V8 coverage
npm run test             # Vitest in watch mode
npm run lint             # ESLint
npm run typecheck        # type check (JavaScript with JSDoc, checked by TypeScript)
```

**Desktop shell (Tauri 2, optional)**: building the installers and developing the app is in
[`docs/guides/desktop.md`](docs/guides/desktop.md); installing it in
[`app-desktop/README.md`](app-desktop/README.md).

```bash
./scripts/build-desktop.sh   # installer for this system (Windows: scripts\build-desktop.ps1)
cd app-desktop && npx tauri dev
```

The Tauri window starts on a bundled loading page (`app-desktop/splash/`) and switches to the bundled backend (`http://127.0.0.1:8080`, bound to localhost only) once it answers; the SPA is served by the backend, not embedded in the shell. Release tags also build the installers (`.github/workflows/desktop-release.yml`).

## Documentation

The [user guide](https://billery.de/hilfe/) is sourced from [`user-docs/`](./user-docs/).
Update the relevant articles in the same PR as any user-facing change.

Developer and operator documentation lives in [`docs/`](./docs/):

- [`docs/README.md`](./docs/README.md) — index of the documentation tree
- [`docs/architecture/`](./docs/architecture/) — system architecture (overview, backend, frontend, data model, template system, document pipeline)
- [`docs/guides/`](./docs/guides/) — how-tos: setup, development, testing, conventions, extending
- [`docs/reference/`](./docs/reference/) — lookup: block types, document types, variables, env vars, package index
- [`docs/operations/`](./docs/operations/) — deployment, CI, runtime gotchas

## Security

Please report vulnerabilities privately, see [`SECURITY.md`](./SECURITY.md). Contributions: see
[`CONTRIBUTING.md`](./CONTRIBUTING.md).

## License

[AGPL-3.0](LICENSE)
