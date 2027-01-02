# Environment Variables

> **Audience:** operators and self-hosters.
> **Scope:** every environment variable the system reads, with
> defaults, the layer that consumes it, and the env file to put it
> in. For how the variables are used at runtime see
> [`../operations/deployment.md`](../operations/deployment.md).

The Docker / production deployment reads everything from environment
variables. The local dev mode additionally loads `backend/.env`
via `java-dotenv` (see `config/AppConfig.java`).

## Database

| Variable | Default | Notes |
|----------|---------|-------|
| `DB_URL` | — | Full JDBC URL override. It replaces the host / port / database components; PostgreSQL still requires `DB_USER` / `DB_PASSWORD` separately. Used by the H2 `desktop` path (when `MainApp` detects a `jdbc:h2:` URL and runs `scheme-h2.sql` from `main/resources`) and by the test suite via `TestDatabaseConfig` (`jdbc:h2:mem:testdb;MODE=MariaDB`). Not the normal production path — production is PostgreSQL. |
| `DB_HOST` | `localhost` | PostgreSQL host. Set to `postgres` in Docker Compose. |
| `DB_PORT` | `5432` | |
| `DB_NAME` | `billery` | |
| `DB_USER` | *(required for PostgreSQL outside explicit `dev` profile)* | PostgreSQL login; desktop H2 does not use it. |
| `DB_PASSWORD` | *(required for PostgreSQL outside explicit `dev` profile)* | Supplied from the runtime environment or local `.env`; known development passwords are rejected outside `dev`. Desktop H2 does not use it. Never include this value in logs or image build arguments. |
| `BILLERY_SECURITY_ISSUERS` | *(required with the `saas` profile)* | Comma-separated issuer URLs of the OpenID providers whose bearer tokens the backend accepts (the OIDC discovery document must be reachable). Listing two is how the provider is exchanged. |
| `BILLERY_FILES_SECRET` | *(required with the `saas` profile)* | At least 32 characters; signs the URLs of uploaded files (`/uploads/<tenant>/<file>?sig=...`). Keep it stable (rotating it invalidates every stored logo URL) and secret. |
| `BILLERY_FILES_DIR` | `FILES_PATH` | SaaS with `BILLERY_FILES_STORE=local`: base directory of the per-tenant upload directories. |
| `TZ` | `Europe/Berlin` (Docker image and compose files) | The time zone of the calendar day the backend calls "today": the date of a credit note and of a payment reversal, the year of a new document number, the overdue, expired and dunning filters, the recurring-invoice run. Without it a container runs in UTC, where it is still yesterday until 1 a.m. (2 a.m. in summer) German time. The desktop app uses the computer's time zone. |
| `BILLERY_FILES_STORE` | `local` | SaaS: where uploads are kept. `local`: a directory (`BILLERY_FILES_DIR`), for one backend instance or several on a shared volume. `s3`: a private bucket of an S3-compatible store (AWS S3, Supabase Storage, SeaweedFS, MinIO, ...), key `<tenant id>/<file>`, for several instances without a shared disk. Browsers never talk to the bucket: they load the signed `/uploads/...` URL from the backend. Any other value stops the start. |
| `BILLERY_FILES_S3_BUCKET` | *(required with `s3`)* | The bucket. Keep it private. |
| `BILLERY_FILES_S3_ENDPOINT` | *(empty = AWS S3)* | Endpoint of an S3-compatible service, e.g. `https://<project>.supabase.co/storage/v1/s3`. |
| `BILLERY_FILES_S3_REGION` | `us-east-1` | Region; most S3-compatible services accept any, Supabase wants the project's region. |
| `BILLERY_FILES_S3_ACCESS_KEY`, `BILLERY_FILES_S3_SECRET_KEY` | *(empty = AWS default credentials)* | Access key of the bucket; set both or neither. A secret: only in the runtime environment. |
| `BILLERY_FILES_S3_PATH_STYLE` | `true` | `<endpoint>/<bucket>/<key>` addressing, which most S3-compatible services need; `false` for virtual-host style. |
| `BILLERY_OIDC_CLIENT_ID` | *(required with the `saas` profile)* | The single-page app's client id at the identity provider (a public client, authorization-code flow with PKCE, redirect URI `<origin>/auth/callback`). Served to the app at `GET /api/config`. |
| `BILLERY_OIDC_ISSUER` | *(first of `BILLERY_SECURITY_ISSUERS`)* | The provider the app signs in at. |
| `BILLERY_OIDC_SCOPE` | `openid profile email offline_access` | Requested scopes; `offline_access` lets the provider issue refresh tokens for the silent renewal. |
| `BILLERY_LEGAL_IMPRINT_URL`, `BILLERY_LEGAL_PRIVACY_URL` | — (no links) | Every mode but the desktop app (#36): the operator's imprint and privacy policy, linked in the app under Einstellungen → App & Hilfe → Impressum & Datenschutz (`ClientConfigController` / `SaasConfigController` pass them as `legal` in `GET /api/config`); in a public demo (`BILLERY_DEMO=true`) also in the demo banner, in SaaS also at the end of the system mails. Only `https` addresses with a host are used; anything else is dropped. The area is hidden while neither is set (and, in SaaS, neither terms nor AV-Vertrag). |
| `BILLERY_LEGAL_TERMS_URL`, `BILLERY_LEGAL_TERMS_VERSION`, `BILLERY_LEGAL_DPA_URL`, `BILLERY_LEGAL_DPA_VERSION` | — (nothing to accept) | SaaS: the operator's terms of service and data processing agreement (AV-Vertrag), each an `https` address and a version (letters, digits, `.`, `_`, `-`, at most 40), set together or not at all (otherwise the start fails). With them, creating a company requires accepting the current versions (`LEGAL_ACCEPTED` in `tenant_audit`); a new version is mailed to the owners of every company (`MAIL_*`, `LegalNoticeMailer`, hourly, once per version) and accepted by them in the app. Procedure: [`docs/operations/saas-tenant-lifecycle.md`](../operations/saas-tenant-lifecycle.md#terms-and-av-vertrag). |
| `BILLERY_SECURITY_AUDIENCE` | *(required in the `saas` profile)* | The audience (`aud`) a token must carry; the start fails without it. |
| `DB_MIGRATION_USER`, `DB_MIGRATION_PASSWORD` | *(unset)* | Optional pair for SaaS: the schema owner Flyway runs as, when `DB_USER` is the restricted application role (see [`deployment.md`](../operations/deployment.md#saas-database-roles)). Unset = migrations use `DB_USER`, as in self-host. Also the connection of the hourly notice about new terms (`LegalNoticeMailer`, #36), the one runtime job that reads across tenants; without the pair it does not run. |

**Cloudflare R2** (a bucket with EU jurisdiction): `BILLERY_FILES_S3_ENDPOINT=https://<account id>.eu.r2.cloudflarestorage.com`
(without `.eu` for a bucket without jurisdiction), `BILLERY_FILES_S3_REGION=auto`, and as key pair
the R2 API token's **Access Key ID** and **Secret Access Key** (not the token value itself). A wrong
secret key makes every upload fail with 502 `server.storageRefused`; `deploy/saas/check.sh` tests
the pair.

`Database.reloadFromEnv()` builds the JDBC URL from these variables on
class load; `DbConfig` creates the HikariCP pool from the same settings.
Changing them requires a backend restart.

## Metrics

| Variable | Default | Purpose |
|----------|---------|---------|
| `BILLERY_METRICS_PORT` | *(off)* | Port of the Prometheus endpoint `/prometheus` (Spring Boot Actuator, its own port, never the application's). Only this endpoint exists. Unset or `-1`: no further port. The application's port is refused at startup (`MetricsPortGuard`): the metrics would be public behind the proxy. The compose files pass it but do not publish it. Alert rules: `deploy/saas/monitoring/`. |

## Request limits (SaaS)

Per tenant and backend instance (`RequestLimits`, `RequestLimitFilter`); a request without a tenant
counts for its user. A refused request gets 429 with `Retry-After` and a message the app shows.

| Variable | Default | Purpose |
|----------|---------|---------|
| `BILLERY_LIMITS_REQUESTS_PER_SECOND` | `20` | API requests per second and tenant, refilled continuously. `0` switches the rate limit off. |
| `BILLERY_LIMITS_BURST` | `200` | The most requests a tenant may make at once (a page that loads several lists, a quick series of clicks). |
| `BILLERY_LIMITS_HEAVY_PER_TENANT` | `2` | Concurrent PDF, preview, XRechnung, mail dispatch, export and import requests per tenant. `0` switches it off. The GoBD export also keeps its own limits (`EXPORT_MAX_CONCURRENT` per instance, one export per tenant at a time). |

With several instances each one counts for itself, so the effective limit grows with them.
The limiter's memory is bounded, however many tenants there are: idle tenants take none (a full
bucket is dropped, a slot only exists while its request runs), and above 100 000 tenants active at
the same moment all buckets are dropped rather than kept (everyone starts with a full burst again).

## CORS

| Variable | Default | Notes |
|----------|---------|-------|
| `SPRING_PROFILES_ACTIVE` | *(empty)* | `saas` switches on the multi-tenant SaaS behaviour (SaaS migrations, security) and needs a JAR built with `mvn -Psaas`; without that code the start fails. `desktop` is set by the Tauri shell. Both may be listed, comma-separated. |
| `CORS_ALLOWED_ORIGINS` | *(empty)* = same origin only | Comma-separated exact origins (`https://app.example.com`, no path, no wildcard) of a frontend served from **another** origin than the API. Not needed behind a reverse proxy or with the bundled SPA. The proxy must forward `X-Forwarded-Proto` / `-Host` (`server.forward-headers-strategy=framework`), otherwise same-origin requests get 403. The Spring `desktop` profile (`application-desktop.properties`) extends this to include `tauri://localhost`; the profile must be activated explicitly via `spring.profiles.active=desktop` (or `SPRING_PROFILES_ACTIVE=desktop`). The Maven `desktop` profile is **not** the same thing — it only widens the H2 dependency scope. |

## Frontend build

| Variable | Default | Notes |
|----------|---------|-------|
| `VITE_API_BASE_URL` | *(empty)* = same origin | Baked into the JS bundle at build time (Docker: build arg). Empty → `window.location.origin` (see `src/services/platform/baseService.js`), which is what the backend image, the single-JAR deploy and every reverse-proxy setup need. Set it only for an API on another origin (and add that frontend origin to `CORS_ALLOWED_ORIGINS`). |

## Docker Compose (root `docker-compose.yml`, read from `.env`)

Copy [`.env.example`](../../.env.example) to `.env`.

| Variable | Default | Notes |
|----------|---------|-------|
| `DB_PASSWORD` | *(required)* | PostgreSQL password of the `billery` user; Compose rejects missing or empty values, and backend startup rejects known development defaults. |
| `BIND_ADDRESS` | `127.0.0.1` | Host interface the backend (and the optional frontend) is published on. Loopback = only a proxy on the host can reach it. `0.0.0.0` = all interfaces. |
| `APP_PORT` | `8080` | Published port of the backend (SPA + API). |
| `CORS_ALLOWED_ORIGINS` | *(empty)* | Passed to the backend, see above. |
| `VITE_API_BASE_URL`, `FRONTEND_PORT` | *(empty)*, `5173` | Only for the optional `split` profile (SPA in its own container). |

## Mail (SMTP)

Environment variables (Docker, the SaaS kit's `.env`) or, for local development, `backend/.env`.
Spring maps `MAIL_HOST` to `mail.host` and so on (`mail.MailSettings`); `SmtpMailProvider` sends
through Simple Java Mail. `MAIL_*` is the operator's **system account**: it sends only system mails
(today the SaaS invitations, `InvitationMailer`), never mail to a company's customers. **It is
optional:** without `MAIL_HOST` and `MAIL_FROM` nothing is sent and nothing fails. The SaaS
invitation mail also needs `BILLERY_PUBLIC_URL`.

Mail to customers goes through the **companies' own accounts**, entered in Einstellungen → E-Mail-Versand →
Absenderkonten and stored in the database (`mail_account`); only their key and the SaaS limit
are environment settings:

| Variable | Default | Notes |
|----------|---------|-------|
| `BILLERY_SECRETS_KEY` | — | 32 random bytes, Base64 (`openssl rand -base64 32`): encrypts the passwords of the companies' mail accounts (AES-256-GCM, `mail.CredentialCipher`). Empty: no mail password can be stored (accounts without login still work); the desktop app uses the key file `mail-secrets.key` next to its database instead. Not 32 bytes of Base64: the start fails. Keep it stable: a new key makes the stored passwords unreadable (they are entered again). `generate-secrets.sh` fills it. |
| `NTFY_PORT`, `NTFY_CONTAINER_NAME` | `2586`, `billery-saas-ntfy` | SaaS kit only, profile `ntfy`. Host port on 127.0.0.1 and Docker container name. The backend uses service DNS and port 80. |
| `NTFY_WRITER_USER`, `NTFY_READER_USER`, `NTFY_READER_PASSWORD` | generated | SaaS kit only. `./setup-ntfy.sh` writes the two account names, the operator password and the three feedback settings below into private `.env`. Only the feedback settings reach the backend. |
| `BILLERY_SAAS_FEEDBACK_NTFY`, `BILLERY_SAAS_FEEDBACK_NTFY_TOKEN` | — (disabled) | SaaS only. Private ntfy topic URL and required bearer token with publish-only access for Einstellungen → App & Hilfe → Hilfe; feedback is enabled only when both are configured. Use HTTPS with one topic path and no query or credentials. By default, plain HTTP is allowed only on loopback (`localhost`, `127.0.0.1`, `[::1]`). Keep both separate from the demo. Disclose the actual recipient in the deployed privacy notice before enabling. See [SaaS deployment](../operations/saas-deployment.md#3-configure). |
| `BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST` | — (empty) | SaaS only. Set `billery.saas-feedback.ntfy-internal-host` or this variable to one service name (e.g. `ntfy` for `http://ntfy/feedback`) only on a trusted network. HTTP exposes the token and message in transit. After trimming, the name must match the URL host exactly, ignoring case. Use 1–63 ASCII letters, digits or hyphens, not digits only (so `1-2` is valid, `2130706433` is not) and with no leading or trailing hyphen. Empty or invalid values keep HTTP restricted to loopback. |
| `BILLERY_CUSTOMER_MAILS_PER_DAY` | `200` | SaaS: mails one company may send to its customers in 24 hours (`CustomerMailQuota`, 429 above it). `0` = no limit. One company's own limit: `tenant.mail_daily_limit` (operator only, [`saas-tenant-lifecycle.md`](../operations/saas-tenant-lifecycle.md)). |
| `billery.mail.allow-private-hosts` | `false` | Test suites only (`SaasApiTestBase`): lets SaaS company accounts name the fake mail server on the loopback interface. Never set it in production: it lifts the restriction of `MailHostPolicy` to public servers. |

The system account:

| Variable | Default | Notes |
|----------|---------|-------|
| `BILLERY_PUBLIC_URL` | — | SaaS: the address users open, for example `https://app.example.com`; the invitation mail links to it (never to the request's host). Empty: no invitation mail. Not a plain `https` URL (`http` only for `localhost`, `127.0.0.1`, `[::1]`): the start fails. |
| `BILLERY_INVITATION_MAILS_PER_DAY` | `1000` | SaaS: emergency brake, how many invitation mails the whole system sends in 24 hours. When reached the backend logs an error; invitations are still stored. Below 1: the start fails. |
| `BILLERY_INVITATION_MAILS_PER_IP` | `100` | SaaS: invitation mails from one source IP in 24 hours (many accounts behind one source). `0` = off. |
| `BILLERY_ZITADEL_TOKEN` | — | SaaS: personal access token of a ZITADEL service user with **Org User Manager** in the organization below. Set: an invited address without an account gets a user there, and ZITADEL mails it an invitation to set up its sign-in (for a provider whose registration is off, [`saas-identity-provider.md`](../operations/saas-identity-provider.md#closed-registration-accounts-for-invited-addresses-zitadel)). A secret. Empty: off. |
| `BILLERY_ZITADEL_ORGANIZATION_ID` | — | SaaS: the ZITADEL organization new users are created in. Required with the token, otherwise the start fails. |
| `BILLERY_ZITADEL_URL` | — | ZITADEL HTTPS API base for the SaaS invitation adapter. Required at startup with `BILLERY_ZITADEL_TOKEN`, even when the API and OIDC issuer share a URL. |
| `BILLERY_MAX_COMPANIES_PER_USER` | `5` | SaaS: companies one user may own; closed ones do not count. `0` = off. Above it, sign-up answers 409. |
| `BILLERY_SIGNUPS_PER_USER_PER_DAY` | `3` | SaaS: companies one user may create in 24 hours. `0` = off. Above it: 429. |
| `BILLERY_SIGNUPS_PER_IP` | `10` | SaaS: companies created from one source IP in 24 hours. The source is the first address of `X-Forwarded-For`, which the proxy must overwrite (`docs/operations/saas-tenant-lifecycle.md`). `0` = off. |
| `BILLERY_SIGNUPS_PER_DAY` | `100` | SaaS: emergency brake, companies created in the whole system in 24 hours; logged as error and raises the alert `BilleryAbuseLimitReached`. `0` = off. |
| `MAIL_HOST` | — | SMTP server. Empty: mail is off. |
| `MAIL_PORT` | usual port of `MAIL_SECURITY` | `587` for `starttls`, `465` for `ssl`, `25` for `none`; empty = that default. Not a number: the start fails. |
| `MAIL_USERNAME` | — | Login; empty for a server without authentication. |
| `MAIL_PASSWORD` | — | Password of the login. |
| `MAIL_FROM` | — | Sender address. Empty: mail is off. |
| `MAIL_SECURITY` | `starttls` | `starttls`, `ssl` or `none` (only for a server on the same host or in tests; together with `MAIL_USERNAME` or `MAIL_PASSWORD` the start fails, the login would travel unencrypted). Anything else stops the start with the value named. |

One delivery may take 15 s (connect, TLS, send) before it counts as failed. `MAIL_*` is read at
startup; restart the backend after a change. Company accounts take effect at once.

## GoBD export limits

Read by `GobdExportService.configureLimits` from the `export.*` properties of `application.properties`.
The ZIP is streamed into the response while it is produced (only one document's files and one
chunk of table rows are in memory), so the limits bound database load and run time, not the heap.
They are checked before the first byte: an export that would exceed a limit is refused with HTTP
413 and a message naming the limit (never truncated); a second export while all slots are taken
gets HTTP 429 with `Retry-After`. Only the size of the ZIP is known first while it is sent: an
export beyond `EXPORT_MAX_OUTPUT_BYTES` breaks off without its central directory (unreadable, the
SPA does not save it). Rendering the PDF and XRechnung takes about 0.1 s per document
(measured with the demo data), so 5 000 documents with files hold an export slot for roughly ten
minutes.

An export reads everything (documents, sums, payments, history, PDFs) from **one** read-only
`REPEATABLE READ` transaction, so the tables agree with each other even while others keep
working. That transaction holds one pooled database connection until the ZIP is produced, at most
`EXPORT_MAX_DURATION_MINUTES` (it is also the transaction timeout: every query gets the remaining
time as its query timeout). On PostgreSQL it holds back `VACUUM` for that long; a configured
`idle_in_transaction_session_timeout` or `statement_timeout` shorter than the limit breaks exports
off. The bytes go to the client from a separate sender thread through a buffer of at most 384 KiB,
so a client that reads slowly or not at all never keeps the transaction, the connection or the slot
beyond the limit (its thread is released by the proxy's write timeout, see
[`ops-gotchas.md`](../operations/ops-gotchas.md#slow-clients-a-write-timeout-in-the-proxy)).

| Variable | Default | Notes |
|----------|---------|-------|
| `EXPORT_MAX_PERIOD_DAYS` | `3660` | Longest allowed span between `from` and `to`, in days. |
| `EXPORT_MAX_DOCUMENTS` | `10000` | Most documents (issued invoices and credit notes) in one export. |
| `EXPORT_MAX_DOCUMENTS_WITH_FILES` | `5000` | Most documents when the PDF and XRechnung of each are rendered too (`documents=true`); rendering is the expensive part. |
| `EXPORT_MAX_OUTPUT_BYTES` | `1073741824` (1 GiB) | Largest ZIP one export may send; checked while streaming, the export breaks off beyond it. Not for the server's heap (nothing holds the whole ZIP) but for bandwidth and for the browser: the SPA receives the download as one blob before saving it. Logos are embedded in every PDF, so large logos make large exports. |
| `EXPORT_MAX_CONCURRENT` | `2` | Exports allowed to run at the same time per instance (each holds a database connection while it reads; keep it well below the pool size of 10). A running export holds its slot until the download has finished or the time limit has passed. One export per tenant (company) is produced at a time, **across all instances**: on PostgreSQL a transaction-level advisory lock per tenant, held while the export reads (not during the download of the finished ZIP), enforces it on the shared database (H2 serves a single desktop instance and needs none), so one tenant can neither take every slot of an instance nor run exports on several instances at once. |
| `COMPANY_IMPORT_MAX_BYTES` | `209715200` (200 MB) | Largest company export (after decryption) that Einstellungen → Daten & Export → Firma importieren accepts (#76; `company-import.max-bytes`); larger uploads answer 413, and the files it contains may not unpack to more. The import keeps the file in the system's temporary folder while it checks it, so this must stay below the space there: the Docker images mount `/tmp` as tmpfs of 256 MB. |
| `EXPORT_MAX_DURATION_MINUTES` | `30` | Longest time one export may take from its checks on, transfer included; beyond it the export breaks off (unreadable) and frees its slot, its database transaction and the tenant's export lock, so a slow client cannot hold them longer. Database queries of the export carry the remaining time as query timeout. A client that stops reading holds only the request thread and the sender thread, never the slot or the connection: Tomcat's write timeout ends a write that makes no progress at all (the connection timeout, 60 s unless `server.tomcat.connection-timeout` is set), but restarts with every byte, so a client that reads a trickle is cut off only by the reverse proxy's write timeout (`docs/operations/ops-gotchas.md` > *Slow clients*). |

## Files and startup

Read by `config/AppConfig.java` and `db/DatabaseInitializer.java`.

| Variable | Default | Notes |
|----------|---------|-------|
| `FILES_PATH` | `./uploads` (relative to the JVM working directory) | Upload directory (logos), served under `/uploads/**`. The PDF renderer reads logos from here directly (it loads no other files and nothing from the network). The Docker image sets `/app/uploads` (mount the `uploads` volume); the desktop shell sets `<app-data>/files`. |
| `LOAD_DEMO_DATA` | `false` | `true` loads `dummies.sql` (100 customers, 1 420 documents, 234 dunning letters, number-series counters) into a database without customers on startup. Development only: never set it for a real install. |
| `BILLERY_APP_VERSION` | `dev` | The released version of the build, reported by `GET /api/config` (`version`) and shown at the bottom of Einstellungen; the base of a later update check. Set by the image: `release.yml` passes the tag without `v` as the build argument `APP_VERSION` (`backend/Dockerfile`). Local builds, CI scans and the dev server say `dev`. Not to be confused with `BILLERY_VERSION` of the compose files, which picks the image tag. |
| `BILLERY_DEMO` | `false` | Self-host only: `true` runs the instance as a **public demo** (`config/DemoMode`, `billery.demo`). `GET /api/config` answers `demo: true`; the SPA shows the demo banner ("Tour erneut starten") and starts the introductory tour in every new browser session; mail accounts, test mails and mail to customers are refused (409, the SPA hides them). Operating a demo: [`docs/operations/demo.md`](../operations/demo.md). Never set it for a real install. |
| `BILLERY_SUPPORT_EMAIL` | — (no support card) | Self-host only: the address Einstellungen → App & Hilfe → Hilfe offers for questions and bugs ("Feedback & Support", a `mailto:` with version and mode in the subject), e.g. your IT or service provider. Only a plain address is used (no `?`, `&`, `%` or several addresses). The desktop app always offers `support@billery.de` (the only address its window may open); the demo and SaaS each have their own optional feedback form. |
| `BILLERY_DEMO_FEEDBACK_NTFY`, `BILLERY_DEMO_FEEDBACK_NTFY_TOKEN` | — (no feedback) | Demo only (`BILLERY_DEMO=true`, ignored otherwise): the ntfy topic URL (`https`, or `http` to `127.0.0.1` / `localhost`) that the feedback form of the demo sends to (#60, `feedback/DemoFeedback`), and an optional access token for a protected topic. The topic name is a secret: whoever knows it reads the messages. See [`docs/operations/demo.md`](../operations/demo.md#feedback-from-visitors). |
| `BILLERY_UPDATE_CHECK` | `true` | Self-host and desktop: the update notice (#54, `update/UpdateCheck`). Billery asks GitHub at most every 12 hours for the newest release and shows "Billery x.y.z ist verfügbar" and Einstellungen → App & Hilfe → Updates; the request carries no data of the installation, GitHub sees the address it comes from. `false` switches it off for the installation (it cannot be switched on in the app then); users can switch it off in Einstellungen → App & Hilfe → Updates. Never in the demo or a `dev` build; not in SaaS. Updating: [`docs/operations/updating.md`](../operations/updating.md). |

## Desktop shell (set by `app-desktop/src/lib.rs`, not by hand)

| Variable | Notes |
|----------|-------|
| `SPRING_PROFILES_ACTIVE=desktop` | Binds the server to `127.0.0.1` and enables `POST /api/desktop/shutdown`. |
| `DB_URL` | `jdbc:h2:file:<app-data>/database;MODE=MariaDB` |
| `DESKTOP_INSTANCE_ID` | Random per launch; echoed by `GET /api/health` so the shell can tell its own backend from a foreign server on port 8080. |
| `DESKTOP_SHUTDOWN_TOKEN` | Random per launch; required as `X-Shutdown-Token` by `POST /api/desktop/shutdown`. |
