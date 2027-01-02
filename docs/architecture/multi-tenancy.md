# Multi-tenancy and authentication (SaaS profile)

> **Status:** the design of the multi-tenant (SaaS) mode.
> **Audience:** contributors and maintainers.
> **Scope:** how one codebase serves a self-hosted single-company install and a
> multi-tenant SaaS, how tenants are isolated, and how users sign in through an
> identity provider (IdP) that can be exchanged later.
> For the schema and migrations as they are today see
> [`data-model.md`](./data-model.md) and [`backend.md`](./backend.md).

## Goals

- **Self-host stays small.** One instance, one company, no login of its own
  (a reverse proxy protects it, as today). No multi-tenancy code on its path.
- **SaaS serves many companies** from one deployment, with users that can belong
  to several companies (an accountant), roles, and later SSO and API access for
  tax-advisor integrations.
- **Everything stays open source**, including the SaaS code (AGPL-3.0). The
  boundary between the two is clean enough to split into a separate module later.
- **The IdP and the database host are replaceable.** The application speaks plain
  OIDC and plain PostgreSQL, nothing vendor-specific.

Non-goals for now: billing, a tenant-admin UI beyond the basics, SCIM, data
residency per tenant.

## Decisions

| # | Decision | Why |
|---|----------|-----|
| 1 | **Tenant isolation by `tenant_id` + PostgreSQL row-level security (RLS).** The app sets the active tenant per connection; repositories do not repeat `WHERE tenant_id = ...`. | Keeps the repositories (and therefore self-host) almost unchanged, and a forgotten filter cannot leak data: the database refuses. |
| 2 | **Self-host and desktop are "one tenant with id 1"**: `tenant_id` has the default `1`, there is no RLS, no tenant table, no login. H2 (desktop) has no `tenant_id` at all. | The multi-tenant machinery exists only where it is needed. |
| 3 | **A Maven profile `saas` + the Spring profile `saas`.** The Maven profile adds the dependencies (Spring Security, OAuth2 resource server) and the source/test/resource folders of the SaaS code; the Spring profile switches the behaviour on at run time. | The self-host JAR carries no SaaS libraries. The core never imports the SaaS package (it would not compile without the profile), which is the boundary. |
| 4 | **Authentication is OIDC only.** The backend is an OAuth2 resource server that validates JWTs from a configured issuer; the SPA signs in with the authorization-code flow with PKCE. The application stores **no passwords**. | SSO and a provider switch are configuration, not a rewrite. |
| 5 | **Start with a managed IdP, keep it exchangeable.** Authorization (tenants, roles) lives in our database, not in IdP claims. | See "Switching the IdP". |
| 6 | **The database host is "plain PostgreSQL".** No Supabase Auth, no PostgREST, no `auth.uid()`. | A move to any other PostgreSQL is a connection string. |

## Overview

```mermaid
flowchart LR
    subgraph selfhost["Self-host / desktop"]
        SPA1[SPA] --> API1[Backend<br/>CurrentTenant = 1]
        API1 --> DB1[(PostgreSQL / H2<br/>no RLS)]
    end
    subgraph saas["SaaS (profile saas)"]
        SPA2[SPA] -- "authorization code + PKCE" --> IDP[(OIDC provider)]
        SPA2 -- "Bearer JWT + X-Tenant-Id" --> API2[Backend<br/>resource server]
        API2 -- "validate iss/sub/exp" --> IDP
        API2 -- "SET app.tenant_id / app.user_id" --> DB2[(PostgreSQL<br/>RLS on)]
    end
```

## Data model

### Core schema (always present)

A Flyway migration adds `tenant_id INT NOT NULL DEFAULT 1` to every tenant-owned
table and moves the uniqueness rules to include it:

| Table | Change |
|-------|--------|
| `owner`, `customer`, `equipment`, `article`, `service`, `invoice`, `invoice_item`, `invoice_period`, `invoice_template`, `document_history`, `payment` | `tenant_id` column. |
| `document_number_series` | unique `(tenant_id, document_type_id, doc_year)`: number ranges are per company. |
| `user_settings` | primary key `(tenant_id, setting_key)`. |
| `mail_account` (core `V3__mail_accounts.sql`) | created with `tenant_id` and `UNIQUE (tenant_id, id)`; at most one default account per tenant (partial unique index). SaaS `V9__mail.sql` adds the foreign key to `tenant`, the session default and forced RLS, and `tenant.mail_daily_limit` (operator only: the application role may update only `status` and `closed_at` of its tenant row). |
| `invoice` | unique `document_number` becomes unique `(tenant_id, document_number)`. |
| `owner` | one row per tenant (unique `tenant_id`), replacing the global "primary" owner. |
| `text_snippet` (core `V14__text_snippets.sql`) | Independent company rows with `tenant_id` and `UNIQUE (tenant_id, id)`. SaaS `V15__text_snippets.sql` adds the tenant foreign key, session default, RLS and deletion in `purge_tenant`. All roles can read snippets. Tax advisers and tax advisers and readers cannot change them. |
| `service_package`, `service_package_line` (core `V15__service_packages.sql`) | created with `tenant_id`, `UNIQUE (tenant_id, id)` and composite foreign keys (line → package, line → parent line, line → `article` / `service`, for which V15 adds `uq_service_tenant_id`); SaaS `V16__service_packages.sql` adds the tenant foreign keys, the session defaults, RLS and the deletion in `purge_tenant` (lines first). All roles read packages; tax advisers and readers cannot change them. |
| `customer_price` (core `V17__customer_presets.sql`) | created with `tenant_id`, `UNIQUE (tenant_id, id)` and composite foreign keys to `customer`, `article` and `service`; V17 also adds `uq_invoice_template_tenant_id` on `invoice_template` and the composite foreign key `customer (tenant_id, preferred_template_id) -> invoice_template (tenant_id, id) ON DELETE SET NULL (preferred_template_id)`. SaaS `V18__customer_presets.sql` adds the tenant foreign key, session default, RLS (not forced) and deletion in `purge_tenant`. |
| `unbilled_item` (core `V13__unbilled_items.sql`) | created with `tenant_id`, `UNIQUE (tenant_id, id)` and composite foreign keys to `customer` and from `invoice_item.unbilled_item_id`; SaaS `V14__unbilled_items.sql` adds the foreign key to `tenant`, the session default, RLS (not forced) and the row in `purge_tenant`. |
| `document_type`, `document_status` | **global lookup tables**, no `tenant_id`, no RLS. |

Repositories keep their SQL: an `INSERT` takes the column default, reads and
updates are filtered by RLS (SaaS) or see the single tenant (self-host). Where SQL
relies on global uniqueness (`MERGE ... ON setting_key`, `UPDATE ... WHERE type = ?
AND year = ?`) it stays correct because RLS only exposes the active tenant's rows.

### SaaS schema (second Flyway history, profile `saas` only)

- `tenant (id, name, status, created_at)` and foreign keys from the tenant tables.
- `app_user (id uuid, email, display_name, created_at)`.
- `user_identity (issuer, subject, user_id)`: which IdP account is which user.
- `tenant_member (tenant_id, user_id, role)`: a user can belong to many tenants.
  Roles are authorization
  data and live here, **not** in IdP claims.
- `api_token (tenant_id, ...)` is reserved for DATEV / tax-advisor access later; the
  membership model already allows service accounts.
- The RLS policies, one per tenant table:
  `USING (tenant_id = current_setting('app.tenant_id')::int)` and the same
  `WITH CHECK`; the column default becomes `current_setting('app.tenant_id')::int`.
  The one-argument form of `current_setting` raises an error when the setting is
  missing, so a request without a tenant **fails closed**.

The SaaS migrations use their **own history table** (`flyway_schema_history_saas`,
location `db/migration-saas`) and run after the core migrations. Sharing one
history would force the two folders to share one version sequence and break
validation as soon as a core migration is added after a SaaS one.

A test lists every table with a `tenant_id` column and fails if one lacks an RLS
policy, so a new table cannot be forgotten.

### Database roles

- **Migration role** (table owner, `billery_owner`): runs Flyway. Row-level security is
  enabled but not forced (SaaS `V10__rls_not_forced.sql`, #38), so the owner is not bound by
  the policies and can migrate and `pg_dump` all tenants without `BYPASSRLS`, which only a
  superuser can grant and managed PostgreSQL offerings (Scaleway, OVHcloud, Aiven) do not have.
  It is never used by the running application. `ManagedDatabaseTest` runs the whole schema with
  an admin that only has `CREATEROLE` / `CREATEDB` and an owner without `BYPASSRLS`
  (`deploy/saas/postgres/managed-roles.sql`).
- **Application role** (`NOSUPERUSER NOBYPASSRLS`, not the owner): the only role the
  backend connects with. If the application ran as the owner, RLS would be silently
  skipped. A test connects as the application role and proves tenant A cannot see
  tenant B's rows with plain SQL. At start `saas.db.AppRoleGuard` accepts only the
  expected shape of the role the connections signed in as (`session_user`): no attribute
  besides `LOGIN` (no superuser, `BYPASSRLS`, `REPLICATION`, `CREATEROLE`, `CREATEDB`), no
  role membership except `billery_app` (which has none of these attributes either), no
  table owned by it or by `billery_app`, and acting as itself (`current_user = session_user`, so `RESET ROLE` gains
  nothing). It is an allow-list on purpose: every further privilege that reaches past RLS
  is refused without being named. Otherwise the backend refuses to start. Without `FORCE`
  this guard is the boundary between the application and the owner's unrestricted view, so
  its tests stay complete.

## Request flow (SaaS)

1. The SPA sends `Authorization: Bearer <JWT>` and the active tenant in
   `X-Tenant-Id`.
2. Spring Security validates signature, issuer, audience and expiry.
3. The backend maps `(iss, sub)` to an `app_user` through `user_identity`. An unknown
   identity creates the user on first sign-in (provisioning), without any tenant.
4. The backend checks **in the database** that the user is a member of the requested
   tenant and takes the role from `tenant_member`. A header naming a tenant the user
   is not in is rejected with 403. The tenant id is never taken from a request body.
5. A connection customizer sets `app.tenant_id` and `app.user_id` for the duration
   of the unit of work and clears them when the connection returns to the pool. The
   application's Hikari pool connects directly or through a session-level pooler.
   (Setting these on a connection behind a transaction-level pooler such as
   Supabase's port 6543 is not safe; migrations need a session connection anyway
   because Flyway and `SchemaMigrator` use session advisory locks.)
6. The tenant filter refuses writes by `ACCOUNTANT` and `READER` with 403
   `saas.roleReadOnly`. Feedback and leaving the company remain available. Controllers check
   finer permissions through `ManagerAccess`. RLS isolates companies.

### Company roles

| Code | German / English | Capabilities |
| --- | --- | --- |
| `OWNER` | Inhaber / Owner | All administrator rights plus company export, import, closure, acceptance of terms and data processing agreement, and assignment of every role |
| `ADMIN` | Administrator / Administrator | All bookkeeping rights plus company profile (IBAN and logo), company templates, mail settings, numbering, dunning levels, team and audit log. May manage only the three roles below |
| `BOOKKEEPER` | Buchhaltung / Bookkeeping | Read and download the GoBD export, but not the tax audit package, plus document work (including import, issue, dispatch, cancellation and individual layouts), uploads, customers, catalogue and bulk prices, snippets, unbilled items, payments, dunning and recurring plans |
| `ACCOUNTANT` | Steuerberatung / Tax adviser | Read and download the GoBD export and the tax audit package (#75) |
| `READER` | Leser / Reader | Read company data without the GoBD export |

Only managers see SMTP details. Other members see sender identities. Template updates preserve
the stored scope. A document layout cannot become a company default through an update.

`document_history` gets `performed_by` from `app.user_id`; the document view shows the user's name (`ActorNames`, SaaS implementation `AppUserActorNames`). `tenant_audit` (`V6__tenant_audit.sql`, forced RLS) logs the team actions with the acting user through the same column defaults (`TenantAuditLog`, in the transaction of the change). The application role cannot update or delete either table's rows (`REVOKE`); `purge_tenant` removes `tenant_audit` with the tenant.

Background work that runs without a request (startup seeding, scheduled jobs) must
name its tenant explicitly. The recurring invoices (#71) are the pattern for a job over all
companies: a `SECURITY DEFINER` function of the owner returns only the ids of the companies with
work (`recurring_due_tenants`), and the job runs each one in `TenantContext.runAs`, so the work
itself stays under row-level security ([`recurring-invoices.md`](./recurring-invoices.md)). `TemplateBlocksBackfill` runs at startup only outside the SaaS
profile; in the SaaS profile default templates are created per tenant at provisioning.

## Switching the IdP

The application never stores the IdP's user ids outside `user_identity` and never
reads roles or tenants from claims. Only `iss`, `sub`, `email`, `email_verified` and
`name` are used. Switching from provider A to provider B is therefore a data
migration of one table, not an application change:

1. Configure B as an **additional accepted issuer** (the resource server accepts a
   list of issuers). Both A and B tokens work during the transition.
2. Create the users at B (export/import, or let them register again).
3. Link identities: for each user, insert a `user_identity (B-issuer, B-sub, user_id)`
   row. Matching is by **verified e-mail** (automatic) or by an invite link (manual,
   for addresses that changed). `tenant_member` is untouched.
4. Point the SPA at B, observe, then remove issuer A.

Consequences for the code: no provider SDK in the backend, no custom claims, no use of
provider-specific user ids. The e-mail must be verified before an identity is linked
to an existing user (otherwise someone could claim another account by registering the
same address).

### Choosing the first provider

The first provider is managed. Criteria to check before deciding (not decided here):
EU data processing and a data processing agreement; price per active user at the
expected size; OIDC conformance with PKCE and refresh tokens; enterprise SSO
(SAML/OIDC federation) and SCIM for later; organization support (not required, we keep
tenants ourselves); an open-source self-hostable counterpart so the later move to
self-hosting is a provider switch as described above.

## Maven and Spring profile `saas`

- `pom.xml` profile `saas`: dependencies `spring-boot-starter-security` and
  `spring-boot-starter-oauth2-resource-server`; `build-helper-maven-plugin` adds
  `src/saas/java`, `src/saas/resources` (including `db/migration-saas`) and
  `src/saas-test/java`.
- Core interface `CurrentTenant` (with `DefaultCurrentTenant` returning `1`) is what
  the core uses to know the tenant; the SaaS code provides the request-scoped
  implementation under `@Profile("saas")`.
- `SchemaMigrator` runs the core migrations, and the SaaS migrations when the SaaS
  location is on the classpath and the profile is active.
- CI: a second job builds and tests with `-Psaas` against PostgreSQL, in addition to
  the unchanged default jobs, so neither variant can break the other unnoticed.
- The self-host build (`mvn package` without `-Psaas`) must keep passing every test
  that exists today.

## Security notes

- **CSRF:** the API authenticates with a bearer token in the `Authorization`
  header, which a foreign site cannot attach, so classic CSRF does not apply as long as
  no cookie authenticates API calls. The SPA keeps the access token in memory (not
  `localStorage`) and renews it with the IdP; the trade-off is a refresh on page load.
  Security headers and CORS still apply.
- **Uploads:** `saas.storage.TenantFileStorage` keeps them under the key
  `<tenant id>/<file>` in an `ObjectStore`: a directory (`BILLERY_FILES_STORE=local`,
  default) or a private bucket of an S3-compatible store (`s3`: several backend
  instances without a shared disk). URLs are `/uploads/<tenant>/<file>?sig=<HMAC>`,
  served by `UploadController` after the signature check; the PDF renderer reads only
  the active tenant's files (`FileStorage.read`, bytes rather than a path, so both
  stores work). The signatures do not expire yet (threat model G5).
- **Information leaks:** error messages and 404 vs 403 must not reveal whether another
  tenant's id exists; the isolation tests check this.

## Testing

- **RLS tests (PostgreSQL, application role):** two tenants, every tenant table:
  tenant A cannot select, update, delete or insert into B's rows, and a missing
  `app.tenant_id` raises an error.
- **API isolation tests:** with tokens for two tenants, every endpoint is called with
  the other tenant's ids (read, write, delete, export, PDF, XRechnung, GoBD export,
  search); all answers are 404/403 and no body contains foreign data.
- **Role matrix (`SaasRoleMatrixTest`):** every endpoint is called by all five roles.
  READ includes everyone, GOBD_EXPORT excludes readers, AUDIT_PACKAGE
  covers owners, administrators and tax advisers, WRITE covers owners, administrators
  and bookkeepers, MANAGERS covers owners and administrators, OWNER_ONLY covers owners.
  Feedback is available to all members. Allowed requests must avoid 401/403, denied requests
  must return 403. The guard fails on unlisted endpoints.
- **Membership tests:** a user in tenants A and B sees only the selected one; a user
  in neither gets 403.
- **IdP switch test:** two issuers, one `app_user` linked to both identities, both
  tokens reach the same data.
- Self-host regression: the existing suite passes unchanged without `-Psaas`.

## Open questions

1. **System templates.** The baseline seeds four templates with `tenant_id = 1`. In
   SaaS they must exist per tenant: copy at provisioning, or make them shared
   (`tenant_id IS NULL`, readable by all, never writable). Leaning to copy, because
   tenants edit templates.
2. **Tenant selection UX.** `X-Tenant-Id` for the API; the SPA needs a switcher and a
   default for users with one tenant.
3. **Token storage.** In-memory access token plus silent renewal (leaning) versus a
   backend-for-frontend with an HTTP-only session cookie (then CSRF protection is
   required after all).
4. **Deprovisioning and export.** Answered in
   [`../operations/saas-data-lifecycle.md`](../operations/saas-data-lifecycle.md): a closed tenant
   stays readable and exportable for an export window, then the operator purges it; the retention
   duty for issued invoices stays with the customer, whose archive is the GoBD export. The legal
   review of that policy is still open.
5. **First IdP.** See the criteria above.

## Work breakdown

| Step | Content | Depends on |
|------|---------|------------|
| 1 | Core: `tenant_id` + per-tenant uniqueness + `CurrentTenant`; self-host unchanged | - |
| 2 | Maven profile `saas`, second Flyway history, CI job, boundary check | 1 |
| 3 | RLS policies, application role, tenant on the connection, DB-level isolation tests | 1, 2 |
| 4 | OIDC resource server, `user_identity`, `tenant_member`, roles, tenant selection | 2, 3 |
| 5 | SPA: sign-in (PKCE), token handling, tenant switcher | 4 |
| 6 | Provisioning and onboarding: sign-up, invites, default templates, deprovisioning | 4 |
| 7 | Tenant-scoped file storage | 3, 4 |
| 8 | API isolation test suite and IdP-switch runbook/test | 4 |

## Implementation notes

Details moved here from `AGENTS.md`, which keeps only the rules an agent would otherwise get
wrong. Class and file names are current as of the move; the code is the reference.

- **SaaS profile.** Two switches, deliberately separate. The **Maven profile `saas`** (`mvn -Psaas ...`) adds Spring Security / OAuth2 resource-server and the folders `src/saas/java` (package `de.billery.saas`), `src/saas/resources` (Flyway location `db/migration-saas`) and `src/saas-test/java`; the default build contains none of it (CI checks the JAR) and surefire runs the whole suite with the Spring profile active in the `-Psaas` build. The **Spring profile `saas`** (`SPRING_PROFILES_ACTIVE=saas`) switches the behaviour on at run time: `SchemaMigrator` then also runs `db/migration-saas` with its own history table `flyway_schema_history_saas` (baselined at 0; separate numbering from the core), and the start fails with a clear message if the build lacks the SaaS code. The core never imports the SaaS package or Spring Security (`ArchitectureTest`, ArchUnit, meaningful in the `-Psaas` build). **Authentication (OIDC only):** `SaasSecurityConfig` is an OAuth2 resource server for the issuers in `billery.security.issuers` (env `BILLERY_SECURITY_ISSUERS`, comma-separated; at least one, plus the required `billery.security.audience`; the start fails without either); `TrustedIssuers` builds one decoder per issuer lazily (signature, expiry, issuer, audience; `TrustedIssuersTest`) and rejects any other issuer, so a second provider can be added next to the first. `/api/health` and the SPA's static files are open, everything under `/api` needs a token, `/uploads`, `/v3` and Swagger stay denied until tenant-scoped file storage exists. The authorization data lives in our tables, never in claims: `app_user`, `user_identity (issuer, subject) -> user`, `tenant_member (tenant, user, role)` (`V3__users_and_membership.sql`; `tenant_member` has RLS like the tenant tables, `app_user` / `user_identity` have none and are read only by identity, e-mail or user id). `IdentityService` maps a token to a user: a known identity needs nothing else; a new one needs a **verified** e-mail, which links it to the existing user of that address (the provider switch) or creates the user; an unverified address never links. `TenantContextFilter` (added after the bearer filter, deliberately not a bean) checks in the database that the user is a member of the tenant in `X-Tenant-Id` (optional for users with exactly one tenant; `/api/me` needs none), applies the role (`Role.allows`: tax advisers and readers only read) and sets `TenantContext`; its membership lookups run as the user because `tenant_member` shows a user its own rows. `GET /api/me` returns the user and the tenants with roles and company status (ACTIVE, CLOSED or SUSPENDED). History rows get `performed_by` from `app.user_id` through a column default. `TemplateBlocksBackfill` is `@Profile("!saas")` (startup has no tenant; templates are created per tenant at provisioning). **Tenant isolation:** `db/migration-saas/V2__tenant_isolation.sql` gives every tenant table a foreign key to `tenant`, the default `tenant_id = current_setting('app.tenant_id')::int`, and row-level security (`USING` and `WITH CHECK`); a missing setting raises an error (fail closed). **Not forced since `V10__rls_not_forced.sql` (#38):** `FORCE` would bind the owner, which then needs `BYPASSRLS`, which only a superuser can grant (managed PostgreSQL such as Scaleway, OVHcloud, Aiven has none); the application login is never the owner (`AppRoleGuard`), so the policies bind it all the same, and `AppRoleGuard` is the boundary. Never add `FORCE ROW LEVEL SECURITY` to a table (`TenantIsolationTest` refuses it). `saas.db.TenantAwareDataSource` wraps the pool (`TenantDataSourcePostProcessor`, so the core only depends on `DataSource`) and sets `app.tenant_id` / `app.user_id` from `saas.tenant.TenantContext` when a connection is borrowed and clears them on return (a connection that cannot be cleared is aborted, never pooled again); `SaasCurrentTenant` reads the same context. The backend must connect as a login that is a member of `billery_app` (neither owner nor superuser nor `BYPASSRLS`; `saas.db.AppRoleGuard` refuses to start otherwise: an allow-list for `session_user`, no attribute besides `LOGIN`, no membership except `billery_app`, no table owned by it or `billery_app`, `current_user = session_user`; `AppRoleGuardTest`), schema migrations as the owner (`DB_MIGRATION_USER`; `Database.migrationDataSource()`), connections direct or via a session-level pooler. A new tenant table needs a SaaS migration with the same statements minus `FORCE` (foreign key, default, `ENABLE ROW LEVEL SECURITY`, policy); `TenantIsolationTest` fails if a table with `tenant_id` lacks RLS and a policy or is forced, and `TenantPurgeTest` (tables read from the catalog) fails until `purge_tenant` removes it and `populate()` fills it. In the `-Psaas` suite everything runs as the app role with tenant 1 (`SaasTestSupport`); cleanup and fixtures use the admin account; core tests that assert the self-host schema or load demo data skip themselves under the profile. `AppProfiles` reads the profile before Spring starts; the SaaS build (it has `db/migration-saas` on the classpath) **refuses to start without the profile** (`requireProfileForBuild`, first call in `MainApp.main`), because the same JAR without it would run without authentication. `requireProfileForBuild` also refuses the Spring profiles `saas` and `desktop` together in every build: the desktop beans (backups, restore, GoBD export into a folder, shutdown) act on the server's file system and know no tenant. Design: `docs/architecture/multi-tenancy.md`.

- **SaaS feedback (#60).** `GET /api/feedback` returns availability and the message limit.
  `TenantContextFilter` permits `POST /api/feedback` for readers too, after membership verification
  even for CLOSED and SUSPENDED companies. Other company writes remain blocked. `SaasFeedbackController` accepts
  up to 16 KiB of JSON and 2,000 characters, with only message, category, language and boolean
  reply consent. `SaasFeedback` reads the verified account and company from `TenantContext` and
  `tenant`. It limits the complete UTF-8 notification to 4,096 bytes. `DailyQuota.claimRolling`
  gives each attempt its own expiry under the shared lock. In any 24 hours, five attempts per
  account across companies and twenty per company across roles are allowed. A refusal (429)
  consumes neither quota. Delivery failures count. `SaasFeedbackSender` requires a separate
  publish-only token and sends once without following redirects. See
  [data lifecycle](../operations/saas-data-lifecycle.md#feedback-to-the-operator).

- **Isolation suite.** `saas/SaasIsolationTest` (extends `SaasApiTestBase`, the shared HTTP harness) must stay green in the `saas` CI job: it lists every `/api` endpoint of the running application and fails for one that is in none of its three sets (`attacks()` = tested with another tenant's real ids, `ACTS_ON_ACTIVE_TENANT` = creates or acts in the acting tenant only, `TENANT_FREE`). **A new endpoint needs an entry**; a new `BY_ID` / `LIST` attack needs a positive control (the same request must work for the owner of the data). Its positive controls call every endpoint as its owner, which also found two ordinary bugs (the PostgreSQL search mapper, the missing JAXB runtime). **`saas/SaasRoleMatrixTest` is the same guard for roles inside one tenant:** a new endpoint also needs a group there (`READ`, `FEEDBACK`, `GOBD_EXPORT`, `WRITE`, `MANAGERS`, `OWNER_ONLY` or `NO_ROLE`); the group is the decision who may call it (feedback is available to every role regardless of tenant status, tax advisers and readers otherwise only read, the team endpoints are for owner and admin, closing for the owner). Make both required status checks in the repository settings so they gate merges. The provider switch is documented in `docs/operations/saas-identity-provider.md` and tested by `IdpSwitchTest`.

- **Uploaded files.** `storage.FileStorage` (`save`, `read`: the bytes of a stored file, or `null`; `delete`, only for the company import's cleanup after a failure, and like `read` limited to the active tenant) is how uploads are stored and found; `FileUploadController` and the PDF renderer (`TemplateBasedPdfGenerator`, `RestrictedUserAgent` with an `UploadReader`) use only it. It returns bytes, never a `Path`, because the SaaS files may live in an object store. Self-host / desktop: `LocalFileStorage` (`@Profile("!saas")`), one flat directory `FILES_PATH`, URL `/uploads/<name>`, served by the static handler of `WebConfig`. SaaS: `saas.storage.TenantFileStorage`, object key `<tenantId>/<name>` in an `ObjectStore` chosen by `BILLERY_FILES_STORE` (`ObjectStoreConfig`): `local` = `DirectoryObjectStore` (`BILLERY_FILES_DIR` or `FILES_PATH`, default), `s3` = `S3ObjectStore` (AWS SDK v2, JDK HTTP client, only in the `-Psaas` build; a private bucket of any S3-compatible store, `BILLERY_FILES_S3_*`; several instances without a shared disk); a store that cannot be read throws, it never reads as "missing". URL `/uploads/<tenantId>/<name>?sig=<HMAC-SHA256>`; the static handler is **not** registered in the profile. An `<img>` cannot send a bearer token, so the URL carries the proof: `UploadSigner` signs tenant + file name with `BILLERY_FILES_SECRET` (required, 32+ characters; it does not expire because the URL is stored in templates, rotating the secret invalidates all of them) and `UploadController` serves a file only for a valid signature (checked before the file's existence is revealed), with the safety headers of `/uploads/**`. The renderer's `read` returns only files of the **active** tenant, so a template cannot make the server print another tenant's logo into a PDF. Purging a tenant does not delete its directory or bucket prefix (see the runbook); `backup.sh` / `restore.sh` follow `BILLERY_FILES_STORE` of the backend container (rclone for the bucket). Tests against a real S3-compatible store run with `S3_TEST_URL` (CI: SeaweedFS in the `saas` job; MinIO publishes no images any more).

- **Provisioning (SaaS).** `V4__provisioning.sql` adds `tenant.status` ACTIVE / SUSPENDED / CLOSED, `tenant_invitation` (RLS: the active tenant's administrators, plus the invited address for reading and accepting), a `tenant_create` insert policy (sign-up) and the operator function `purge_tenant(id)` (not granted to the app role; acts as the tenant, breaks the circular references, refuses tenant 1). `TenantProvisioningService.createTenant` first enforces the sign-up limits (`BILLERY_MAX_COMPANIES_PER_USER` 409, `BILLERY_SIGNUPS_PER_USER_PER_DAY` / `_PER_IP` / `_PER_DAY` 429, counted in `daily_quota` in the same transaction; the source IP is `request.getRemoteAddr()`, i.e. the first `X-Forwarded-For` address, which the proxy must overwrite; every refusal increments `billery_quota_refused_total{quota,scope}`, watched by the alerts `BilleryAbuseLimitReached` / `BilleryAbuseSuspected`; the SaaS test harness switches the sign-up limits off, `SignUpLimitsTest` on), then takes the id with `nextval`, switches to it with a transaction-local `set_config('app.tenant_id', ..., true)` (the new tenant must be visible to be inserted and returned), makes the caller OWNER and copies the default templates read as tenant 1 beforehand; `tenant_member` has **no** column default, always pass `tenant_id`. `InvitationService`: an invitation names an address (`TeamController` then mails it with `InvitationMailer` when `MAIL_*` and `BILLERY_PUBLIC_URL` are set; the link comes only from that setting, never from the request, and `InvitationMailQuota` limits the mails in 24 hours to 50 per user, 5 per recipient and `BILLERY_INVITATION_MAILS_PER_DAY` for the system, in `daily_quota` (`V7`, which replaced V5's `invitation_mail_quota`; `DailyQuota` is the shared counter), plus `BILLERY_INVITATION_MAILS_PER_IP` per source IP, checked and counted under an advisory lock so a refused attempt uses up nothing; a failed or unconfigured mail leaves the invitation in place and the answer's `mailSent` / `mailProblem` say so; after the limits and before the mail, an optional `saas.identity.InvitationAccounts` adapter prepares sign-in for closed registration (`docs/operations/saas-identity-provider.md`). Without an adapter the regular mail goes out. An unavailable account or provider failure stops the mail and returns a reason), the invitee accepts after signing in with that **verified** address (`app_user.email`, shipped to the database as `app.user_email`), in `NoTenantNotice` or, with a company already, in `AccountMenu`; the mail carries no token; queries always filter `tenant_id = :tenant` explicitly because the invitee policy would otherwise show another tenant's invitation addressed to the same person. `TenantAuditLog` writes every team action (invite, revoke, accept, role change, remove, leave, sign-up, close), the acceptance of the terms and the notices about new versions (`LEGAL_ACCEPTED`, `LEGAL_NOTIFIED`) and every GoBD export, write-ahead (core interface `audit.AuditTrail`, `NoAuditTrail` outside SaaS: `ExportController` writes `GOBD_EXPORT_REQUESTED` before `prepare()` and lets a failure through, so no export leaves without a trace, then `GOBD_EXPORT_REFUSED` or, after the snapshot has ended, `GOBD_EXPORTED`) to `tenant_audit` (`V6`, RLS, no UPDATE/DELETE for the app role; `document_history` has no UPDATE either) inside the transaction of the change; `GET /api/tenant/audit` (MANAGERS group) lists it. A new team action gets an entry and a line in `TenantAuditTest`. `MemberService`: an owner manages every role, an admin only bookkeeper/tax adviser/reader, anyone may leave (the filter lets `DELETE /api/tenant/members/<own id>` through for every role and a closed tenant), the last owner stays (owners are locked `FOR UPDATE`). `RequestLimitFilter` (after `TenantContextFilter`, per tenant and instance) answers 429 + `Retry-After` above `billery.limits.requests-per-second` (default 20, burst 200) and for a third concurrent PDF / preview / XRechnung / mail dispatch / export / import request of one tenant; the SaaS test harness switches the rate off. `TenantContextFilter` makes a CLOSED / SUSPENDED tenant read-only. Eligible roles retain the GoBD export. Owners can also download the company export, including the encrypted version (`POST /api/company/export` with `Capability.OWNER_ACTIONS`). `/api/tenants`, `/api/invitations/**`, `/api/preferences` and `/api/about/licenses` need no `X-Tenant-Id`; `TenantContext` also carries the user's e-mail and role. Operator runbook: `docs/operations/saas-tenant-lifecycle.md`. **Data lifecycle and incidents:** `docs/operations/saas-data-lifecycle.md` is the operating policy for customer data (what is stored where, who reaches it, the 90-day export window after closing, the purge procedure with its register outside the database, backups, removing an account) and `docs/operations/saas-incident-response.md` the procedure for security incidents. Both state what the application records for incidents and what not: sign-ins go to `sign_in_log` (V8; `saas.identity.SignInLog`, called by `TenantContextFilter` once membership is confirmed: one row per provider session (`auth_time`, else `sid`, else the first request after 30 idle minutes), user and company, with source IP and a SHA-256, never a token; the application may only insert, **only the operator reads it**, `prune_sign_in_log()` removes rows past a fixed 90 days, called hourly by `SignInLog.prune` (`@Scheduled`, `SaasSchedulingConfig`)), GoBD exports to `tenant_audit`; single reads are not recorded; a change to what is stored, logged, exported or deleted (a new table with personal data, a new log, a changed retention) must be reflected in them. `app_user` rows referenced by `tenant_audit.actor_id` or `tenant_invitation.invited_by` cannot be deleted (no `ON DELETE`): such accounts are anonymised, not deleted.

- **Tenant column.** `V2__tenant_id.sql` gives every tenant-owned PostgreSQL table `tenant_id INT NOT NULL DEFAULT 1`, makes uniqueness per tenant (number series, settings, document numbers, owner) and turns every foreign key into `(tenant_id, x_id) -> parent (tenant_id, id)` so one tenant cannot reference another tenant's row (foreign keys bypass row-level security). Repositories never mention `tenant_id`; self-host is tenant 1, H2 has no column. A new tenant-owned table needs the column, `UNIQUE (tenant_id, id)` if it is referenced, composite foreign keys and an `ON CONFLICT` that includes `tenant_id`; `ON DELETE SET NULL` needs a column list (PostgreSQL 15+). Design: `docs/architecture/multi-tenancy.md`.

- **SPA sign-in (SaaS).** `GET /api/config` is open and tells the app its mode: `ClientConfigController` (`!saas`) answers `selfhost`, `SaasConfigController` answers `saas` plus the OIDC settings (`BILLERY_OIDC_CLIENT_ID` required, `BILLERY_OIDC_ISSUER`, `BILLERY_OIDC_SCOPE`, audience from `BILLERY_SECURITY_AUDIENCE`) and `legal` (`saas.legal.LegalDocuments`: `BILLERY_LEGAL_IMPRINT_URL` / `_PRIVACY_URL` linked, `BILLERY_LEGAL_TERMS_*` / `_DPA_*` with versions also accepted; `https` only, checked again by `authService.httpsOrEmpty`), linked by `LegalSettings` (Einstellungen → App & Hilfe → Impressum & Datenschutz, `/settings/legal`, SaaS only and only when one is set), `CreateTenantForm` (required tick boxes for each new company in `NoTenantNotice`, `AccountMenu` and `AccountSettings`) and the system mails. **Acceptance (#36):** `POST /api/tenants` must name the current versions (`LegalAcceptance.requireAccepted`, 400 `saas.legalAcceptanceRequired`) and records `LEGAL_ACCEPTED` in `tenant_audit` in the sign-up transaction; `GET /api/tenant/legal` (READ) says `pending` per company, `POST /api/tenant/legal/accept` (OWNER_ONLY) records a new version, `LegalNotice.vue` asks owners (nothing is blocked); `LegalNoticeMailer` (`@Scheduled`, hourly) mails the owners of every active company that has neither accepted nor been told; it connects as the owner of the tables (`DB_MIGRATION_USER`, `Database.migrationDataSource()`, not the app role: RLS is not forced, so the owner sees every tenant, and the app role keeps no cross-tenant access), does not run without a migration user of its own, and per company under an advisory lock sends, then records `LEGAL_NOTIFIED` with the tenant set explicitly. `frontend/src/main.js` awaits `initAuth()` (`services/platform/authService.js`) before it creates the router (`createAppRouter()`, never at import time: the router would keep the sign-in callback URL, an empty page) and mounts: self-host mounts at once and sends no headers; SaaS runs the authorization-code flow with PKCE (`oidc-client-ts`), keeps the **access token in memory only** (never in `localStorage` / `sessionStorage`; the PKCE state may live in `sessionStorage` during the redirect), reads `/api/me`, picks the active tenant (`billery.tenant` in `localStorage`, an id) and the shared `apiClient` interceptors add `Authorization` and `X-Tenant-Id`, renew once on 401 (then sign in again, never loop) and re-read the tenants once on 403. `services/platform/session.js` holds the non-secret state; `AccountMenu` (navbar, actions only) switches tenants (store, reload), lists invitations to accept and signs out; `AccountSettings` (Einstellungen → Unternehmen & Konto → Konto, `/settings/account`) shows user, company and role; `NoTenantNotice` lets a user without a tenant accept an invitation or create a company (`teamService`, `openTenant`); `TeamSettings` (Einstellungen → Unternehmen & Konto → Team & Zugriff, `/settings/team`, owners and admins) manages members, invitations and closing. Details: `docs/architecture/frontend.md`.
