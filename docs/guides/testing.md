# Testing

> **Audience:** contributors writing or running tests.
> **Scope:** the backend and frontend test stacks, how to run them,
> how they are organised, and how to add a new test. The rules an agent would likely get wrong
> are in [`AGENTS.md`](../../AGENTS.md).

## At a glance

| | Backend | Frontend |
|---|---------|----------|
| Framework | JUnit 5 (Jupiter 6.1.0) | Vitest ^4.1.5 |
| Environment | H2 in MariaDB mode (`jdbc:h2:mem:testdb;MODE=MariaDB`), or a real PostgreSQL with `POSTGRES_TEST_URL` | jsdom |
| Run | `mvn test` (from `backend/`) | `npm run test:run` (from `frontend/`) |
| Watch | `mvn test` | `npm run test` |
| Coverage | JaCoCo (`target/site/jacoco/`), CI artifact + Pages | V8, in `coverage/` |
| CI | `maven.yml` (H2 suite, PostgreSQL job, SaaS job) | `frontend.yml` |

## Backend

### Stack

- **JUnit 5** (`junit-jupiter:6.1.0`) — JUnit Jupiter API + engine.
- **H2** (`MODE=MariaDB`, the default) — in-memory database set up by
  `TestDatabaseConfig` for every test run.
- **PostgreSQL** — with `POSTGRES_TEST_URL` set, `TestDatabaseConfig` points
  the **whole suite** at a real PostgreSQL instead (it drops and recreates the
  `public` schema, runs Flyway and applies `dummies-postgres.sql`, and empties
  the tables with `TRUNCATE ... RESTART IDENTITY CASCADE`). The CI job
  `postgres` does this on every push; `DatabaseInitializerTest` (H2 schema)
  is skipped there.
- **JaCoCo** — coverage, output in `target/site/jacoco/`.

### Layout

Tests mirror the main packages (`data/`, `db/`, `repository/`, `document/`,
`numbering/`, `pdf/`, `api/`, `api/controller/`, …). The ones worth knowing about:

| Test | What it protects |
|------|------------------|
| `MainAppDatabaseTest` | The real startup sequence on an H2 **file** DB (the desktop setup), run twice: schema creation, idempotent start, saving the company data, no demo data unless `LOAD_DEMO_DATA`, fail-fast on an unreachable DB. (The repair tests of pre-0.3.0 development databases went with their migrations.) |
| `ArchitectureTest` | ArchUnit: the core never depends on `de.billery.saas..` or Spring Security. Vacuous in the default build (there is no SaaS code), checked for real in the `-Psaas` build. |
| `AppProfilesTest` | `spring.profiles.active` is read as a comma-separated list, case-insensitively, before Spring starts. |
| `saas/db/ManagedDatabaseTest` (`src/saas-test`) | Billery on a managed PostgreSQL without superuser (#38): an admin with only `CREATEROLE` / `CREATEDB` creates the database and runs `deploy/saas/postgres/managed-roles.sql`; the owner without `BYPASSRLS` migrates the whole schema, reads every tenant the way `pg_dump` does (`row_security = off`), `prune_sign_in_log()` still reaches every tenant, the login passes `AppRoleGuard` and sees only its tenant. Its own database in the test cluster. |
| `saas/TenantIsolationTest` (`src/saas-test`) | Isolation inside the database as the application role, plain SQL: no superuser / `BYPASSRLS`; every table with a `tenant_id` has RLS enabled and a policy, and no table forces it (V10, #38); a tenant sees, changes and deletes only its own rows and cannot write or move rows to another tenant; an `INSERT` without the column belongs to the active tenant; no tenant means an error; a reference to another tenant's row fails; Flyway history and lookup tables are protected; a pooled connection never carries a tenant to the next borrower. |
| `saas/SaasApiTest` (`src/saas-test`) | The real application in the `saas` profile on a random port, connected as the application role, with tokens signed by `MockIdp` instances (own key, OIDC discovery): no/garbage/foreign-issuer/wrong-audience/expired token is 401; the first sign-in needs a verified e-mail; a user sees only the tenant it names and only if it is a member (403 otherwise, 400 without header for two tenants, header optional for one); a reader cannot write; a second provider reaches the same user; `/uploads` and the API docs are closed. |
| `saas/IdentityServiceTest` | Token to user: first and repeat sign-in, the provider switch by verified e-mail, unverified addresses never link, same subject at another issuer is another identity, eight parallel first sign-ins create one user, memberships and roles, members written only for the active tenant. |
| `saas/SaasIsolationTest` | **Tenant isolation over HTTP for every `/api` endpoint** (two tenants, each with owner data, customers, articles, services, equipment (with a service billed on a fully paid invoice, so usage and summary carry data), drafts, issued invoices with a payment, templates, a member and an invitation). A guard test lists the application's endpoints from Spring and fails for any that is not classified, so a new endpoint cannot go in without an isolation test. For each of ~55 endpoints Alice acts in her own tenant with the real ids of Bob's data and must get the answer she gets for ids that exist nowhere (no existence leak), nothing of Bob's data in the body (also inside a ZIP), Bob's data unchanged, and the same request must work for Bob himself (a well-formed attack); naming Bob's tenant in `X-Tenant-Id` is 403 everywhere; what a tenant creates stays in that tenant. Disabling RLS on a table makes it fail with the leaking endpoints named. `equipmentUsageAndRevenueOfAnotherTenantStayOutOfReach` checks the owner's usage line and revenue and that Alice gets neither. |
| `saas/SaasRoleMatrixTest` | **Roles inside one tenant for every `/api` endpoint**: one tenant with an owner, administrator, bookkeeper, tax adviser and reader, every endpoint called with each; the table (READ, FEEDBACK, GOBD_EXPORT, AUDIT_PACKAGE, WRITE, MANAGERS, OWNER_ONLY) says who may call it, an allowed role must not get 401/403, a denied one exactly 403. A guard fails for any endpoint that is in no group. |
| `saas/SaasFeedbackTest` | The running SaaS application with a local ntfy receiver. Checks explicit reply consent, account and company identity, reader access, suspended and closed companies, body limits, redirects and independent quota expiry. |
| `saas/IdpSwitchTest` | The identity provider switch of `docs/operations/saas-identity-provider.md` with real signed tokens: old only, both, new only; same user and membership; old tokens refused at the end; an unverified address does not link; a token for another application is refused. |
| `saas/UploadStorageTest` | Tenant-scoped uploads without a database, against the directory store and, with `S3_TEST_URL` (`http://<key>:<secret>@<host>:<port>/<bucket>`, CI: a SeaweedFS container in the `saas` job), an S3-compatible store: the secret is mandatory, a signature fits exactly one tenant and file, files are stored under the active tenant with a signed URL, the renderer's `read` returns only the active tenant's files (not another tenant's, not with a traversal, not without a tenant), the endpoint needs the matching signature; two instances with clients of their own serve each other's uploads; an unreadable store is an error, never "no such file"; `BILLERY_FILES_STORE` and an incomplete S3 configuration. `SaasApiTest` adds the HTTP side (with `S3_TEST_URL` the whole SaaS suite keeps its uploads in the bucket): upload per tenant, the unauthenticated fetch with the safety headers, tampered signature / swapped tenant / other name = 403, readers and non-members cannot upload, and a PDF shows the tenant's own logo but never another tenant's. |
| `saas/TenantPurgeTest` | `purge_tenant` removes a tenant with documents, periods, payments and a reversal completely, leaves another tenant untouched, refuses tenant 1, and the application role can neither run it nor delete a tenant. |
| `saas/SignInLogTest` | Sign-ins (`sign_in_log`): one row per provider session (`auth_time`, else `sid`, else the first request after an idle gap), user and company, with the source address and a 64-character hash, never a token; a user without a company leaves none; the application role may insert but not read, change, delete or truncate; `prune_sign_in_log()` removes only rows past 90 days and takes no period, and runs as an hourly scheduled task without a company; an account with sign-ins cannot be deleted. `TenantAuditTest` checks the export entries (request, then outcome; a refused export too), `GobdExportTest` the controller: request before the outcome, a failing request entry means no export |
| `saas/RoleTest` | HTTP methods and capability parity with `utils/roles.spec.ts` through `role-parity/capabilities.json`. |
| `RoleDecisionsTest`, `MayManageParityTest` | Central capability decisions and manageable roles. |
| `SaasBookkeeperTest`, `SaasBookkeeperWritesTest` | Successful document operations including multipart import, uploads and layouts. Shared template and profile protections. |
| `SaasReadOnlyRolesTest`, `SaasMemberRolesTest` | GoBD downloads, coded refusals, mail account fields, invitations, membership changes and leaving. |
| `SaasRoleMigrationTest`, `InvitationMailerTest` | Upgrade of memberships and open invitations, unchanged acceptance history, no audit entries, bilingual role labels. |
| `saas/SuiteRunsAsAppRoleTest` | The premise of the `-Psaas` suite: it connects as the application login role, no superuser, with tenant 1. |
| `saas/SaasSchemaTest` (`src/saas-test`) | The SaaS migrations run after the core ones with their own history table; a second run does nothing; new tenants continue the identity after tenant 1. Compiled only with `-Psaas`. |
| `PostgresStartupTest` | Startup twice plus issue, PDF and Storno against a real PostgreSQL. Resets the `public` schema first; skipped unless `POSTGRES_TEST_URL` is set (the `postgres` job in `maven.yml` sets it). |
| `SchemaMigratorTest` | Flyway on a real PostgreSQL: empty database gets `V1`, a second run does nothing, a database without Flyway history is baselined, four concurrent starts apply `V1` once, and the real `dummies.sql` loads once and reads like real data (unique names, umlauts, no placeholder texts, a history consistent with each document's status, dunning letters only on open overdue invoices). Skipped unless `POSTGRES_TEST_URL` is set. |
| `api/controller/DocumentLifecycleTest` | Numbering on issue (no gaps from deleted drafts, year of the invoice date), mandatory fields, server-side totals, rollback, status rules, locking of issued invoices, payments and reversals, Storno, frozen PDF snapshot, statistics, archive, PDF download, delete semantics, offer versions, Kleinunternehmer rule. |
| `service/DunningServiceTest`, `api/controller/DunningDocumentTest`, `api/controller/DunningMailTest` | Payment reminders and dunning letters (#70): what a dunning row holds (type 7, no number, frozen letter and snapshot, history on both documents), every refusal (not overdue, stage not higher, fee, deadline), that it cannot be changed in any way, never appears in a list, search or the statistics, the `dunningDue` filter, its PDF name, and mailing it with the stage's template. Test data from `DunningScenario`. |
| `service/DunningSettingsServiceTest`, `pdf/DunningRenderingTest`, `data/DunningSchemaTest` | The dunning defaults per stage; the dunning variables (JSON-escaped in blocks, the render copy with the invoice number); the seeded template's blocks identical in V5, both `scheme-h2.sql` and `DatabaseMigration`, the idempotent H2 step and the constraints. |
| `document/OfferStatusTransitionsTest` | The offer / cost calculation lifecycle: every pair of statuses against `src/test/resources/status-parity/transitions.json`, which `useDocumentType.spec.js` reads too, so backend rules and SPA buttons cannot drift apart. |
| `api/controller/CustomerPageTest` | `GET /api/customers/page`: every searched field case-insensitive, "first last", literal `%`/`_`, order by id vs. name, paging without overlap, the 400 limits. SPA side: `components/masterdata/CustomerPicker.spec.js` (search, keyboard, Enter does not submit, existing customer by id, stale results) and `views/CustomersView.spec.js`. |
| `api/controller/CustomerTypeTest` | Customers as person or company (#119): required fields per type (400 with `customer.nameRequired` / `companyRequired` / `typeInvalid`), switching back and forth, display name in the list order, the paged search, the global search and the document list, and the frozen buyer with its contact person. The e-invoice side (BT-44, BT-56) is in `ZugferdTest`; SPA side: `utils/customerName.spec.ts`. |
| `api/controller/InvoicePageTest` | `GET /api/invoices/page`: every filter of the document list (tab, archive, year, search with literal `%`/`_`, status incl. overdue / expired), paging without gaps or overlap, drafts first, page items equal to the single-document DTO, the 400 limits, and the dashboard's date range across the archive with `issued` / `paid` / `open`. The SPA side is `views/InvoicesView.spec.js` (requests, pager, debounce, stale responses, unknown filter keys from links) and `views/DashboardView.spec.js` (statistics and first five rows per card and period, no unpaged list). Statistics: `DocumentLifecycleTest` (counted documents, credit notes, gross, the 400 cases). |
| `api/controller/OfferStatusFlowTest` | `PATCH /status` for offers and cost calculations: the full flows, accepting from a draft, setting the current status again is a no-op, a refused change names both statuses and what is possible. |
| `api/controller/VatAndEInvoiceTest` | VAT per line (rounding per rate, payments, PDF lines and "USt." column), allowed rates, Kleinunternehmer / reverse charge / tax-exempt rules and notes, XRechnung (frozen parties, credit note, missing data). Its `generatedXRechnungsPassTheKositValidator` runs only with `XRECHNUNG_VALIDATOR_DIR` (the `xrechnung` job in `maven.yml` sets it). |
| `api/controller/ZugferdTest` | The PDF of an issued invoice is a ZUGFeRD invoice: for every tax case (19 %/7 % with a line note, reverse charge, tax-exempt, Kleinunternehmer, Stornorechnung) the attached `xrechnung.xml` equals the UBL XRechnung in 36 business terms (every term must occur in some case) and the page shows its number, buyer, net, gross, VAT amounts and line totals; the attachment is declared as PDF/A-3 associated file with the Factur-X XMP; the same XML on every download; no attachment without complete data, for drafts and offers (still PDF/A). With `XRECHNUNG_VALIDATOR_DIR` the XMLs go through KoSIT, with `PDFA_SAMPLES_DIR` the PDFs are written for veraPDF. |
| `AuditPackageTest`, `AuditPackageStreamingTest` | Nested GoBD ZIP, separate history, period, interrupted output, incremental PDF transfer and a concurrent payment invisible until the next snapshot. |
| `ProcedureDocumentationTest`, `DesktopProcedureExportTest`, `SaasAuditPackageTest` | Compare DOCX and ODT paragraphs, placeholders, settings and absence of credentials. Check desktop folder and token handling, tenant isolation and the roles in the SaaS build. |
| `api/controller/GobdExportTest` | GoBD export: period, contents, CSV escaping, CSV headers match `index.xml`, `index.xml` valid against the official GDPdU DTD (`src/test/resources/gdpdu/`, provenance in its `README.md`); limits (period, document count with and without files, output size and duration while streaming, one export per tenant and the instance-wide slots, the slot held until the export is closed and released after a failure) and their 413 / 429 mapping; streaming (the PDFs leave one by one instead of being collected) and a failure on the way leaving an archive without central directory that cannot be opened. |
| `tax/VatCalculatorTest` | Grouping, rounding once per group, sub-items, notes, treatments. |
| `api/controller/MasterDataControllersTest` | CRUD for customers, articles, services, owner, equipment; search. |
| `api/controller/EquipmentUsageTest` | Equipment amortisation: summary and usage list count only service lines on fully paid invoices, agree with each other and with the former per-service queries, real `paybackPercent` above 100 %, 404 for unknown equipment. |
| `data/DatabaseTransactionTest` | The application's transaction configuration: commit, rollback of every repository write, nesting, handled nested failures, plain JDBC inside a transaction, number reservations released on failure. |
| `repository/UserSettingsRepositoryTest` | Settings defaults and the `INSERT ... ON DUPLICATE KEY UPDATE` upsert. |
| `pdf/TemplateParityTest` | Renders every case of `src/test/resources/template-parity/cases.json` with the PDF renderer; `frontend/src/utils/template/templateParity.spec.js` renders the same cases with the editor preview. Both must show the same texts and styles. |
| `pdf/RestrictedUserAgentTest` | The PDF renderer only loads uploads (any host/port), its own classpath stylesheet and `data:` images — no network, `file:` or traversal URIs; template CSS cannot close `<style>`. |
| `api/controller/InvoiceTemplateControllerTest` | Per-document overrides (clone on save, cleanup) and `POST /api/templates/preview` (sample PDF, nothing stored, no CSS printed as text). |

Controller tests call the controller classes directly (no Spring
context, no HTTP) against H2. The object graph comes from `TestWiring`
(test sources), which constructs repositories, services and controllers
the way Spring injects them in production: repositories get a
`JdbcClient` on `Database.dataSource()`, transactional classes get
`TestWiring.transactions()` (same configuration as `DbConfig`). When a
constructor changes, only `TestWiring` has to follow.

Test data come from `TestFixtures` (test sources, #84), so a test names only what it is about:

- `TestFixtures.invoiceDto(customerId)` is a new document as the document form sends it (an
  invoice of today, due in 14 days, service date today, 19 %, no lines);
- `TestFixtures.invoiceDto(stored)` is a stored document sent back with changes;
- `TestFixtures.line(name, quantity, unitPrice)` is a free article line;
- each of these returns a builder: `.documentTypeId(2).items(List.of(...)).build()`;
- `TestFixtures.owner()` and `TestFixtures.customer()` are complete master data.

A new field of `InvoiceDto` / `InvoiceItemDto` then needs a default in `TestFixtures` instead of
an edit in every test. `TestFixturesTest` pins the defaults the other tests rely on.

### Conventions

- A test class that uses the database carries `@TestDatabase` (`db/TestDatabase`, a JUnit
  extension). It runs `setupH2Database()` before all tests, `clearData()` before each test
  (`@TestDatabase(clearBeforeEach = false)` when the tests share their rows) and
  `resetDatabaseConfig()` at the end. JUnit runs it before the class's own `@BeforeAll` /
  `@BeforeEach`, so fixtures inserted there land in the prepared database. Note that
  `clearData()` also empties `invoice_template`, so tests that render PDFs must create the
  templates they need.
- Build objects with `TestWiring` in `@BeforeAll` / `@BeforeEach` (after the extension set the
  database up): a `JdbcClient` captures the DataSource that is current when it is created.
- Cases that differ only in their data are one `@ParameterizedTest` (`@CsvSource`) or one
  `it.each` table, not copies.
- Amounts are `BigDecimal`: build them with `TestMoney.bd(...)` and compare
  with `TestMoney.assertAmount(...)` (numeric comparison). Never use
  `assertEquals` on two `BigDecimal`s, which also compares the scale
  (`19.0` ≠ `19.00`), or on a `double` and a `BigDecimal` (always fails).
- Rendering needs an owner row (there is no placeholder owner).
- Use `assertEquals(expected, actual)` with the **expected** value first.
- Do not start a Spring context in unit tests.
- **No fixed sleeps to wait for another thread** (#84): `TestThreads.awaitBlocked(thread)` returns
  once the thread waits, so "this still waits" is checked without a guess of how long it takes.
  Records that must come *after* a backup get an explicit timestamp instead of a `Thread.sleep`.
  The sleeps left in `GobdExportTest` test real time limits (transaction timeouts in whole
  seconds) and are the subject of those tests.

### Running

```bash
# from backend/
mvn test                                # all tests
mvn verify                              # CI equivalent: tests + JaCoCo + Spotless + PMD
mvn -Dtest=CustomerTest test             # single class
mvn -Dtest=CustomerTest#someMethod test  # single method

# the whole suite against a real PostgreSQL (throwaway container; the test
# database is wiped, never point this at data you want to keep)
docker run -d --rm --name rp-test-db -p 127.0.0.1:55432:5432 \
  -e POSTGRES_USER=rp -e POSTGRES_PASSWORD=rp -e POSTGRES_DB=rp postgres:17
POSTGRES_TEST_URL='jdbc:postgresql://127.0.0.1:55432/rp?user=rp&password=rp' mvn test

# the SaaS build: SaaS code, SaaS migrations, the Spring profile "saas" for the whole suite
# (switching between the default and the saas build needs `mvn clean` in between)
POSTGRES_TEST_URL='jdbc:postgresql://127.0.0.1:55432/rp?user=rp&password=rp' mvn clean -Psaas test
# SaaS sources are only formatted and checked by a -Psaas build
mvn -Psaas spotless:apply

# generated XRechnungs against the KoSIT validator (fetched from its official release, checksummed)
../scripts/fetch-kosit-validator.sh /tmp/kosit
XRECHNUNG_VALIDATOR_DIR=/tmp/kosit PDFA_SAMPLES_DIR=/tmp/pdfa \
  mvn test -Dtest='VatAndEInvoiceTest#generatedXRechnungsPassTheKositValidator,ZugferdTest'
# the PDFs ZugferdTest wrote, as PDF/A-3b (every line must start with PASS)
docker run --rm -v /tmp/pdfa:/data:ro verapdf/cli:v1.30.3 --flavour 3b --format text /data
```

JaCoCo coverage report: `backend/target/site/jacoco/index.html`.

## Frontend

### Stack

- **Vitest ^4.1.5** with the `jsdom` environment
  (`vitest.config.js`).
- **V8 coverage** via `@vitest/coverage-v8`.
- **`@vue/test-utils`** for component tests.

### Layout

```
frontend/src/
├── components/
│   ├── TemplateEditor.spec.js         # editor: state model, validation, preview, guard
│   ├── AccountMenu.spec.js            # tenant switcher, company creation, sign-out
│   ├── AccountSettings.spec.js        # SaaS account access, switching and creating companies
│   ├── NoTenantNotice.spec.js         # accept an invitation, create a company
│   ├── TeamSettings.spec.js           # members, invitations, role limits, closing
│   ├── AuditPackageExport.spec.ts     # period, office format, browser and desktop downloads
│   ├── GobdExportSettings.spec.js     # GoBD export: period, download, cut-off archive refused
│   ├── DocumentModal.spec.js
│   ├── DocumentViewModal.spec.js      # action bar per document type and status, lifecycle strip and its caption, "Mehr" menu, payment / duplicate form, history
│   ├── editor/                        # editor sub-components
│   │   ├── BlockConfigPanel.spec.js
│   │   ├── BlockLibrary.spec.js
│   │   ├── BlockOutline.spec.js
│   │   ├── DesignPanel.spec.js
│   │   └── VariableTextInput.spec.js  # chips, @-picker, serialisation
│   └── template/
│       └── TemplateStartModal.spec.js # start gallery + thumbnails
├── styles/
│   └── colorLiterals.spec.js          # design-system guard: no new colour literals in .vue files
├── services/
│   ├── authService.spec.js            # SaaS sign-in: redirect, callback, tenants, in-memory token, renewal
│   └── baseService.auth.spec.js       # the apiClient interceptors: headers, 401 renew + retry once, no loops
├── composables/                       # useHistory, useUnsavedChangesGuard, useDocumentType (+ offer status parity with the backend)
└── utils/                             # JavaScript and TypeScript utilities
    ├── blockModel.spec.js             # order, migration, layout rows
    ├── blockRegistry.spec.js          # schema completeness, render cases
    ├── blockValidation.spec.js
    ├── designActions.spec.js          # simple mode + presets
    ├── previewData.spec.js
    ├── scopeCss.spec.js
    ├── templateParity.spec.js         # shared parity cases with the Java renderer
    ├── variableText.spec.js
    └── …
```

All spec files use the `.spec.js` extension. The vitest glob
(`src/**/*.{test,spec}.{js,…}`) also matches `.test.js`, but no
`.test.js` files exist today.

### Conventions

- Spec files live **next to the source**: `Foo.vue` ⇒
  `Foo.spec.js`, `foo.js` ⇒ `foo.spec.js`.
- Use Vitest's `describe` / `it` (or `test`) blocks.
- For Vue components, mount with `@vue/test-utils`'s `mount` and
  assert on the rendered output (e.g. `wrapper.text()`,
  `wrapper.find(...)`).
- For pure utility modules, import the named export and call it
  directly, and start the file with
  `// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)`: such a spec
  runs without jsdom (the whole suite took about a sixth less time). A spec that mounts, or reads
  `document` / `window` / `localStorage`, keeps the default `jsdom`.
- Code that waits on timers (debounce, the keyboard-zoom reset) is tested with
  `vi.useFakeTimers()` and `vi.advanceTimersByTimeAsync(ms)`, never a real `setTimeout` in the
  test.
- The `v-html` Semgrep rule flags every new `v-html` binding; it may only
  show escaped block-renderer output or `scopeCss` CSS (see
  `docs/architecture/frontend.md`, "Sanitisation").

### Running

```bash
# from frontend/
npm run test:run                        # single run (CI equivalent)
npm run test                            # watch mode
npm run test:coverage                   # V8 coverage, output in coverage/
```

Coverage report: `frontend/coverage/index.html`.
The coverage badge is auto-generated on every deploy of `pages.yml`
and lives at `https://billery-app.github.io/billery/badges/frontend-coverage.svg`;
the repo no longer holds a generated SVG for it. See
`.github/workflows/pages.yml` for the deploy flow.

## Adding a new test

### Backend

1. Identify the layer:
   - **Data / entity** → `src/test/java/de/billery/data/`
   - **Repository** → `src/test/java/de/billery/repository/`
   - **Feature logic** → the test package of its feature, e.g. `src/test/java/de/billery/document/`
2. Create `XxxTest.java` next to the existing tests in that layer.
3. Annotate the class with `@TestDatabase` if the test touches the
   database, then get repositories / services from `TestWiring`.
4. Run with `mvn -Dtest=XxxTest test`.
5. Run `mvn spotless:apply` to format.

### Frontend

1. Identify the source file (`Foo.vue`, `foo.ts` or `foo.js`).
2. Keep the spec next to it, for example `Foo.spec.ts`.
3. Use `describe` / `it` and the appropriate testing utility
   (`@vue/test-utils` for components, direct calls for utilities).
4. Run with `npm run test:run` (single) or `npm run test`
   (watch).
5. Make sure the test surfaces a meaningful failure — if the
   source file has a bug, the test should fail.

## What is **not** covered today

- **E2E tests** cover the self-host product, not the SaaS build
  (`frontend/e2e/`, Playwright, CI job `e2e-smoke` in
  `.github/workflows/e2e.yml`, details in
  [`frontend/e2e/README.md`](../../frontend/e2e/README.md)): the packaged app
  (SPA inside the backend JAR, empty H2) with the main screens, the template
  editor's PDF preview, the document view and, in `flows.spec.js`, the core
  write flows through the forms (customer, invoice, issue, partial and full
  payment, send by mail through a Mailpit the workflow starts, cancel, GoBD
  export as a complete ZIP). The offer flow uses the global shortcut to open
  a customer and the search page to open an accepted offer, then converts it
  to an invoice draft. Every step fails on console
  errors, CSP violations and `/api` errors. Not covered in the browser: the
  SaaS build (sign-in, tenants, team) and the DOCX/ODT exchange.
- **DOCX / ODT** has unit tests in `template/export/TemplateExportTest` (the four default
  templates of the baseline migration in both formats: every text field comes back with the
  template data, placeholders and logo in the file, no marker left, an edit made in the file is
  imported, a file without the template data is no template), `TemplatePropertiesTest`,
  `api/controller/TemplateExportControllerTest` and `DocumentWordExportTest` (an issued invoice
  in both formats, refusals), `template/DocumentConversionServiceTest` (letters read into
  sections: Word heading styles and tables, an ODT with LibreOffice-style markup built in the
  test, change tracking, nesting depth, the empty document; the letters are written by
  `SectionFiles`), `api/controller/DocumentControllerTest`, `FileSecurityServiceTest` (archive
  limits), `DocumentImportXmlAttackTest` (XXE, external DTDs, parameter entities and billion
  laughs in every XML part: refused by the DOCTYPE check, and the libraries alone resolve nothing
  either; a local HTTP server counts any request) and, in the SPA,
  `utils/documents/documentExchange.spec.js`, `TemplateStartModal.spec.js`,
  `TemplatesView.spec.js` and `DocumentViewModal.spec.js`. How a file looks in a word processor
  is not tested automatically: the PR of the export compared LibreOffice renderings of the
  exports with the PDF by eye.
- **Text snippets** are covered by `TextSnippetControllerTest` (including issued snapshots),
  `CompanyImportTest`, the SaaS suites and the variable registry parity check.
  Playwright saves inserted document text in `smoke.spec.js` and checks the delivered
  message in `flows.spec.js` when Mailpit is configured.
- **Service packages** (#143) are covered by `ServicePackageControllerTest` (tree, current
  catalog values, paging and search, replacement on update, cascade when a catalog entry is
  deleted, refusals), `CompanyImportTest` (references to articles, services and parent lines
  are remapped), the SaaS suites, and in the SPA by `packageLines.spec.ts`, `packageForm.spec.ts`,
  `DocumentLineSources.spec.ts` and `ArticlesServicesView.spec.js`.
- **Mail** has unit tests in `mail/` (`SmtpMailProviderTest` against `FakeSmtpServer`, `MailAccountServiceTest`, `MailHostPolicyTest`, `CredentialCipherTest`, `MailSettingsTest`), `api/controller/DocumentMailTest` and `DunningMailTest` (sending a document, history, limits); the E2E smoke run sends a document through a Mailpit the workflow starts.
- **Desktop shell** (`app-desktop/src/lib.rs`) has no automated test; CI
  does not even compile it. Run `cargo check` in `app-desktop/` after
  changes.

## Implementation notes

Details moved here from `AGENTS.md`, which keeps only the rules an agent would otherwise get
wrong. Class and file names are current as of the move; the code is the reference.

- **Test DB:** `TestDatabaseConfig` sets up H2 in-memory with MariaDB compat mode (`jdbc:h2:mem:testdb;MODE=MariaDB`, test schema `src/test/resources/scheme-h2.sql`), or, when `POSTGRES_TEST_URL` is set, resets the `public` schema of that PostgreSQL, runs Flyway (`SchemaMigrator`) and applies `dummies-postgres.sql` (`clearData` then uses `TRUNCATE ... RESTART IDENTITY CASCADE`). Start a throwaway `postgres:17` for it; the database is wiped.

**File sizes (#84):** a source file has at most 300 counted lines (blank and comment lines do not count, so documentation never does): `frontend/src/fileSizes.spec.js` and `backend/.../FileSizeTest`, each with a baseline of the larger files that may only shrink (`fileSizes.baseline.json`, `src/test/resources/file-sizes.baseline`). A file that shrank must lower its entry (`UPDATE_FILE_SIZE_BASELINE=1` with the test rewrites it). Cut a large file along its responsibilities (composable, util, presentational subcomponent; mapper, sub-service, one renderer per block type), never into `FooPart1` / `FooHelper`; CSS moved out of a component stays scoped (`<style scoped src>`) and checked (`colorLiterals.spec.js` covers every stylesheet but `tokens.css`).
