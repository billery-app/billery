# SaaS: tenant lifecycle

> **Audience:** operators of a SaaS deployment (Spring profile `saas`).
> **Scope:** how a tenant is created, how people join, how a tenant is closed and how its data
> is finally removed. For the design see `docs/architecture/multi-tenancy.md`, for the database
> roles [`deployment.md`](./deployment.md#saas-database-roles). The rules behind closing and
> deleting (export window, retention, backups, requests from persons) are in
> [`saas-data-lifecycle.md`](./saas-data-lifecycle.md); what to do when something went wrong is in
> [`saas-incident-response.md`](./saas-incident-response.md).

## Creating a tenant (sign-up)

A signed-in user without a tenant sees the page "Willkommen bei Billery" and creates a company
there (`POST /api/tenants`). In one transaction the backend

1. takes the next tenant id and acts as that tenant (row-level security only lets a tenant's own
   rows through),
2. inserts the `tenant` row (status `ACTIVE`) and makes the user its `OWNER`,
3. gives the tenant its own copy of the default templates (read from tenant 1, which owns the
   seed data of the core migrations).
4. records the acceptance of the terms and the AV-Vertrag (`LEGAL_ACCEPTED` in `tenant_audit`,
   with the versions and the user), when the operator configured them, see below.

Number series and prefixes get their defaults on first use. The owner enters the company details
under Einstellungen → Unternehmen & Konto → Firmendaten. **Tenant 1 is the seed tenant and
must have no members**; never invite anyone to it.

### Terms and AV-Vertrag

With `BILLERY_LEGAL_TERMS_URL` / `_VERSION` and `BILLERY_LEGAL_DPA_URL` / `_VERSION` set
(`deploy/saas/.env.example`), the page shows a required tick box for each, with a link to the
document and its version. The server refuses a sign-up that does not name the current versions
(400, `saas.legalAcceptanceRequired`) and records the acceptance in the same transaction as the
company, so no company exists without one. A URL without a version, or the other way round, stops
the start. Imprint and privacy policy (`BILLERY_LEGAL_IMPRINT_URL`, `_PRIVACY_URL`, which a self-host
or demo can set too) are only linked: on that page, under Einstellungen → App & Hilfe → Impressum & Datenschutz (with terms and AV-Vertrag),
and at the end of the invitation and notice mails.

**Publishing a new version:** put the new text online under a new address (keep the old one: what a
company accepted must stay readable), change the URL and version in `.env` and restart the backend.

- Within the hour, and then hourly until it succeeds, the owners of every active company that has
  neither accepted nor been told get one mail through the system account (`MAIL_*`), recorded as
  `LEGAL_NOTIFIED` (`LegalNoticeMailer`). Without a mail account nothing is sent, and the companies
  are told once one is configured. The job reads across all companies, so it connects as the owner
  of the tables (`DB_MIGRATION_USER`, as the kit sets it), never as the application's login; without
  that user it does not run.
- Its owners see "Neue Vertragsunterlagen" in the app and accept with one click (`POST
  /api/tenant/legal/accept`, owners only, recorded as `LEGAL_ACCEPTED`). Nothing is blocked
  meanwhile: whether a company that does not accept may keep working is a question of the terms,
  not of the application.
- Who accepted which version: the administration log of the company (Einstellungen → Unternehmen & Konto → Team &
  Zugriff), or for all companies:

```sql
SELECT tenant_id, occurred_at, actor_id, details FROM tenant_audit
WHERE action = 'LEGAL_ACCEPTED' ORDER BY tenant_id, occurred_at;
```

### Limits against abuse

Anyone who can sign in can create a company, so sign-up is limited. The limits are checked and
counted in the transaction that creates the company: a refused or failed sign-up counts nothing.

| Limit | Default | Setting | Refused with |
|-------|---------|---------|--------------|
| companies one user owns (closed ones do not count) | 5 | `BILLERY_MAX_COMPANIES_PER_USER` | 409 |
| companies one user creates in 24 hours | 3 | `BILLERY_SIGNUPS_PER_USER_PER_DAY` | 429 |
| companies created from one source IP in 24 hours | 10 | `BILLERY_SIGNUPS_PER_IP` | 429 |
| companies created in the whole system in 24 hours | 100 | `BILLERY_SIGNUPS_PER_DAY` | 429, logged as error |

`0` switches a limit off. The answers carry a German message for the user. The 24-hour counts
live in `daily_quota` (`DailyQuota`, quota `signup`): user ids, `all` for the system, a SHA-256 of
the source IP; rows go when their window has passed. To let someone through early, delete their
row: `DELETE FROM daily_quota WHERE quota = 'signup' AND scope = 'user' AND quota_key = '<user id>';`.

**The source IP** is the client address the backend sees. Behind the reverse proxy that is the
first address of `X-Forwarded-For` (`server.forward-headers-strategy=framework`), so the proxy
**must overwrite** that header with the address it received the request from. Caddy (the kit's
`proxy` profile) does that by default; nginx needs `proxy_set_header X-Forwarded-For $remote_addr;`
(not `$proxy_add_x_forwarded_for`, which keeps what the client sent). Many people behind one
office or carrier NAT share an IP: raise `BILLERY_SIGNUPS_PER_IP` if real users hit it.

**Monitoring:** every refusal counts in `billery_quota_refused_total{quota, scope}`. The alert
`BilleryAbuseLimitReached` (critical) fires when a system-wide limit refused anything,
`BilleryAbuseSuspected` (warning) on more than 10 refusals per scope within an hour
(`deploy/saas/monitoring/alerts.yml`).

### Before opening public sign-up

Today the users come from the identity provider the operator controls. Before anybody on the
internet can register there (self-registration, Google and the like):

1. The provider is configured as in
   [`saas-identity-provider.md`](./saas-identity-provider.md#open-sign-up): verified e-mail,
   bot protection, a policy for disposable addresses.
2. The limits above and the invitation mail limits are set for the expected traffic, and the
   request limits (`BILLERY_LIMITS_*`) are on.
3. The proxy overwrites `X-Forwarded-For` (see above), so the limits per source cannot be
   dodged with a forged header.
4. Prometheus scrapes the backend and the alerts `BilleryAbuseLimitReached` and
   `BilleryAbuseSuspected` reach a person ([`ops-gotchas.md`](./ops-gotchas.md)).
5. The data lifecycle and incident procedures are in place
   ([`saas-data-lifecycle.md`](./saas-data-lifecycle.md),
   [`saas-incident-response.md`](./saas-incident-response.md)).

## Joining a tenant (invitations)

Owners and admins invite an **e-mail address** with a role (Einstellungen → Unternehmen & Konto → Team & Zugriff,
`POST /api/tenant/invitations`). With the `MAIL_*` settings and `BILLERY_PUBLIC_URL` the invited address gets a mail
(`InvitationMailer`: company, role, who invited, the address from `BILLERY_PUBLIC_URL`, the
expiry; limits in 24 hours: 50 mails per inviting user, 5 per recipient, `BILLERY_INVITATION_MAILS_PER_IP` (100) per source IP, `BILLERY_INVITATION_MAILS_PER_DAY` for the system, counted in `daily_quota` like the sign-up limits above); without them, or when the SMTP server refuses, the invitation is stored all the same and the
inviting user is told that nobody was mailed. The mail carries no token: the invited person signs in
with that address and accepts, on the welcome page if they have no company yet, otherwise under
"Einladungen" in the account menu (`POST /api/invitations/{id}/accept`).
Only the **verified** address stored with their user matches, never an unverified claim of a token.
Each tenant can have one open invitation per address. After 14 days it expires and you can invite
the address again with any role you may assign. The same mail limits apply.
For closed registration an optional adapter can prepare the account before Billery sends mail.
If the account is disabled or setup fails, resolve the reported problem, withdraw the invitation
and invite the address again
([`saas-identity-provider.md`](./saas-identity-provider.md#closed-registration-accounts-for-invited-addresses-zitadel)).

Who may do what: an owner manages every role, an admin only bookkeepers, tax advisers and readers (hand out,
change, remove). Anyone may leave a tenant. The last owner can neither leave, be demoted nor be
removed. Tax advisers and readers only read. Owners, administrators and bookkeepers write documents. Only owners and administrators manage company settings, the profile and shared templates.

## Mail to customers

Each company sends its invoices and offers through **its own** mail accounts (Einstellungen → E-Mail-Versand →
Absenderkonten, owners and administrators); the operator's `MAIL_*` account is never used for
them. The passwords are encrypted with `BILLERY_SECRETS_KEY`. In SaaS a company account may only
name a public mail server on port 25, 465, 587 or 2525 with an encrypted connection
(`MailHostPolicy`). A company may send `BILLERY_CUSTOMER_MAILS_PER_DAY` mails to customers in 24
hours (default 200; refusals count in `billery_quota_refused_total{quota="customer_mail"}`). A
company that needs more, for example a larger one, gets its own limit from the operator; the
application cannot change it (its database role may update only the lifecycle columns of the
tenant row):

```sql
UPDATE tenant SET mail_daily_limit = 1000 WHERE id = 42;   -- own limit
UPDATE tenant SET mail_daily_limit = NULL WHERE id = 42;   -- back to the default
```

## Administration log

Every invitation, acceptance and withdrawal, role change, removal and departure, the sign-up, the
acceptance of the terms and the AV-Vertrag and the notices about new versions, the
closing and every GoBD export (the request before any data goes out, then its refusal or result) are written to `tenant_audit` with the time, the acting user and the address and role
concerned, in the same transaction as the change (`TenantAuditLog`). Owners and administrators see
the newest 200 entries in Einstellungen → Unternehmen & Konto → Team & Zugriff (`GET /api/tenant/audit`). The application
can only add and read entries; they stay as long as the tenant's data and go with `purge_tenant`.
Sign-ins are not in it: they go to `sign_in_log`, which only the operator reads (no monitoring of
members through the application; [`saas-incident-response.md`](./saas-incident-response.md)). What
an operator does directly in the database is in neither.

## Closing a tenant

The owner closes the company in the app (`POST /api/tenant/close`), or the operator sets the
status by hand:

```sql
UPDATE tenant SET status = 'SUSPENDED' WHERE id = 42;   -- e.g. unpaid, abuse; reversible
UPDATE tenant SET status = 'ACTIVE', closed_at = NULL WHERE id = 42;   -- reopen
```

A `CLOSED` or `SUSPENDED` tenant keeps all its data. The API remains **read-only**. Changes to
company data, including imports, return 403. Owners can still download the company export
without a password (`GET /api/company/export`) or with one (`POST /api/company/export`).
All roles except READER can use the GoBD export (`GET /api/export/gobd`). Members can read,
send feedback (`POST /api/feedback`) and leave unless they are the last owner. New members
cannot join. Only the operator can reopen the company.

## Removing the data

A closed tenant is **not** deleted at once: its owner gets an export window first (90 days by
default), because issued invoices have to be kept for years (in Germany eight years, § 147 AO) and
after the purge that duty is fulfilled by the customer's own GoBD export. The policy, the check
for tenants whose window has passed and the register of purges are in
[`saas-data-lifecycle.md`](./saas-data-lifecycle.md#closing-a-company); follow the procedure there.
The purge itself:

```sql
-- as the migration / owner role, never as the application role
SELECT purge_tenant(42);
```

`purge_tenant` acts as that tenant, breaks the circular references between invoices, periods and
payments, deletes the rows of every tenant table in dependency order and finally the tenant. It
refuses tenant 1. It is not granted to the application role, and the application role has no
`DELETE` on `tenant`. The user accounts (`app_user`, `user_identity`) are kept, because a user may
belong to other tenants. To remove users who belong to no tenant any more:

```sql
DELETE FROM app_user u
 WHERE u.created_at < CURRENT_TIMESTAMP - INTERVAL '30 days'
   AND NOT EXISTS (SELECT 1 FROM tenant_member m WHERE m.user_id = u.id)
   AND NOT EXISTS (SELECT 1 FROM tenant_audit a WHERE a.actor_id = u.id)
   AND NOT EXISTS (SELECT 1 FROM tenant_invitation i WHERE i.invited_by = u.id);
```

(this also removes their identity links; run it as the migration role). It spares accounts younger
than 30 days, which may not have created a company yet, and accounts that another company's
administration log or invitations still name: the database refuses to delete those, so a statement
without the last two conditions fails as a whole. How such an account is anonymised on the person's
request: [`saas-data-lifecycle.md`](./saas-data-lifecycle.md#accounts-and-requests-from-persons).

Uploaded files (logos) live under the tenant id: a directory `<upload dir>/<tenant id>/`, or the
prefix `<tenant id>/` in the bucket with `BILLERY_FILES_STORE=s3`. `purge_tenant` does not touch
them, so remove them in the same step:

```bash
rm -r /app/uploads/42      # the tenant id, below BILLERY_FILES_DIR / FILES_PATH
# BILLERY_FILES_STORE=s3: the prefix in the bucket, with the store's own tools, for example
aws s3 rm "s3://<bucket>/42/" --recursive --endpoint-url "<BILLERY_FILES_S3_ENDPOINT>"
```

Backups still contain purged data until they expire (`KEEP` and `BACKUP_S3_KEEP_DAYS`, default
30 days at the storage), and a restore brings a purged tenant back; the
[purge register](./saas-data-lifecycle.md#the-purge-register) is how it gets purged again.

## Tested

`TenantPurgeTest` builds a tenant with documents, items, periods, payments and a reversal, purges
it and checks that nothing is left, that another tenant is untouched and that the application role
cannot purge. `SaasApiTest` covers sign-up, the invitation flow, the role rules, the last owner,
leaving, and the read-only closed tenant; it also suspends a tenant by SQL (read-only at once, the
export still works) and reopens it.
