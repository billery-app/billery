# AGENTS.md

Only what an agent would likely get wrong; everything else is in [`docs/`](./docs/README.md)
(each topic ends with **Implementation notes**), the code, Doxygen (`Doxyfile`) and SpringDoc
(`/swagger-ui.html`). Read the topic doc before changing a subsystem. Commands:
[`testing.md`](./docs/guides/testing.md), [`getting-started.md`](./docs/guides/getting-started.md),
[`desktop.md`](./docs/guides/desktop.md); CI: [`ci.md`](./docs/operations/ci.md); environment
variables: [`env-vars.md`](./docs/reference/env-vars.md).

Layout: `backend/` (Java 25 / Spring Boot; self-host, desktop, and with `-Psaas` SaaS),
`frontend/` (Vue 3 SPA, served by the backend), `app-desktop/` (Tauri 2 shell), `deploy/`
(compose kits). Commands run inside the subdirectory.

## Billery development in T3

- For an explicit implementation, bug fix or maintenance request, including “Bearbeite #152”,
  start the local `billery-issue` workflow before editing. Use `billery-tdd start 152` for that
  example or `billery-tdd start --kind bug --request "…"` (`--kind feature` with the feature
  form's sections) for a task without an issue. Pass any extra user constraints
  with `--request`. Never choose an issue yourself. Questions, analysis and read-only reviews
  stay read-only. Workers already inside this workflow perform only their assigned phase.
- Use bug for incorrect behaviour and feature for new or changed behaviour. All engineering
  work that preserves observable product behaviour belongs under maintenance, including
  refactors, typing, tests and tooling. There is no separate refactor kind.
  The complete [Maintenance form](./.github/ISSUE_TEMPLATE/maintenance.yml) identifies the kind
  without a label. For `billery-tdd start --kind maintenance --request "…"`, fill in the same
  headings in order: Technical goal, Technical scope, Behaviour to preserve, Technical verification.
  Intake rejects incomplete or conflicting specifications. Local support requires a separate
  installation from the versioned source in `agent-playbook`.
- An idea issue is exploration: help turn it into a feature issue, do not implement it. If the
  intake refuses a specification or classification, report it; never restate the issue through
  `--request` and never call a feature a bug.
- Follow the run through both reviews and the final checks. If unavailable or blocked, report
  the blocker. Never implement around a failed gate. Keep the approved worktree intact.
  Follow [the publication procedure](./docs/operations/ci.md#test-first) for an authorized push.
  Never set the status by hand. Leave the merge decision to the user.

## Checks before a push

```bash
cd backend && mvn spotless:apply && mvn verify          # tests, Spotless, PMD (CI fails on either)
POSTGRES_TEST_URL=… mvn clean -Psaas verify              # SaaS build; `mvn clean` when switching builds
cd frontend && npm run lint && npm run typecheck && npm run test:run
```

- SaaS sources are formatted and checked only by a `-Psaas` build (`mvn -Psaas spotless:apply`).
- The Maven SBOM plugin only runs online: no `-o` when the licence list matters.
- `app-desktop/src/lib.rs` changes need `cargo check`; `app.jar` and `resources/runtime/` are never
  committed.

## Rules that are easy to get wrong

**Checks**
- **File sizes (#84):** at most 300 counted lines per source file; the baselines
  (`frontend/src/fileSizes.baseline.json`, `backend/src/test/resources/file-sizes.baseline`) may
  only go down (`UPDATE_FILE_SIZE_BASELINE=1` lowers them). Cut along responsibilities, never into
  `FooPart1` / `FooHelper`.
- **TypeScript (#39):** new frontend modules are `.ts`, imported with the extension, and fully
  strict (`tsconfig.strict.json`); a new component uses `<script setup lang="ts">`; JSDoc types
  are checked in JS / Vue. A lint suppression carries its reason (`-- …`).
- **A backend DTO change needs a regenerated `frontend/src/api/schema.d.ts` in the same PR**
  (`mvn -Pdesktop,openapi verify -DskipTests` after a `mvn clean`, then `npm run api:types`); CI
  fails on a difference.
- **No colour literals** outside `frontend/src/styles/tokens.css`; shared classes live in
  `styles/components.css` (`colorLiterals.spec.js`).
- **Texts:** every UI text in `src/locales/de.json` **and** `en.json`, never in markup. Every
  user-facing backend message is an `ErrorCode` / `SaasErrorCode` with `errors.<code>` in both
  files (the German text word for word); a released code never changes. Notices via `showToast`,
  questions via `askConfirm`, numbers and dates via `utils/format.ts`.

**Backend**
- JDBC repositories on `JdbcClient` (no JPA, no Spring Data); every call inside `run(...)`;
  `null` means not found, never failed.
- Multi-statement writes use the injected `TransactionTemplate`, **not** `@Transactional` (tests
  run without a Spring context). Test classes on the database carry `@TestDatabase`; tests build objects through `TestWiring` and test data through
  `TestFixtures` (builders with defaults; never a new 25-argument `InvoiceDto` call).
- No Bean Validation: controllers check input by hand.
- **Error answers:** every 4xx/5xx carries a coded `ErrorBody`; controllers throw
  (`ApiException.notFound/badRequest/forbidden`, domain exceptions), never `.build()` an empty
  error. The status says whose problem it is: 500 only for a fault of Billery itself, 502 when a
  service behind it refused, 503 (+ `Retry-After`) when it or the database cannot be reached. Every
  5xx code is in [`error-responses.md`](./docs/reference/error-responses.md); `ErrorResponseRulesTest`
  fails on a new site.
- Money is `BigDecimal` end to end; tax only from `tax/VatCalculator`; compare amounts with
  `TestMoney.assertAmount`, never `BigDecimal.equals`.
- List endpoints load in batches and page on the server; never add a per-document query or an
  unpaged list endpoint.
- Numbering takes `UserSettingsRepository.lockNumbering`, lifecycle writes lock the invoice row
  (`InvoiceLifecycleService.require`); keep both in any new path.
- Dates bind as `LocalDate` (`dateOrNull`); upserts that must run on H2 use `MERGE`.

**Schema**
- PostgreSQL: a new Flyway migration `V<n>__….sql` in the folder of the coming release
  (`db/migration/<release>/`, e.g. `0.6/`; numbering runs on across folders); an applied migration is
  never edited, not even a comment (`AppliedMigrationsTest`). SaaS migrations (`db/migration-saas`)
  number separately, in the same folders.
- H2 (desktop): both `scheme-h2.sql` files **and** an idempotent step in `DatabaseMigration`
  (compatibility from v0.3.0 on only). A new document type needs both H2 files and a migration.
- A new tenant table needs `tenant_id`, composite foreign keys and row-level security without
  `FORCE` ([`multi-tenancy.md`](./docs/architecture/multi-tenancy.md)); repositories never
  mention `tenant_id`.
- A new table of the company goes into `CompanyFormat.TABLES` (the company export, #17 / #76,
  [`company-export.md`](./docs/reference/company-export.md)); `CompanyExportTest` fails otherwise.
- `LOAD_DEMO_DATA=true` only for development: `dummies.sql` also seeds number counters.

**Documents and templates (GoBD)**
- Invoices are drafts without number until issued; issued invoices and credit notes are
  immutable (409), payments append-only, the PDF comes from the snapshot. Never reintroduce
  client-supplied `paidDate` / `invoiceNumber` / status on `PUT`.
- A dunning (type 7, #70) is an `invoice` row **without number** written only by `DunningRepository`:
  lists exclude it (`InvoiceListQuery`), file names come from `DocumentFileNames`, immutability is
  `DocumentType.isFrozenOnceIssued` ([`document-types.md`](./docs/reference/document-types.md#dunning-letters)).
- The offer status table exists three times (`OfferStrategy.TRANSITIONS`,
  `utils/documents/documentStatus.ts`, `status-parity/transitions.json`): change all together.
- Render path: no hardcoded fallbacks, no sample data, only user-configured data; a missing
  template is an exception. Variables are German (`{{rechnungsnummer}}`,
  [`variables.md`](./docs/reference/variables.md)).
- A block change goes into `blockRegistry.ts` (`defaultConfig` **and** `settings`), the JS and
  the Java renderer, plus a parity case (`template-parity/cases.json`).
- XRechnung / ZUGFeRD: a new field goes into both generators and `ZugferdTest.FIELDS`; keep the
  KoSIT test green.
- The GoBD export streams on the request thread from one snapshot; never collect it in memory.

**SaaS** ([`multi-tenancy.md`](./docs/architecture/multi-tenancy.md))
- The core never imports `de.billery.saas` or Spring Security (`ArchitectureTest`).
- **A new endpoint needs an entry in `SaasIsolationTest` and `SaasRoleMatrixTest`**, and an open
  one also in `SaasSecurityConfig`. Never `FORCE ROW LEVEL SECURITY`.
- A change to what is stored, logged, exported or deleted about people goes into
  `docs/operations/saas-data-lifecycle.md` and `saas-incident-response.md`.

**Desktop and frontend**
- The desktop backend binds `127.0.0.1:8080` (fixed: stored logo URLs contain it); the window may
  call only the functions in `capabilities/app-pages.json`, through `services/platform/desktopApp.ts`.
  Never lose the updater key (`TAURI_SIGNING_PRIVATE_KEY`).
- Vue Router 5 is intentional; the router is created after `initAuth()`; the SaaS access token
  lives in memory only.
- Keep `data-tour` attributes when a view changes (`e2e/tour.spec.js`); a new settings area goes
  into `utils/settingsAreas.js`; a new screen gets a step in `e2e/smoke.spec.js`.
- A new environment variable goes into `docs/reference/env-vars.md`, both `.env.example` files
  and both self-host compose files.

## Pull requests and CI

- **Actions minutes are limited** ([CI budget](./docs/operations/ci.md#ci-budget)): few, large
  pull requests; run the checks locally first; one push per review round; no blind re-runs (read
  the log; re-run one job once, only for an outside cause); every job has `timeout-minutes`.
- **Verify in the running app**, not only in tests, and say in the PR what was and was not
  verified ([`CONTRIBUTING.md`](./CONTRIBUTING.md)). Tests that had to be adapted are a warning.

## Documentation

- Keep developer and operator material in `docs/`. Update the end-user articles in
  `user-docs/` in the same PR as any user-facing change. See `docs/README.md` for the format.

- Update the docs in the same change; a documented fact that the change alters (versions, files,
  env vars, commands, architecture) is edited before the change is done. Stale docs are a bug.
- Details go into the topic doc's **Implementation notes**; this file gets a line only for a rule
  an agent would otherwise get wrong. No new "TBD" / "TODO": find the fact or flag it.
- New or changed code carries readable JavaDoc / JSDoc / TSDoc.
