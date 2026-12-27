# Backend

> **Status:** chapter 2 of the `docs/architecture/` series.
> **Audience:** contributors and maintainers.
> **Scope:** Spring Boot application structure, package responsibilities, the custom JDBC
> repository pattern, the database lifecycle, configuration, and the two template
> systems that live in the same JVM.
> For the higher-level system view see [`overview.md`](./overview.md). For the
> data model see [`data-model.md`](./data-model.md).

## Module map

Source root: `backend/src/main/java/de/billery/`.

```
api/                   HTTP boundary (a layer)
  ApiExceptionHandler  refusals: ApiException → its 4xx, MissingConfigurationException → 409, …
  FailureExceptionHandler  DatabaseException / TransactionException → 503 (unreachable) or 500, StorageException → 502 / 503, the rest → 500 with a reference
  controller/          one controller per resource (+ DesktopController, desktop profile only)
  dto/                 wire-format objects; no entity leakage
  error/               ErrorCode, UserMessage, BadRequestException: the coded messages (#15)
repository/            one @Repository per table on JdbcClient, all extend BaseRepository (a layer)
data/                  plain entities (Invoice, Customer, Article, Service, Owner, …; no JPA)
db/                    database plumbing: Database (connection settings, pre-Spring DataSource),
                       DatabaseInitializer (scheme-h2.sql, demo data), SchemaMigrator (Flyway),
                       DatabaseMigration (H2 deltas after v0.3.0), NumberOrderBackfill,
                       DatabaseException, DatabaseUtils
config/                DbConfig (pool, JdbcClient, TransactionTemplate), AppConfig, AppProfiles,
                       CorsConfig, SpaWebConfig, WebConfig, SchedulingConfig
document/              documents: DocumentService (create, update), DocumentCopier, the lifecycle
                       (InvoiceLifecycleService: issue, payments, cancel), InvoiceIssueCheck,
                       DocumentPdfService, the type strategies and status rules, their exceptions
numbering/             document numbers: DocumentNumberService, NumberPattern, NumberSchemeService
recurring/             recurring invoices (#71)
catalog/               catalog-wide changes: CatalogPriceAdjustment (raise or lower prices by a percentage)
work/                  unbilled work and time tracking: UnbilledWork (offene Posten, timers)
einvoice/              XRechnung / ZUGFeRD XML (pure, no database access) and EInvoiceService
pdf/                   HTML → PDF (Flying Saucer)
template/              template exchange as DOCX / ODT (DocumentConversionService), default blocks
export/                the GoBD export (GobdExportService, GobdIndex) and the export runs shared with
                       the company export (ExportRuns, ZipExportRun, ExportSender, CuttableStream)
portability/           the company export and import (#17, #76)
mail/                  SMTP, the companies' mail accounts and templates, sending documents
tax/                   TaxTreatment, VatCalculator, VatBreakdown — the only VAT computation
statistics/            reporting aggregations
storage/               uploaded files (FileStorage, LocalFileStorage) and their checks
audit/                 AuditTrail, ActorNames (SaaS implementations in de.billery.saas)
tenant/                CurrentTenant, ManagerAccess (self-host is always tenant 1)
desktop/               the desktop app's backups, restore and folder exports (desktop profile)
about/, feedback/, preferences/, tour/, update/   small features with their controllers' logic
MainApp.java           entry point
```

Controllers, DTOs and repositories are layers; the business logic lives in feature packages
(`document`, `numbering`, `recurring`, `export`, `mail`, …). A new feature gets a package of its
own; it does not go into a catch-all (#84 dissolved the former `service` package).

## Application entry point

`MainApp.main` calls `MainApp.prepareDatabase()` **before** Spring starts:

1. **Bring the schema up to date.** On PostgreSQL, `SchemaMigrator` runs
   Flyway: an empty database gets `V1__baseline.sql` and every later
   `V<n>__*.sql`, a database that has tables but no Flyway history is
   baselined at version 1. The whole run holds a PostgreSQL advisory lock of
   `SchemaMigrator`'s own, so several instances starting at once migrate one
   after the other (Flyway's baseline step runs before its own lock and
   would race). On H2 the `customer` table is checked and, if
   missing, `scheme-h2.sql` runs. A failing *connection* is an error with its
   own message, not a reason to create the schema.
2. **Load demo data** only when `LOAD_DEMO_DATA=true`
   (`DatabaseInitializer.loadDemoData`), and only into a database without
   customers.
3. **Run the H2 migrations** via `DatabaseMigration.runMigrations()`: the
   changes after v0.3.0, the first release, for desktop installs (only H2;
   the first is `owner.logo_url`, #94; no installation existed before
   v0.3.0, so the steps for older development databases were removed). Every step checks whether it is still needed
   (see [`data-model.md`](./data-model.md)).

Any failure in these steps aborts the start with the cause in the log; the
API never comes up on a missing or half-migrated schema.
`MainAppDatabaseTest` runs this sequence twice against an H2 file database,
`PostgresStartupTest` against a real PostgreSQL.

After bootstrap, `SpringApplication.run` brings up the standard Spring Boot
context. There is no separate `ApplicationContext` configuration class —
controllers, services, and the `TemplateBlocksBackfill` are picked up
via `@SpringBootApplication`'s component scan from the
`de.billery` package and below.

`application.properties` (in `src/main/resources/`) is minimal:

```properties
spring.application.name=billery
server.port=8080
server.forward-headers-strategy=framework
cors.allowed-origins=${CORS_ALLOWED_ORIGINS:}
spring.servlet.multipart.max-file-size=2MB
spring.servlet.multipart.max-request-size=2MB
spring.main.web-application-type=servlet
```

`application-desktop.properties` exists alongside it for the Tauri
desktop mode. The web build uses the default profile.

## HTTP layer

### Controllers

`api/controller/` contains ten controllers, one per resource family. They are
all annotated `@RestController` and `@RequestMapping("/api/<resource>")`.
CORS is handled centrally by `CorsConfig`; controllers carry no
`@CrossOrigin`. Uncaught `DatabaseException` / `MissingConfigurationException`
are turned into JSON errors by `api/ApiExceptionHandler`.

| Controller | Path | Responsibility |
|------------|------|----------------|
| `ArticleController` | `/api/articles` | Article (product) catalog. |
| `CatalogPriceController` | `/api/catalog/price-adjustment` | Raises or lowers the prices of chosen articles and services by −50 to +100 % with a rounding (`CENT`, `TEN_CENTS`, `HALF_EURO`, `EURO`); `apply=false` answers the preview, `apply=true` stores all in one transaction (`catalog/CatalogPriceAdjustment`). 404 when an id is unknown, 400 for a percentage out of range. |
| `CatalogCompanionController` | `/api/catalog/companions?items=service:7,…` | The reminder of a forgotten line: for up to 20 catalog items, the items that are on at least half of the issued invoices with it, from three such invoices on (`ItemCompanionRepository`, invoice types 1/4/5, not drafts or cancelled ones), at most 3 per item. |
| `CustomerItemsController` | `/api/customers/{id}/items`, `/api/customers/{id}/last-prices` | The customer's price history: one page of the lines they were offered or billed (`q`, `page`, `size`; not drafts, cancelled documents or notes; newest first) and the newest price per catalog item (`items=service:7,…`, at most 200). |
| `CustomerDocumentsController` | `/api/customers/{id}/documents`, `/api/customers/{id}/summary` | The customer card (Prüfbericht F7): one page of a tab (`tab=invoices` issued, not cancelled invoices; `offers` / `calculations` still in play, status key `active`; `InvoiceListQuery.customerId`) and the figures summed on the server (`CustomerSummaryDto`: received, open, counts; the open amounts in batches of 500 documents). 404 for an unknown customer, 400 for an unknown tab or page. |
| `CustomerController` | `/api/customers` | Customer CRUD; `/page?page&size&q&sort` (`CustomerPageDto`) pages and searches in SQL (first/last name, "first last", street, city, postal code, phone, e-mail; `sort=id` for the list, `name` for the picker; size 1–200, page 0–10 000, else 400). The unpaged `GET` stays for API compatibility; the SPA does not use it. |
| `DocumentController` | `/api/documents` | Template exchange with word processors: `POST /import` (DOCX/ODT → sections, nothing stored), `POST /export` (sections → DOCX/ODT). |
| `FileUploadController` | `/api/upload` | Generic file upload (multipart, 2 MB cap). |
| `HealthController` | `/api/health` | Liveness probe. |
| `ExportController` | `/api/export` | `GET /procedure-documentation?format` requires manager access, `GET /audit-package?from&to&documents&format` the capability `EXPORT_AUDIT_PACKAGE` (OWNER, ADMIN, ACCOUNTANT). DOCX is the default, ODT is optional. |
| `ExportController` | `/api/export` | `GET /gobd?from&to&documents` — GoBD data export as ZIP, streamed into the response. |
| `InvoiceController` | `/api/invoices` | Document CRUD (drafts only for invoices), the paged and filtered document list `/page`, status changes, `/{id}/cancel`, `/{id}/history`, `/{id}/xrechnung` (+ `/check`), number preview, PDF download. The DTOs are built by `InvoiceDtoMapper` (`one`, `page`: one document, a page), the file names by `DocumentFileNames`. |
| `DunningController` | `/api/invoices/{id}/dunnings` | Payment reminders and dunning letters of an invoice (#70): list, create (WRITE; issued and frozen at once, never sent by itself). Through `DunningService`. |
| `DunningSettingsController` | `/api/settings/dunning` | Einstellungen → Dokumentvorlagen → Mahnungen (#70): GET the defaults per stage (fee, payment period, letter text; everyone reads them, the create dialog starts from them), PUT them (managers only). |
| `NumberSchemeController` | `/api/settings/number-schemes` | Einstellungen → Dokumentvorlagen → Nummernkreise (#82): GET prefix, structure, counter and next number per document type, PUT changes (managers only). `numbering/NumberSchemeService` refuses whatever could give a number twice; `NumberPattern` reads and formats the structures; `DocumentNumberService.reserve` hands numbers out (skipping a taken one) and records their order (`invoice.number_year` / `number_sequence`, `V6__number_order.sql`), which the lists sort by. |
| `PaymentController` | `/api/invoices/{id}/payments` | List, record, `/full` (the whole open amount, "Bezahlt", #72), `/{paymentId}/reverse`; all writes through `InvoiceLifecycleService`, which locks the invoice row. |
| `InvoiceTemplateController` | `/api/templates` | Template CRUD; the block JSON is stored in the `blocks` column. |
| `OwnerController` | `/api/owners` | Company / owner data (single record). |
| `SearchController` | `/api/search` | Global search across customers, invoices, articles, services and service packages. |
| `ServiceController` | `/api/services` | Service catalog. |
| `ServicePackageController` | `/api/service-packages` | Service packages (#143): `GET ?q&page&size` lists a page in name order with `hasNext` (search in name and description), every package with its lines and their current catalog values; `GET /{id}`; `POST`, `PUT /{id}` (replaces name, description and all lines) and `DELETE /{id}`. The controller checks the shape by hand (name ≤ 120, 1–100 lines, top-level lines are articles or services, sub-lines may also be notes, one level of sub-lines, quantity ≤ 4 decimals, own price ≤ 2 decimals or empty) and that every catalog entry exists (`request.packageCatalogMissing`). |
| `TextSnippetController` | `/api/snippets` | `GET ?location&page&size` lists a page with `hasNext`. Omit the location in settings or select `documentNotes`, `lineDescription`, `freeText` or `mail`. `POST` and `PUT /{id}` validate the name, text, usage flags and [variables](../reference/variables.md#text-snippets) before writing. `DELETE /{id}` removes the source. |
| `UnbilledItemController` | `/api/unbilled` | Unbilled work (offene Posten) and time tracking: `GET ?customerId&state=open\|running\|billed&page&size`, `POST`, `PUT /{id}`, `DELETE /{id}` (409 once billed), `POST /timer` (a catalog service or a free name), `POST /{id}/stop` (quarter hours, rounded up). Through `work/UnbilledWork`. |

`InvoiceController` is the largest by far because it owns the document-number
generation (`/next-number`), the
archive toggle (`?includeArchived=...`), and the conversion of `Invoice` →
`InvoiceDto`.

### DTOs

`api/dto/` is the wire format. There is one DTO per resource plus a few
supporting types:

- `ArticleDto`, `CustomerDto`, `InvoiceDto`, `InvoiceItemDto`, `OwnerDto`,
  `ServiceDto`, `InvoiceTemplateDto` — the per-resource shapes.
- `SearchResult` — a composite type with nested customer / invoice / article /
  service result lists.

DTOs are plain records / classes. Mapping between entity and DTO is
hand-written (no MapStruct, to keep the dependency surface small): small
controllers keep a private `convertToDto` (`ServiceController`,
`InvoiceTemplateController`); documents have their own `InvoiceDtoMapper`,
shared by the single-document and the list endpoints.

## Data access: `JdbcClient` repositories

The project does **not** use Spring Data, JPA or Hibernate. There is no
`EntityManager`, no `@Entity` annotations, no first-level cache. Every
repository writes its own SQL on Spring's `JdbcClient` (named parameters,
`RowMapper` constants).

### `DbConfig` and `Database` — DataSource and transactions

`config/DbConfig.java` defines the beans everything shares:

- a `HikariDataSource` (connection pool). The URL comes from `DB_URL` when
  set (used as-is), otherwise from `DB_HOST`/`DB_PORT`/`DB_NAME`; `DB_USER`
  and `DB_PASSWORD` are then set separately, so the password is never part
  of the logged URL. `Database` resolves these settings; `DbConfig` reads
  them from it.
- the `JdbcClient` the repositories get by constructor,
- a `DataSourceTransactionManager` (built by `DbConfig.newTransactionManager`,
  which the tests reuse) and the `TransactionTemplate` services use.

`db/Database.java` is what is left of the old connection factory: it holds
the connection settings and serves `getConnection()` to the code that runs
**before** Spring starts (`MainApp.prepareDatabase()` → `DatabaseInitializer`,
`DatabaseMigration`), on a `DriverManagerDataSource`. Once `DbConfig` has
built the pool it calls `Database.useDataSource(pool)`, so both paths use the
same database.

Multi-statement writes run in `transactions.execute(status -> ...)`. Every
`JdbcClient` call made inside joins the transaction; nested calls join the
outer one, and a nested failure that the caller handles does not mark the
outer transaction rollback-only. `@Transactional` is deliberately not used:
the unit tests run without a Spring context, where the annotation would do
nothing. Inside a transaction `Database.getConnection()` returns the bound
connection wrapped so that `close`, `commit`, `rollback` and
`setAutoCommit` are no-ops.

### `BaseRepository` — error handling and row helpers

`repository/BaseRepository.java` gives repositories:

- `run(operation, () -> ...)`: runs a `JdbcClient` call and turns Spring's
  `DataAccessException` into a logged, unchecked `DatabaseException`;
- `databaseError(operation, e)`: the same for plain-JDBC code;
- `generatedId(keyHolder)`: the generated primary key after an insert
  (PostgreSQL and H2 may return further generated columns, so the `id`
  column is preferred);
- `decimalOrZero(rs, column)`: a `DECIMAL` column as `BigDecimal`, SQL
  `NULL` as `0`.

The pattern in every repository is:

```java
public Customer findById(int id) {
  return run(
      "findById customer",
      () ->
          jdbc.sql("SELECT * FROM customer WHERE id = :id")
              .param("id", id)
              .query(CUSTOMER_MAPPER)
              .optional()
              .orElse(null));
}
```

`null` from a `findById` means "not found", never "failed".
`api/FailureExceptionHandler` maps `DatabaseException` and a failed commit
(`TransactionException`) to 503 when the database could not be reached, otherwise to 500;
`api/ApiExceptionHandler` maps `pdf/MissingConfigurationException` (no owner / no usable template)
to 409; all with the same JSON body (`api/error/ErrorBody`, rules in
[`error-responses.md`](../reference/error-responses.md)).

### Messages for the user: codes (#15)

Every message a user can see carries a code: `{"message": "...", "code": "...", "params": {...}}`.
`message` is the German text (older clients, logs, operators reading a body); the SPA shows
`errors.<code>` from its message files in the interface language, with `params` filled in.

- The codes and their German templates (`{name}` placeholders) are the enums
  `api/error/ErrorCode` (core) and `saas/api/SaasErrorCode` (SaaS). They are generated together with
  the `errors.*` entries of `de.json` / `en.json`; `frontend/src/locales/errorCodes.spec.ts` fails
  when a code is missing in a message file, the German text differs from the template, the English
  text has other placeholders, or a message file keeps a code the backend no longer has.
- An exception for the user implements `api/error/UserFacing` and takes a `UserMessage`
  (`ErrorCode.X.with("name", value, …)`); the user-facing exceptions have no String constructor, so a
  new message cannot skip its code. `ErrorBody.from(exception)` writes the body,
  `ErrorBody.write(response, status, message)` the answer of a servlet filter.
- A parameter can be a message itself (a reason inside a sentence, a status name) or a list; the
  SPA translates them on their own. Amounts and dates are formatted (German) before they become
  parameters; names that come from data (field names of the e-invoice check) stay as they are.
- A code never changes once released; a new message gets a new constant and both translations.

### Per-entity repositories

| Repository | Notable methods |
|------------|-----------------|
| `TextSnippetRepository` | Company snippets in name and id order. Filters by usage before paging, with one extra row to detect the next page. |
| `ArticleRepository` | CRUD + search; stores the internal `note` (never printed). |
| `CustomerRepository` | CRUD + search result mapping (`SearchCustomer`). |
| `DocumentNumberSeriesRepository` | `getNextNumber(typeId, year)` reserves a number with an atomic `UPDATE ... last_number + 1` and reads it back in one transaction (joining the caller's, so a failed save releases it); `getLastNumber` backs the preview at `/api/invoices/next-number`. |
| `InvoiceRepository` | The document itself: CRUD, `issue` (number + SENT, guarded by `WHERE status = DRAFT`), `updateStatus(id, status, paidDate)`, `findCreditNoteFor`, versions. |
| `ExportLockRepository` | The lock that lets one GoBD export per tenant run at a time (`tryLockForExport`, a PostgreSQL transaction-level advisory lock; always granted on H2). Out of `InvoiceRepository` (#84). |
| `InvoiceItemRepository` | The line items as a tree (`parent_item_id`): `findByInvoiceId`, `findGroupedByInvoiceIds` (one query per page), `save`, `deleteByInvoiceId`. Out of `InvoiceRepository` (#84). |
| `InvoiceListRepository` | The document list and search: `findPage` / `count` / `findYears` with `InvoiceListQuery`, `findCreditNoteIdsForInvoices`, `search`. Out of `InvoiceRepository` (#84). |
| `PaymentRepository` | Append-only: `save`, `findByInvoiceId`, `sumByInvoiceId`, `isReversed`. No update / delete on purpose. |
| `DocumentHistoryRepository` | `log(invoiceId, action, notes)`, `findByInvoiceId`; `deleteDraftHistory` only for drafts being deleted. |
| `InvoiceTemplateRepository` | CRUD + `findByDocumentTypeId` + `findDefault(...)`. |
| `OwnerRepository` | CRUD. Owner is logically a singleton but stored as a regular row. |
| `ServiceRepository` | CRUD + optional `article_id` FK lookup. |
| `ServicePackageRepository` | Packages and their lines: a page of packages, then all their lines in one query joined with `article` / `service` (current name, unit, price, VAT rate); create and update write the package and its lines in one `TransactionTemplate` (an update deletes and re-inserts the lines). |
| `EquipmentRepository` | CRUD for equipment whose cost is spread over services; `findUsageTotals()` (revenue and usage count of every piece of equipment in one grouped query, for `GET /api/equipment/summary`) and `findUsage(id)` (the lines behind it, one joined query). Both count only service lines on fully paid invoices (status 6). |
| `UserSettingsRepository` | `key/value` table for per-user settings (e.g. document number prefixes); `updateSetting` upserts with `INSERT ... ON DUPLICATE KEY UPDATE`. |

Two important rules:

- **Transactions are opened by the caller, not the repository** (the one
  exception is `DocumentNumberSeriesRepository.getNextNumber`, which joins an
  open transaction). Multi-statement writes (e.g. invoice + line items +
  number + snapshot in `DocumentService`) wrap their work in the injected
  `TransactionTemplate`.
- **Schema migrations are not generated from entities.** The schema lives in
  `V1__baseline.sql` / `scheme-h2.sql` and the migration deltas in
  `DatabaseMigration.java`. Don't expect a missing column to surface as a
  compile error.
- **Everything is constructor-injected.** Repositories, services, the PDF
  generator and `DocumentStrategyRegistry` are Spring beans; controllers and
  services receive them by constructor and never call `new` on them. Tests
  build the same graph by hand through `TestWiring`.

### Feature services

The business logic lives in the feature packages (`#84` dissolved the former `service/`):

| Service | Job |
|---------|-----|
| `template.DocumentConversionService` | DOCX/ODT ⇄ sections (heading + paragraphs), used by `DocumentController`. |
| `numbering.DocumentNumberService` | Hands out the next number of a type in its scheme (`NumberPattern`, #82), skipping a taken one, and records its order. |
| `document.DocumentService` | Create / update / clone. Invoice types start as drafts without a number. Only drafts allow updates in place. Other updates throw `DocumentStateException` (409), including for issued invoices and credit notes. `DocumentRevision` creates a new draft for [eligible quote edits](../reference/document-types.md#offer-and-cost-calculation-lifecycle). The copy itself is `DocumentCopier`, shared by "Duplizieren" (`cloneDocument`) and the drafts of recurring invoices (`copyForPeriod`). |
| `recurring.RecurringInvoiceService` | Recurring invoices (#71): plans, and the drafts due per plan under its row lock; run hourly by `RecurringInvoiceJob` (self-host, desktop; `SchedulingConfig`) or `SaasRecurringInvoiceJob`. See [`recurring-invoices.md`](./recurring-invoices.md). |
| `statistics.PostCalculationService` | Load linked documents, line trees and current purchase prices in batches. `JobComparison` computes [job costing](../reference/document-types.md#job-costing) for both views. |
| `document.BillingService` | Lock the accepted offer, calculate available work and remaining balances, create [billing stages](../reference/document-types.md#progress-billing). |
| `document.InvoiceLifecycleService` | Issue (incl. tax-treatment checks and freezing `party_snapshot`), record / reverse payments, cancel via credit note, delete drafts — see [data-model.md > Invoice lifecycle](./data-model.md#invoice-lifecycle-gobd). |
| `document.DocumentSnapshots` | Freezes the rendered HTML and the party data of an issued document (issue, cancel, dunning). |
| `document.DunningService` | Creates a payment reminder / dunning letter for an overdue invoice (#70): checks stage, fee, deadline, writes the type-7 row (`DunningRepository`), resolves and stores the letter text, freezes it, writes the history of both documents. |
| `document.DunningSettingsService` | The defaults per dunning stage in `user_settings` (`dunning_stage<N>_*`). |
| `document.DerivedDocuments` | Refuses creating by hand, editing and copying credit notes and dunnings (`DocumentService`, `DocumentCopier`). |
| `document.DocumentFileNames` | PDF and XRechnung file names of downloads and mail attachments; a dunning has no number of its own. |
| `einvoice.EInvoiceService` | XRechnung of an issued document from its frozen parties; lists missing master data. |
| `export.ProcedureDocumentation` | Builds the German working copy from selected settings and current number series. `OfficeParagraphs` writes it without template metadata. `PreparedExport.writePackage` writes the inner GoBD archive directly to the outer ZIP and repeats the history CSV from the same request-thread snapshot. The outer `ZipExportRun` enforces the limits and cuts off failed transfers. |
| `export.GobdExportService` | GoBD data export (§147 Abs. 6 AO): ZIP with CSV tables, GDPdU `index.xml` (`GobdIndex`), PDFs and XRechnungs. |
| `storage.FileSecurityService` | Path-traversal guard for file downloads. |
| `template.TemplateBlocksBackfill` | `@PostConstruct` — see below. |

### `TemplateBlocksBackfill`

`TemplateBlocksBackfill` runs after the Spring context starts (`@PostConstruct`, not in the
SaaS profile). Templates themselves come only from the SQL seeds (`V1__baseline.sql`,
`scheme-h2.sql`, both with block JSON) and from the editor. The service writes the default
layout (`getDefaultBlocksJson(documentTypeId)`) into every template whose `blocks` value is
`null`, empty, `[]` or `"null"` (rows stored by the former DOCX/ODT import, which stores
nothing today), because the PDF path refuses a template without blocks.

## Document strategy dispatch

The `document/` package implements a small **Strategy** registry for
status transitions per document type. There is no Spring DI magic — it's a
plain `HashMap<Integer, DocumentTypeStrategy>` populated in the constructor:

| Strategy | `documentTypeId` | What it covers |
|----------|------------------|----------------|
| `InvoiceStrategy` | 1 | Regular invoice. |
| `OfferStrategy` | 2 | Offer / quote. |
| `CostCalculationStrategy` | 3 | Cost calculation. |
| `PartedInvoiceStrategy` | 4 | Parted invoice (advance payments). |
| `FinalInvoiceStrategy` | 5 | Final invoice (closing a parted series). |
| `CreditNoteStrategy` | 6 | Stornorechnung; created issued, no transitions. |
| `DunningStrategy` | 7 | Zahlungserinnerung / Mahnung (#70); created issued, no transitions. |

`DocumentStrategyRegistry.getStrategy(id)` returns the strategy for the type
or falls back to the invoice strategy (id 1) for unknown types. Strategies
define which status changes a client may request (e.g. `DRAFT → SENT`,
`SENT → PAID`, `SENT → CANCELLED`); `InvoiceController.updateInvoiceStatus`
consults the strategy and, for invoice types, runs the matching
`InvoiceLifecycleService` step. Ids are named in `DocumentStatus` and
`DocumentType`.

`DocumentTypeStrategy` is the interface; `BaseDocumentTypeStrategy` carries
the common transition table logic.

## Database lifecycle

```mermaid
flowchart TB
    A[MainApp.main] --> B{PostgreSQL or H2?}
    B -- PostgreSQL --> C[SchemaMigrator<br/>Flyway db/migration]
    B -- "H2" --> R[PendingRestore.applyIfPending<br/>staged desktop restore]
    R -- "no customer table" --> C2[DatabaseInitializer.initialize<br/>scheme-h2.sql]
    R -- "schema exists" --> D{LOAD_DEMO_DATA=true?}
    C --> D
    C2 --> D
    D -- yes --> E[DatabaseInitializer.loadDemoData<br/>only into an empty DB]
    D -- no --> F[DatabaseMigration.runMigrations]
    E --> F
    F --> G[SpringApplication.run]
    G --> H[TemplateBlocksBackfill @PostConstruct<br/>back-fill empty blocks]
    C -. any failure .-> X[start aborted]
    C2 -. any failure .-> X
    F -. any failure .-> X
```

**PostgreSQL uses Flyway.** A schema change is a new file
`src/main/resources/db/migration/V<next>__short_description.sql`; an applied
migration is never edited (Flyway verifies its checksum on every start and
refuses to start otherwise). **H2 (desktop) keeps the hand-rolled
`DatabaseMigration`:** every migration runs on every start and must detect for
itself whether it is still needed. Follow these rules when adding an H2
migration:

1. Prefer `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`.
2. When you read metadata, mind the identifier case: H2 stores names in
   upper case. A lookup with the wrong case silently "misses", and the
   migration then fails on every start. (The removed steps had helpers for
   this, `table(...)` and `constraintExists(...)`; bring them back from git
   history when a step needs them.)
3. Installs exist from v0.3.0 on only: a step never has to handle an older
   schema.
4. Never iterate a `ResultSet` while executing statements on the same
   `Statement`; collect first, then execute.
5. New tables and columns also go into both `scheme-h2.sql` files so fresh
   H2 installs get them directly; the PostgreSQL side is the Flyway
   migration.

## Configuration

### `AppConfig` and `java-dotenv`

`config/AppConfig.java` reads settings from the process environment or, if
unset there, from an optional `.env` in the working directory
(`AppConfig.get(key)`). It defines one path:

| Constant | Default | Purpose |
|----------|---------|---------|
| `FILES_PATH` | `./uploads` | Upload directory, written by `FileUploadController` and served under `/uploads/**` by `WebConfig`. |

`LOAD_DEMO_DATA` is read through `AppConfig.get` as well. Database settings
are read by `Database` directly from the process environment.

### CORS, static resources, and SPA fallback

- `config/CorsConfig.java` registers the only CORS mapping, for `/api/**`,
  with origins from `cors.allowed-origins` (env: `CORS_ALLOWED_ORIGINS`,
  default empty = no CORS mapping, same origin only). Methods include
  `PATCH` (invoice status); no credentials. Controllers carry no
  `@CrossOrigin`.
- `server.forward-headers-strategy=framework` (`application.properties`)
  makes the app honour the reverse proxy's `X-Forwarded-*` headers.
  Without it a same-origin request behind a TLS-terminating proxy
  (`Origin: https://…`, seen as `http://…`) is answered 403 "Invalid CORS
  request", and `FileUploadController` returns `http://` logo URLs. Only
  safe when the backend is reachable through the proxy alone.
- `config/WebConfig.java` serves `/uploads/**` from `FILES_PATH`.
- `config/SpaWebConfig.java` makes the Spring app also serve the built
  frontend from `classpath:/static/`, with a `PathResourceResolver` that
  falls back to `index.html` for any path that is neither under `/api` nor
  under `/assets` and doesn't match a static file. `index.html` (and `/`,
  forwarded to it) is sent with `Cache-Control: no-cache`; the content-hashed
  files under `/assets` are cacheable for a year, and a missing one answers
  404 instead of HTML, so a browser holding an old start page after a
  deployment cannot run HTML as JavaScript (a white page). This is what lets the backend host the SPA when the
  frontend is built into `backend/src/main/resources/static/`.

This is the reason the project ships without a separate static host: the
Spring Boot fat JAR can serve the SPA directly. The Docker Compose setup
still runs them as separate services for development convenience (Vite
HMR), but in a single-binary deploy the backend can host everything.

### File uploads

`spring.servlet.multipart.max-file-size` and
`spring.servlet.multipart.max-request-size` are both 2 MB. The
`FileUploadController` (mapped to `/api/upload`) is the only consumer;
anything larger is rejected by the servlet container before it hits
application code. If you need bigger files, raise these in
`application.properties` and the corresponding limits in any reverse
proxy in front.

Files are stored and read through `storage.FileStorage` (`save`; `read`,
which returns the bytes of a stored file of the active tenant or `null`; and `delete`, which the
company import uses to remove its files after a failure):
`LocalFileStorage` (one flat directory, `FILES_PATH`) in self-host and desktop,
`saas.storage.TenantFileStorage` in the SaaS profile, which keeps the bytes in a
directory or an S3-compatible bucket (`BILLERY_FILES_STORE`). The PDF renderer
(`RestrictedUserAgent`, `HeaderBlocks.logoSizeStyle`) reads logos only through `read`.

## Logging

Application code uses `java.util.logging`
(`Logger.getLogger(ClassName.class.getName())`). Once the Spring context
starts, Spring Boot installs the `jul-to-slf4j` bridge, so these logs go
through Logback (`src/main/resources/logback.xml`: console plus
`logs/billery.log`). Log lines written by
`MainApp.prepareDatabase()`, before Spring starts, go to the JUL console
handler only. Do not log customer or owner personal data at `INFO`; the PDF
renderer logs at `FINE`.

## Conventions (backend-specific)

These are the conventions to follow when adding code. The high-level
tooling is enforced by Spotless + PMD (`mvn spotless:check`, `mvn pmd:check`)
— see `AGENTS.md` for the commands.

- **Google Java Format.** Indentation is 2 spaces, line length is 100
  characters. Don't fight the formatter.
- **Static fields named with `CONSTANT_CASE`.**
- **Never swallow a database error:** wrap `JdbcClient` calls in `run("op", ...)`; plain JDBC uses `throw databaseError("op", e)`.
- **Multi-statement writes go through the injected `TransactionTemplate`** (not `@Transactional`).
- **No per-row queries in list endpoints.** The document page and the customer card (`/api/customers/{id}/documents`) build their DTOs through `InvoiceDtoMapper.page`, which loads customers (`findByIds`), items (`InvoiceItemRepository.findGroupedByInvoiceIds`), payment sums (`sumsByInvoiceIds`), credit notes (`findCreditNoteIdsForInvoices`) and dunning stages (`DunningRepository.summariesFor`, #70) in one query each, restricted to the listed documents. The per-document variant took ~450 ms for the 1 420 demo documents, the batched one ~35 ms. `DocumentLifecycleTest.listEndpointsReturnTheSameDtosAsTheSingleDocumentEndpoint` keeps both paths identical.
- **The document list is paged on the server.** `GET /api/invoices/page?page&size&types&archived&includeArchived&year&from&to&q&status` (`InvoicePageDto`: `items`, `page`, `size`, `total`, `years`) filters and orders in SQL (`InvoiceListQuery`, `InvoiceListRepository.findPage` / `count` / `findYears`): tab types, active/archive, year of the document date, case-insensitive search in the number and the customer's "first last" (`%` / `_` literal), the status keys of the SPA's filter including the derived `overdue` and `expired` and the dashboard's `open` (sent or partly paid) / `issued` (sent, partly paid or paid); for the dashboard also an inclusive date range `from`/`to` and `includeArchived` (active and archived together). The order is drafts without number first, then number descending, then id descending, the same on H2 and PostgreSQL. `size` is 1–200 (default 50), `page` 0–10 000 (so the offset stays bounded and cannot overflow; a page past the end is empty), `year` 1–9999 (beyond it `LocalDate` would throw); anything outside, or an unknown status key, answers 400. The page's DTOs come from `InvoiceDtoMapper.page`, whose queries are restricted to the page's documents and customers (`findItemsGroupedByInvoiceIds`, `sumsByInvoiceIds`, `findCreditNoteIdsForInvoices`, `CustomerRepository.findByIds`), so the cost depends on the page size. `InvoicePageTest` checks every filter, paging without overlap and that page items equal the single-document DTO. The SPA no longer calls the unpaged `GET /api/invoices` and `/archived`; they remain for API compatibility. The dashboard uses this endpoint (first five rows) plus `GET /api/invoices/statistics`, whose `InvoiceStatisticsService` loads only the period's documents, credit notes, items and articles, one query each.
- **No `isLoggable` guards needed** (PMD's `GuardLogStatement` is disabled);
  use `LOGGER.fine(() -> ...)` for messages that are expensive to build.
- **DTOs are the wire format** for new endpoints. (`CustomerController` and
  `OwnerController` still return entities.)
- **`Invoice` has no positional constructors.** A new document starts from `new Invoice()` and
  named setters; a derived one (a render copy, the negated copy of a credit note, the update of a
  draft) from `Invoice.copy()`, which carries every field (`InvoiceTest.copyCarriesEveryField`
  fails when a new field is forgotten). The 23-argument constructor lost every field added after
  it, so the PDF of a credit note rendered with the default tax treatment: VAT and no § 13b note on
  the credit note of a reverse-charge invoice (fixed under #84; credit notes issued before keep
  their frozen snapshot).

- **Money:** `BigDecimal` only, never `double`. The server computes line
  totals (round(quantity) × round(unit price), half-up to cents,
  `InvoiceItem.lineTotal`); never trust a client-sent total.

## Implementation notes

- **Invoice construction (#84).** Keep named setters and `Invoice.copy()`. A clone in
  `DocumentCopier` starts with a fresh identity and copies selected fields. A draft update in
  `DocumentService` starts with a full copy so fields outside the edit survive. A builder would
  duplicate the setters without deciding which fields each operation inherits. Keep the current
  field types too. The construction paths share no additional invariant that would justify
  grouping fields into new value objects.
- **Invoice writes.** `InvoiceRepository` owns the SQL and execution. `InvoiceColumns.shared`
  binds the columns common to insert and update, including `template_id`. Only
  `InvoiceColumns.forInsert` adds the cancellation link, parent and billing snapshot.

Details moved here from `AGENTS.md`, which keeps only the rules an agent would otherwise get
wrong. Class and file names are current as of the move; the code is the reference.

- **No Bean Validation:** there is no `@Valid` and no validation starter; controllers check input
  by hand.

- **OpenAPI spec:** the `openapi` Maven profile starts the app (in-memory H2, port 18080, `-Dopenapi.port`
  moves it) with `spring-boot:start`, lets `springdoc-openapi-maven-plugin` fetch `/v3/api-docs`
  into `target/openapi.json`, then stops it. It needs `-Pdesktop` for H2, and a `mvn clean` after a
  `-Psaas` build (the SaaS JAR refuses to start without its profile).

- **JDBC repositories on `JdbcClient`** — no Spring Data, no JPA/Hibernate. The 18 repositories are `@Repository` beans that get Spring's `JdbcClient` by constructor and write their own SQL with named parameters and `RowMapper` constants; controllers and services get them by constructor injection (never `new`). `DbConfig` defines the pooled `HikariDataSource`, the `JdbcClient`, the transaction manager and the `TransactionTemplate`, and hands the pool to `Database.useDataSource(...)`. `Database` itself is only the connection-settings holder plus `getConnection()` for the pre-Spring bootstrap (`MainApp.prepareDatabase()`, `DatabaseInitializer`, `DatabaseMigration`), which runs on a `DriverManagerDataSource` before the pool exists.

- **Messages for the user have codes (#15).** Every user-facing backend message is `ErrorCode.X.with(...)` (core, `api/error/ErrorCode`) or `SaasErrorCode.X` (SaaS): German template with `{name}` placeholders, sent as `{message, code, params}` (`ErrorBody`); the SPA shows `errors.<code>` in the interface language (`services/platform/apiErrors.ts`). The user-facing exceptions (`BadRequestException`, `DocumentStateException`, `ApiError`, …) take only a `UserMessage`. **A new message needs a constant in the enum and `errors.<code>` in `de.json` (the template word for word) and `en.json`** — `locales/errorCodes.spec.ts` checks all three; a released code never changes. Details: `docs/architecture/backend.md > Messages for the user`.

- **Repositories never swallow SQL errors.** Every `JdbcClient` call runs inside `run("operation", () -> ...)` (`BaseRepository`), which turns Spring's `DataAccessException` into a logged, unchecked `DatabaseException` (plain JDBC code uses `throw databaseError("operation", e)`). `FailureExceptionHandler` maps it — and a failed commit (`TransactionException`) — to 503 `server.databaseUnavailable` when the database could not be reached, otherwise to 500 `database.failed` ([`error-responses.md`](../reference/error-responses.md)). Returning `null` means "not found", never "failed". Generated ids are read with `generatedId(keyHolder)` (PostgreSQL and H2 may return further generated columns, so the `id` column is preferred).

- **Transactions:** multi-statement writes run in `transactions.execute(status -> ...)` on the `TransactionTemplate` injected by constructor — **not** `@Transactional`, because the tests run without a Spring context and the annotation would silently do nothing there. Every `JdbcClient` call inside joins the transaction; nested calls join the outer one, and a nested failure the caller handles does not doom the outer transaction (`DbConfig.newTransactionManager`). `DocumentService.create/update/cloneDocument`, all `InvoiceLifecycleService` writes (issue, payments, cancel, draft delete), the template write endpoints and `DocumentNumberSeriesRepository.getNextNumber` use it; the reserved document number is rolled back with a failed save (no gaps). Inside a transaction `Database.getConnection()` returns the bound connection with `close`/`commit`/`rollback`/`setAutoCommit` disabled.

- **List endpoints load in batches.** `InvoiceDtoMapper.page` fetches customers, items, payment sums, credit notes and dunning stages with one query each for the listed documents; never add a per-document query to it (1 420 demo documents → thousands of round trips). Single-document endpoints use `InvoiceDtoMapper.one`; a test asserts both produce identical DTOs. **The document list (`InvoicesView`) is paged on the server:** `GET /api/invoices/page` filters and orders in SQL (`InvoiceListQuery`, which always leaves out dunning letters, type 7) and converts only the page (`InvoiceDtoMapper.page`, id-scoped batch queries). Its status filters mirror `useDocumentType.applyStatusFilter` / `isInvoiceOverdue` / `isDunningDue` / `isOfferExpired`; change both sides together. The view drops responses of superseded requests and debounces the search (300 ms). **The dashboard** loads `GET /api/invoices/statistics` (figures) and `GET /api/invoices/page` with `from`/`to`, `includeArchived=true` and the status keys `issued` / `paid` / `open` (first five rows); its card "unbezahlt" maps to `open` (sent or partly paid). `InvoiceStatisticsService` uses only period-scoped batch queries; keep it that way. There is no unpaged document or customer list endpoint; a new screen pages too. **The customer card** pages each tab and gets its figures summed on the server (`CustomerDocumentsController`, `useCustomerDocuments.ts`, Prüfbericht F7); the unpaged `/api/invoices/by-customer/{id}` it used to load was removed. **Customers likewise:** the customer list and the document form's `CustomerPicker` use `GET /api/customers/page` (server search, `sort=name` for the picker). `BaseRepository.containsPattern` builds the case-insensitive, `%`/`_`-literal LIKE pattern for both searches.

- **Startup fails fast.** `MainApp.prepareDatabase()` brings the schema up to date, loads demo data only with `LOAD_DEMO_DATA=true`, and runs the H2 migrations; any failure aborts the start. **PostgreSQL** is migrated by Flyway (`db/SchemaMigrator`, versioned files in `src/main/resources/db/migration/`, `V1__baseline.sql` creates the whole schema on an empty database; a database that has tables but no Flyway history is baselined at version 1; `SchemaMigrator` wraps the whole run in its own PostgreSQL advisory lock, because Flyway's baseline step runs before Flyway's lock and races when several instances start on an empty database; `SchemaMigratorTest` starts six instances fifteen times in a row). **H2** (desktop) gets `scheme-h2.sql` on an empty database and the idempotent `DatabaseMigration` deltas on every start (they run **only on H2**, inside the H2 branch of `prepareDatabase`; the first is `addOwnerLogo` (#94); no installation existed before v0.3.0, so the steps for older development databases were removed; identifiers in H2's metadata are upper case). `MainAppDatabaseTest` (H2 file DB), `PostgresStartupTest` and `SchemaMigratorTest` (real PostgreSQL, enabled by `POSTGRES_TEST_URL`) cover this.

- **Money:** amounts, quantities and rates are `BigDecimal` end to end (entities, DTOs, statistics, PDF, XRechnung, GoBD); no `double` arithmetic on money. `invoice.tax_rate` is stored as a fraction (`DECIMAL(5,4)`, 0.19) and exposed as a percentage (19.00) via `movePointRight(2)` / `movePointLeft(2)`. The server recomputes every line total as quantity × round(unit price), rounded half-up to cents (`InvoiceItem.lineTotal`); a client-sent `totalPrice` is ignored. The unit price is rounded to cents (`unit_price DECIMAL(10,2)`); the quantity is kept as entered, up to four decimals (`quantity DECIMAL(12,4)`, V10), and a fifth decimal, a negative or a too large quantity is refused with `request.quantityInvalid` instead of rounded away (`InvoiceItem.requireQuantity`, Prüfbericht F4). The editor computes the same cents in exact decimals (`utils/documents/money.ts`, no floating point); `money-parity/cases.json` is run by `MoneyParityTest` and `money.spec.js`. Tax and gross come from `VatCalculator` (per rate group, see **VAT per line**). PDF amounts are formatted with a fixed German locale (`1.234,56 €`), quantities without truncation (`1,5`).

- **Typed parameters:** PostgreSQL rejects `varchar` parameters for `DATE` columns, so repositories bind dates with `BaseRepository.dateOrNull(isoString)` (a `LocalDate`; entities and DTOs keep ISO strings) and never rely on the driver converting strings. Use `CAST(x AS VARCHAR(n))`, never `CAST(x AS CHAR)`, and `MERGE` (not `ON DUPLICATE KEY` / `ON CONFLICT`) for upserts that must run on H2 too.

- **`logback.xml`** lives at `src/main/resources/logback.xml` and controls backend logging. Edit it to change log levels, patterns, or file output.

- **`java-dotenv`** loads `.env` from the **JVM working directory** at startup (i.e. `backend/.env` when running from that directory; see `AppConfig`). Docker uses environment variables instead.

**Next:** [`frontend.md`](./frontend.md) — the Vue 3 app, the editor
subsystem, and the two variable registries.
