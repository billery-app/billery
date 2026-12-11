# Threat model

> **Status:** first version, derived from the architecture docs and `AGENTS.md`.
> Controls marked *in place* are described in those documents; they were not
> re-verified line by line when this page was written. Items under
> [Gaps](#gaps-and-open-questions) are findings, not decisions.
> **Audience:** maintainers and anyone (human or agent) changing security-relevant code.
> **Scope:** the finished SaaS is the reference. Self-host and desktop are
> derived from it by [removing](#reductions-self-host-and-desktop) what they do not have.
> Design background: [`multi-tenancy.md`](./multi-tenancy.md), [`backend.md`](./backend.md).

## How to use this page

- A change that touches a **trust boundary** (see below) or one of the **assets**
  needs a line in its PR: which threat ID it affects and how it was verified.
- Every threat points to a **control** and to the **check that enforces it**
  (test, CI job, or "none"). "None" is a gap, not an acceptable steady state.
- Review this page when a new endpoint, parser, upload path, background job,
  external service or deployment mode is added.

## Assets (what an attacker wants)

| ID | Asset | Why it matters |
|----|-------|----------------|
| A1 | **Tenant business data**: customers (personal data), invoices, payments, article prices, owner/bank data | Confidential; GDPR; invoices are tax records |
| A2 | **Integrity of issued documents**: numbers, frozen snapshots, payment history, `document_history` | GoBD: issued invoices must be unalterable and retained; a forged or altered invoice has legal and financial effect |
| A3 | **Tenant isolation** | One breach exposes every customer of the SaaS at once |
| A4 | **Identities and sessions**: OIDC tokens, `user_identity`, memberships and roles | Account takeover gives A1 and A2 of every tenant the user belongs to |
| A5 | **Availability** of the service | Invoices are due on deadlines; one tenant must not take down all |
| A6 | **Operator secrets and infrastructure**: DB credentials (owner vs app role), `BILLERY_FILES_SECRET`, `LLM_API_TOKEN`, CI | Owner credentials bypass RLS; CI secrets reach production |
| A7 | **The code and release pipeline** | A malicious change is shipped to every installation |
| A8 | **Uploaded files and generated documents** (logos, PDFs, XRechnung XML, GoBD ZIPs) | Cross-tenant file access; documents are legally relevant |

## Actors

| Actor | Capability assumed |
|-------|--------------------|
| **Anonymous internet user** | Reaches every open endpoint: `/api/health`, `/api/health/ready`, `/api/config`, static files, `/uploads/...` with a guessed URL |
| **Authenticated user of tenant A** | Valid token, member of A with some role. Wants B's data or higher privileges |
| **Malicious tenant** | Pays for an account and attacks the platform: resource exhaustion, template/parser abuse, isolation breaks |
| **Compromised or careless member** | Legitimate account used wrongly (stolen token, phished admin) |
| **Hostile website / third party** | Runs in the victim's browser: cross-site requests, framing |
| **Malicious input document** | A crafted DOCX/ODT, logo, template or JSON body, uploaded by an otherwise honest user |
| **Supply-chain attacker** | Malicious dependency, compromised GitHub Action, poisoned PR or issue text |
| **Insider / operator error** | Wrong migration, misconfigured proxy, leaked `.env`, owner credentials in the app |
| **Faulty automation** | A coding agent or bot that ships a change that is plausible but wrong (this has happened) |

Out of scope for now: a compromised IdP provider, a malicious cloud/database host,
nation-state attackers, physical access to a user's device.

## Trust boundaries

```mermaid
flowchart LR
    U[Browser / SPA] -- "1 TLS, Bearer JWT, X-Tenant-Id" --> P[Reverse proxy]
    P -- "2 forwarded headers" --> B[Backend]
    U -- "OIDC code + PKCE" --> I[(IdP)]
    B -- "3 JWKS, issuer check" --> I
    B -- "4 app role + app.tenant_id, RLS" --> D[(PostgreSQL)]
    B -- "5 per-tenant dir, signed URL" --> F[(File storage)]
    B -- "6 untrusted bytes" --> X[Parsers and renderer:<br/>POI, ODF Toolkit,<br/>Flying Saucer]
    O[Operator] -- "7 owner role, purge_tenant" --> D
    G[GitHub, CI, LLM review] -- "8 build and release" --> B
```

| # | Boundary | What crosses it | Main risk |
|---|----------|-----------------|-----------|
| 1 | Browser to proxy/backend | Requests, tokens, tenant header | Spoofed tenant, stolen token, XSS, CSRF (self-host only) |
| 2 | Proxy to backend | `X-Forwarded-*` | Spoofed host/scheme if the backend is reachable directly |
| 3 | Backend to IdP | JWKS, token validation | Token for another app/issuer accepted |
| 4 | Backend to database | SQL, tenant GUC | Isolation failure, owner role used by app |
| 5 | Backend to file storage | Uploads, file names | Path traversal, cross-tenant read |
| 6 | Backend to parsers/renderer | Untrusted bytes and template HTML | Decompression bombs, SSRF, file read, XXE, CPU/heap exhaustion |
| 7 | Operator to database | Owner role, runbooks | Over-privileged use, data loss |
| 8 | Repository to production | PRs, CI, releases, LLM review | Malicious or faulty change merged |

## Threats

Format: STRIDE category, then the control, then **what enforces it**.
Status: ✅ in place · ⚠️ partial · ❌ gap.

### Identity and access (A3, A4)

| ID | Threat | Control | Enforced by | Status |
|----|--------|---------|-------------|--------|
| T1 | **Tenant spoofing** (S/E): user sends `X-Tenant-Id` of a tenant they are not in | Membership checked in the database by `TenantContextFilter`; id never from a body | `SaasIsolationTest`, `TenantIsolationTest` | ✅ |
| T2 | **Cross-tenant read/write** (I/T): missing `WHERE`, IDOR with another tenant's id | Row-level security on every tenant table (enabled, not forced since V10: the owner is not bound, the application login is never the owner), fail-closed GUC, app role is neither owner nor `BYPASSRLS`, composite foreign keys | `TenantIsolationTest` (every `tenant_id` table has RLS and a policy, no table is forced), `ManagedDatabaseTest` (owner without `BYPASSRLS`), `SaasIsolationTest` (every endpoint listed, attacked with foreign ids) | ✅ |
| T3 | **App connects with an over-privileged role** (E): RLS silently skipped | Separate migration role (`DB_MIGRATION_USER`) and app role. Since V10 (#38) row-level security is not forced, so the table owner is not bound by it (it needed `BYPASSRLS` before, which managed PostgreSQL cannot grant); `AppRoleGuard` is therefore **the** boundary that keeps the application from the owner's view, and with it `purge_tenant` no longer has the session tenant as a second net (`TenantPurgeTest` reads every tenant table from the catalog). `AppRoleGuard` refuses to start the SaaS backend unless the role it signed in as (`session_user`) is a plain login: no attribute besides `LOGIN` (no `SUPERUSER`, `BYPASSRLS`, `REPLICATION`, `CREATEROLE`, `CREATEDB`), no membership except `billery_app`, no table owned by it or by `billery_app`, and the connection acts as that role (no switched role that `RESET ROLE` could undo). An allow-list, so further privileges are refused without being enumerated | `AppRoleGuardTest` (app role passes; admin, `BYPASSRLS`, `REPLICATION`, non-member, table owner (directly or through `billery_app`), membership in an owner, `BYPASSRLS` or predefined `pg_*` role, and an admin connection switched to the app role refused); the SaaS API suites start as the app role | ✅ |
| T4 | **Token for the wrong audience or issuer** (S) | `TrustedIssuers` checks signature, expiry, issuer; audience is mandatory (the start fails without `billery.security.audience`) | `IdpSwitchTest` for issuers, `SaasApiTest` (wrong audience is 401), `TrustedIssuersTest` | ✅ |
| T5 | **Account takeover through IdP switch or unverified e-mail** (S) | Link only by **verified** e-mail; authorization data in own tables, not claims | `IdpSwitchTest`, `IdentityService` rules | ✅ |
| T6 | **Privilege escalation inside a tenant** (E): reader writes, admin makes itself owner | `Role.allows`, `MemberService` rules, last owner stays | `RoleTest`, `SaasApiTest`, and `SaasRoleMatrixTest`: every `/api` endpoint with owner, admin, accountant and reader, expectations in one table, unlisted endpoints fail | ✅ |
| T7 | **Invitation abuse** (S/E): accept an invitation meant for someone else | Invitation names an address; accepted only with that verified address; explicit tenant filter in queries | Service tests | ✅ |
| T8 | **Token theft from the browser** (I): XSS reads the token | Access token **in memory only**, never in storage; CSP; reviewed `v-html` uses | SAST (semgrep) on `v-html`. CSP; `frame-src` allows `blob:` for the PDF preview (`SecurityHeadersAndOriginFilterTest`, `e2e-smoke`); `style-src` keeps `'unsafe-inline'` | ⚠️ |
| T9 | **CSRF** (T): hostile site triggers a write | SaaS: bearer header, not cookies, so not exposed. **Self-host behind proxy basic auth: exposed** (browser caches the credentials) | Origin check (`SecurityHeadersAndOriginFilter`); the bearer exemption is open (G1) | ⚠️ |

### Data, documents and integrity (A1, A2, A8)

| ID | Threat | Control | Enforced by | Status |
|----|--------|---------|-------------|--------|
| T10 | **Altering an issued invoice** (T/R): edit after issue, delete, re-layout | `DocumentStateException` (409), PDF from frozen snapshot, append-only payments, history rows | Lifecycle tests | ✅ |
| T11 | **Number gaps or reuse** (T): failed save leaves a hole, concurrent issue duplicates | Number reserved inside the transaction, rolled back with it; unique per tenant | Service tests | ✅ |
| T12 | **Wrong amounts** (T): float errors, client-supplied totals | `BigDecimal` end to end, server recomputes, `VatCalculator` single source | Unit tests, KoSIT validation (`xrechnung` job) | ✅ |
| T13 | **Cross-tenant file access** (I): guess `/uploads/<tenant>/<name>` | Per-tenant directory, HMAC-signed URL checked before existence is revealed, renderer resolves only the active tenant's files | Unit tests for `UploadSigner`/`UploadController`. Signature never expires (G5) | ⚠️ |
| T14 | **Path traversal or file overwrite on upload** (T) | File names generated server side through `FileStorage` | `FileUploadControllerTest` | ✅ (verify names are never client-derived) |
| T15 | **Repudiation**: who changed or issued what | `document_history.performed_by` from `app.user_id`, shown by name; `tenant_audit` logs invitations, members, roles, sign-up, closing and GoBD exports with the acting user; sign-ins go to `sign_in_log` (operator only, 90 days); the application role may not change either (`REVOKE UPDATE`; `sign_in_log` insert only) | `TenantAuditTest`, `SignInLogTest`. **Not logged:** single reads, operator actions in the database; not tamper-evident against the database owner | ⚠️ |
| T16 | **Data export leaks** (I): GoBD ZIP, per-tenant export | Same RLS path; read-only in closed tenants | `SaasIsolationTest` covers the endpoint | ✅ |

### Untrusted input and processing (A5, A8, boundary 6)

| ID | Threat | Control | Enforced by | Status |
|----|--------|---------|-------------|--------|
| T17 | **Decompression bomb** in DOCX/ODT import (D) | Limits on size, entries, expanded bytes, ratio, time (open) | Negative tests (`FileSecurityServiceTest`) and a positive one: realistic DOCX and ODT templates (200 paragraphs, a table, a logo of ~300 KB image noise that hardly compresses) pass every limit and import (`DocumentConversionServiceTest.realisticTemplatesWithALogoAndATablePassTheArchiveLimits`; a limit set too tight fails it) | ✅ |
| T18 | **SSRF / local file read through the PDF renderer** (I): template HTML is user input | `RestrictedUserAgent`: only uploads, `data:` images and the classpath stylesheet, never the network or other files | Renderer tests. A regression test that a `file://` / `http://` reference is refused is worth keeping | ✅ / verify |
| T19 | **HTML/script injection through template variables** (T/I): customer name with markup | Escaping in both renderers (parity cases); Flying Saucer does not run script | `TemplateParityTest`, `templateParity.spec.js` | ✅ |
| T20 | **XXE / XML abuse** (I/D): XRechnung or imported XML | Generator writes XML (no parsing of untrusted XML). Import: two layers. `DocumentConversionService.checkXmlParts` refuses any XML part with a `DOCTYPE` before a library reads the file (OOXML and ODF never use one); POI (DOCTYPE disallowed) and odfdom (nothing resolved) hold on their own as well | `DocumentImportXmlAttackTest`: file and http entities, external DTD with and without reference, parameter entity and billion laughs in every part the import reads (10 DOCX/ODT parts, one DOCX part not named `.xml`): no file read, no network request, no expansion, each through the whole import and through the libraries alone; a control per part imports normally, and a positive control shows the same files do read the file and reach the server with an unprotected parser | ✅ |
| T21 | **Resource exhaustion by one tenant** (D): large lists, big PDFs, many requests, template with huge tables | Per-tenant request rate and at most 2 concurrent PDF / preview / XRechnung / mail dispatch / export / import requests (`RequestLimitFilter`, 429), 2 MB upload limit, batched list endpoints, server-side paged document list (max. 200 per page), bounded GoBD export (size, period and time limit incl. its queries; a slow client never holds its connection or slot past the limit; one export per tenant being produced at a time across all instances via a PostgreSQL advisory lock; the transfer of a finished ZIP is bounded by the proxy's write timeout and the per-tenant request limit) | `RequestLimitsTest`, `RequestLimitFilterTest`, `GobdExportTest`. **Limits count per instance; no quotas on stored data, no PDF render time or size limit** (G4) | ⚠️ |
| T21b | **Mass sign-up and mail abuse** (D/S): many accounts create companies or send invitation mails once sign-up is open | 24-hour limits in the database (`DailyQuota`, `daily_quota`): companies owned per user, sign-ups per user / source IP / system, invitation mails per user / recipient / source IP / system; a refused request counts nothing; refusals counted in `billery_quota_refused_total` with the alerts `BilleryAbuseLimitReached` / `BilleryAbuseSuspected`. Account-level controls (verified e-mail, bot protection) are the identity provider's (`saas-identity-provider.md`) | `SignUpLimitsTest`, `InvitationMailQuotaTest`, `alerts.test.yml`. **The source IP is the first `X-Forwarded-For` address: only as good as the proxy that overwrites it (T24)** | ⚠️ |
| T21c | **SSRF through a company's mail server** (I): a customer names an internal host (database, metadata service) as SMTP server and reads the answer out of the error | SaaS: `MailHostPolicy` allows only public addresses, ports 25 / 465 / 587 / 2525 and encryption, when the account is saved and again when the socket connects (guarded socket factory, against DNS rebinding); errors are reduced to a category, never the server's answer | `MailHostPolicyTest` (the guard is used for STARTTLS, SSL and plain SMTP and the internal server gets no connection; address classes), `MailAccountServiceTest` | ✅ |
| T21d | **Stored mail passwords leak or are redirected** (I/E): a database copy or backup, an admin who points the account at their own server, a value copied between companies | AES-256-GCM with the key outside the database (`BILLERY_SECRETS_KEY`, desktop key file), the tenant as authenticated data; never returned by the API; a changed server or login needs the password again | `CredentialCipherTest`, `MailAccountServiceTest`, `SaasMailTest` (no plain text in the table, not in the answer) | ✅ |
| T21f | **A mail goes out but its dispatch is not recorded** (R): the database fails after the SMTP server accepted it, the backend stops in between, or the server's answer is lost (timeout) | Log pair `versendet` / `vermerkt` without addresses; a failed write answers "nicht erneut senden", logs an ERROR and raises `BilleryMailDispatchUnrecorded`; the document itself is retained either way | `DocumentMailTest`, alert tests. **A lost answer (timeout) counts as a failed delivery and is not recorded**: accepted residual risk | 🟡 |
| T21e | **The platform used to send spam** (D/S): a taken-over company sends masses of mail to strangers | Mail to customers goes only through the company's own account (never the operator's), at most 5 recipients per mail, a daily limit per company (`CustomerMailQuota`, operator-set per company in `tenant.mail_daily_limit`, which the application role cannot change); refusals counted and alerted | `DocumentMailTest`, `SaasMailTest` (limit holds, the app role cannot raise it), alert tests | ✅ |
| T22 | **Injection** (T/I): SQL via search, sort, filters | `JdbcClient` with named parameters; no string-built SQL by convention | Semgrep; no systematic test of search/sort parameters | ⚠️ |
| T23 | **Verbose errors leak internals** (I) | `ApiExceptionHandler` returns generic JSON; import errors generic | Tests per handler | ✅ |

### Infrastructure and operations (A5, A6)

| ID | Threat | Control | Enforced by | Status |
|----|--------|---------|-------------|--------|
| T24 | **Backend reachable without the proxy** (S): forged `X-Forwarded-*` | Docs say never expose the port; compose binds `127.0.0.1` | Documentation only | ⚠️ |
| T25 | **Default or leaked credentials** (E): dev passwords in production, `.env` committed | Fail-closed secret handling, gitleaks | `gitleaks` is a required check | ✅ |
| T26 | **Tenant purge deletes the wrong tenant** (T/D) | `purge_tenant` not granted to app role, refuses tenant 1; the procedure in `docs/operations/saas-data-lifecycle.md` selects by status and `closed_at`, has a check step and a purge register outside the database | `TenantPurgeTest`. Procedure is manual; the only way back is a restore of every tenant | ⚠️ |
| T27 | **Backups restore another tenant's data or lack encryption** (I) | `backup.sh` encrypts with age when `BACKUP_AGE_RECIPIENT` is set and refuses the off-site copy without it; a restore always replaces the whole database and all files, so it cannot put one tenant's rows into another (`docs/operations/backup-restore.md`). A restore brings purged tenants back; the purge register says which to purge again (`saas-data-lifecycle.md`) | `saas-stack.yml` backs up and restores the kit. **Encryption is optional for local backups; no per-tenant restore; purged data stays in backups until they expire** (G8) | ⚠️ |
| T28 | **Logs contain personal data or tokens** (I) | Rule: no passwords, tokens, document contents or e-mail addresses in logs; SMTP failures are logged as a redacted summary; retention 30 days / 5 × 10 MB (`docs/operations/ops-gotchas.md > Logging`) | The redaction of mail failures is tested. **The rule itself is a convention without an automated check** (G9) | ⚠️ |
| T29 | **Open endpoints abused**: `/api/config`, `/api/health`, `/api/health/ready`, `/api/me` | Minimal data; `/api` otherwise needs a token; `/v3`, Swagger and `/uploads` denied without signature | `SaasIsolationTest` lists endpoints | ✅ |
| T29b | **A DATEV share link (#73) leaks or is guessed** (I): `/api/datev-link` is open, the token authorises | 256-bit token in the URL fragment and a header (no logs, no referrer), only its hash stored; works only for the DATEV export of its company and period; expires (default 14, at most 90 days), revocable; optional PIN (asked first: without it the link reveals nothing, not even whose it is), 5 wrong PINs lock it; every download counted and, in SaaS, in `tenant_audit`; in SaaS the company comes from `datev_link_tenant` and the work runs under RLS | `DatevShareLinkTest`, `SaasDatevLinkTest` (incl. another company's signed-in user) | ⚠️ a holder of link and PIN can download as often as they like until expiry: no request limit on the open endpoint |

### Code, pipeline and automation (A7)

| ID | Threat | Control | Enforced by | Status |
|----|--------|---------|-------------|--------|
| T30 | **A change that breaks behaviour reaches `main`** (T/D) | Required status checks on `main`: `build`, `postgres`, `saas`, `xrechnung`, `frontend-test`, `dependency-scan`, `e2e-smoke`, `SAST Security Checks`, `gitleaks` (a job skipped by its path condition counts as passed) ; one approving review of a code owner (`.github/CODEOWNERS`), a new push dismisses it, the last push must be approved by someone else, review threads resolved | The maintainer's own pull requests (and those of agents working for the maintainer) merge through the administrators' pull-request bypass, without a second person: required checks, CodeQL, the Copilot review and the advisory LLM review are the only gate there (G10) | 🟡 |
| T31 | **Agent-written change that satisfies the checklist but breaks the product** | Verification rules (`CONTRIBUTING.md`, `AGENTS.md`) | CI job `e2e-smoke` (`frontend/e2e/`) uses the packaged app in Chromium and fails on console errors, CSP violations and `/api` errors; it covers the main screens, the PDF preview, and the core write flows through the forms (customer, invoice, issue, partial and full payment, send by mail through Mailpit, cancel, GoBD export as a complete ZIP; an offer accepted, `flows.spec.js`); not the SaaS build or the DOCX/ODT exchange (G11) | 🟡 |
| T32 | **Malicious dependency or workflow** | Dependabot (configured, weekly, grouped), Trivy dependency and image scan that fails on HIGH/CRITICAL with a fix (`security.yml`), the same gate before a release, SBOMs per release, the pushed image is the scanned one (build job read-only, `publish` the only write token), SAST | The new third-party action is pinned to a commit; the existing actions are still pinned by tag (accepted exclusion in semgrep). No signing or provenance of releases | ⚠️ |
| T33 | **Prompt injection through PR/issue text** into the LLM review | Review is advisory, runs only for the maintainer's verified commits, model has no tools | Workflow conditions | ✅ |
| T35 | **A forged update reaches desktop apps** (T/E): whoever can publish a `latest.json` and an installer the apps accept runs code on every desktop that updates (#54) | The updater accepts only an installer whose minisign signature matches the public key built into the app (`plugins.updater.pubkey` in `app-desktop/tauri.conf.json`, a code-owner path); the private key is only in the repository secrets `TAURI_SIGNING_PRIVATE_KEY` (+ password) and offline with the maintainer, and only the tag-triggered `release.yml` passes it on (to `desktop-release.yml`); `latest.json` names the versioned files of that release; the backup runs before an install | The build jobs that hold the key also run third-party code (Tauri CLI, npm and cargo dependencies), which could read it; no hardware or separate signing step. Losing the key strands installed apps (one manual install each) | 🟡 |
| T34 | **Issue text trusted as requirements** | Several issues were audit output ("I found no...") with P0/P1 labels and checklist criteria | Process only | ⚠️ G12 |

## Gaps and open questions

Ordered by risk, not by effort.

| ID | Gap | Why it matters | Suggested direction |
|----|-----|----------------|---------------------|
| **G10** | One maintainer: a contributor's pull request needs the maintainer's approval, but the maintainer's own pull requests merge through the administrators' bypass (pull requests only, no direct push) | A change by the maintainer or an agent working for the maintainer reaches `main` without a second person looking at it (T30) | Automated reviews (CodeQL, Copilot, LLM review) and the required checks; a second maintainer gets the non-security paths in `CODEOWNERS`, and the bypass then goes |
| **G4** | Request limits count per instance (the GoBD export's one-per-tenant lock is shared); no quotas on stored data, no PDF render time or size limit (an export stops at its time limit, after the document being rendered) | One tenant can still degrade everyone with few, expensive requests (T21) | A shared counter when there is more than one instance; timeouts on rendering; storage quotas with the tariffs |
| **G11** | The end-to-end check of the built product covers the self-host core flows, not the SaaS build | `e2e-smoke` (a required check) runs the packaged self-host app; sign-in, tenant switching and the team screens of the SaaS build are only covered by API tests and the `saas-stack` journey, the DOCX/ODT exchange only by unit tests | A browser run against the `saas-stack` kit with the mock provider, if its cost per run is justified |
| **G1** | The origin check rejects bearer clients without `Origin` (the blocked PDF preview, `frame-src` without `blob:`, is fixed) | API clients outside a browser cannot write | Decide the bearer exemption |
| **G6** | No trace of single reads or operator actions (sign-ins are in `sign_in_log`, GoBD exports in `tenant_audit`, writes in `document_history` and `tenant_audit`) | After an incident nobody can say who read which document (`docs/operations/saas-incident-response.md`, step 4) | An access log at the proxy with a retention period; the purge register covers purges |
| **G8, G9** | No per-tenant restore; purged data lives on in backups until they expire; log hygiene is a rule, not a check | One tenant's mistake cannot be undone without rolling back everyone; deletion takes effect with a delay (documented in `saas-data-lifecycle.md`) | The per-tenant export exists (company export, #17 / #76, [`../reference/company-export.md`](../reference/company-export.md)); the import into an empty company exists too (owner only, checksums and format version checked before anything is written); a test that scans the log output of the suite for addresses and tokens |
| **G5** | Upload signatures never expire | A leaked URL works forever | Accepted for now (URLs live in templates). The object store did not change it: the bucket stays private and every read still goes through the signature check; expiring URLs remain open |

## Reductions: self-host and desktop

Removing parts of the SaaS model changes which threats remain.

| Threat area | SaaS | Self-host | Desktop |
|-------------|------|-----------|---------|
| Identity (T4 to T8) | OIDC, roles | **No application login.** The proxy or network is the only barrier (T24 becomes critical). | None. Binds `127.0.0.1`, no network exposure intended |
| Tenant isolation (T1 to T3) | Core control | Not applicable (one tenant) | Not applicable |
| CSRF (T9) | Not exposed (bearer) | **Exposed** when browser-cached proxy credentials are used; needs origin check | Local webview; the shutdown endpoint has its own per-launch token |
| Multi-tenant abuse (T21) | Core threat | Reduced to "a user DoSes their own box" | Not relevant |
| Parsers and renderer (T17 to T20) | Hostile tenants | A trusted user importing a hostile file from outside (e.g. an e-mailed DOCX) | Same, local only |
| Data at rest (T27) | Operator | The owner of the installation | Local disk; no encryption by the app (the OS disk encryption is the control) |
| Supply chain (T30 to T33, T35) | Production risk | Every installation pulls the same image or JAR; the update notice only links to a release | Installers are built by Tauri in CI and offered through the signed updater (T35); a bad release reaches every desktop that updates |

Desktop and self-host make one outbound request of their own: the update check asks GitHub for
the newest release at most every 12 hours (no data of the installation, GitHub sees the address;
switched off with `BILLERY_UPDATE_CHECK=false` or in Einstellungen → Updates, see
`docs/operations/updating.md`). Its answer is only shown (a version tag and a `github.com` link);
installing goes through the signed updater (T35). The other residual risks of the desktop are the
local port 8080 (another local process answering first, handled by `DESKTOP_INSTANCE_ID`), a
hostile document being imported, and the integrity of the installer.

## What this model suggests we test, check or require

These are consequences, not a plan. They are ordered the same way as the gaps.

1. **Gate (T30, G10):** required status checks for all test jobs; code-owner review (`CODEOWNERS`); a second maintainer to remove the bypass.
2. **Invariant tests, not bug tests (T1, T2, T6):** the `SaasIsolationTest` pattern
   (enumerate everything, fail on anything unlisted) now also covers roles
   (`SaasRoleMatrixTest`); response headers on every route are still open.
3. **Product smoke test on the built artifact (T31, G11):** started as the CI job
   `e2e-smoke` (`frontend/e2e/`), now with the core write flows (`flows.spec.js`); the SaaS
   build in the browser is next.
4. **Fuzzing and property tests for parsers (T17, T20):** generate archives and XML
   instead of writing five by hand; include a positive corpus of real DOCX/ODT files.
5. **Abuse limits (T21):** a test that a render or import above the limit is refused.
6. **Startup assertions for misconfiguration (T3, T4):** the application refuses to start
   in SaaS mode if the audience is empty (done) or if the DB role is the table owner.
7. **A security note in each PR** naming the affected threat IDs and how they were verified.
