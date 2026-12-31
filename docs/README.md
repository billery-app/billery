# Billery Documentation

Developer documentation for **Billery**, a self-hosted
German invoice management system with a block-based template editor.

For end users, see the [user guide](https://billery.de/hilfe/). Update
[`user-docs/`](../user-docs/) in the same PR as any user-facing change.
Keep developer and operator material here in `docs/`.

## User guide publishing

Use `user-docs/de/<id>.md` with a stable unique slug as both filename stem and
`id`. Add flat YAML frontmatter with `title`, `description`, `section` and numeric
`order` alongside `id`. Use relative Markdown links and keep images under the
language's `assets/` directory. Leave `en/` empty until it mirrors all German
IDs and filenames. Run `npx vitest run src/userDocs.spec.ts` from `frontend/`.

Before releasing the app links, verify that billery-landing serves the guide
at `/hilfe/` and renders [the printable template](operations/verfahrensdokumentation.md)
at `/hilfe/verfahrensdokumentation/`. Both locales use German until publication
of `/en/help/`.

## Contributing

The checks before a push, the architecture rules that are easy to get
wrong and the documentation policy live in [`AGENTS.md`](../AGENTS.md) at
the repo root; the commands in detail in [`guides/testing.md`](./guides/testing.md).
How to contribute (checks, code-owner review, license) is in
[`CONTRIBUTING.md`](../CONTRIBUTING.md).

## Contents

| Section | Files |
|---------|-------|
| [`architecture/`](./architecture/) | [`overview.md`](./architecture/overview.md) → [`backend.md`](./architecture/backend.md) → [`frontend.md`](./architecture/frontend.md) → [`data-model.md`](./architecture/data-model.md) → [`template-system.md`](./architecture/template-system.md) → [`document-pipeline.md`](./architecture/document-pipeline.md) → [`recurring-invoices.md`](./architecture/recurring-invoices.md) (series of drafts, #71) → [`multi-tenancy.md`](./architecture/multi-tenancy.md) (design for the SaaS profile) → [`threat-model.md`](./architecture/threat-model.md) (assets, actors, threats, gaps) |
| [`guides/`](./guides/) | [`getting-started.md`](./guides/getting-started.md), [`testing.md`](./guides/testing.md), [`extending.md`](./guides/extending.md), [`desktop.md`](./guides/desktop.md) |
| [`reference/`](./reference/) | [`editor.md`](./reference/editor.md), [`block-types.md`](./reference/block-types.md), [`variables.md`](./reference/variables.md), [`document-types.md`](./reference/document-types.md), [`env-vars.md`](./reference/env-vars.md), [`error-responses.md`](./reference/error-responses.md) (status codes and error codes), [`company-export.md`](./reference/company-export.md) (the format of the company export) |
| [`operations/`](./operations/) | [`deployment.md`](./operations/deployment.md), [`ops-gotchas.md`](./operations/ops-gotchas.md), [`backup-restore.md`](./operations/backup-restore.md), [`updating.md`](./operations/updating.md) (the update notice and how to update self-host and desktop safely), [`saas-tenant-lifecycle.md`](./operations/saas-tenant-lifecycle.md) (SaaS: sign-up, invitations, closing, purge), [`saas-data-lifecycle.md`](./operations/saas-data-lifecycle.md) (SaaS: what is stored, who reaches it, export window, deletion, backups, requests from persons), [`saas-incident-response.md`](./operations/saas-incident-response.md) (SaaS: containing, evidence, notifying, recovering), [`saas-identity-provider.md`](./operations/saas-identity-provider.md) (SaaS: provider settings and how to exchange it), [`supply-chain.md`](./operations/supply-chain.md) (vulnerability scanning, severity policy, SBOMs, what a release contains), [`ci.md`](./operations/ci.md) (what the GitHub Actions workflows run and when, beyond what the YAML says), [`saas-deployment.md`](./operations/saas-deployment.md) (SaaS on a server: kit, provider, check script, backup, troubleshooting), [`demo.md`](./operations/demo.md) (a public demo instance: `BILLERY_DEMO`, nightly reset, limits), [`verfahrensdokumentation.md`](./operations/verfahrensdokumentation.md) (GoBD, German, for the business and its tax auditor) |

A new contributor should read `architecture/overview.md`, then
`guides/getting-started.md`, then `AGENTS.md`.

Generated references are not duplicated here: the class/package
index is the Doxygen output, the REST API is the Swagger UI, and the
CI behaviour is defined by `.github/workflows/*.yml`.

## Source-of-truth files

| Fact | Where the code is |
|------|-------------------|
| Versions (Spring Boot, Vue, JUnit, Vite, etc.) | `backend/pom.xml`, `frontend/package.json` |
| Controllers and their paths | `backend/src/main/java/de/billery/api/controller/` |
| Database schema | `backend/src/main/resources/db/migration/` (PostgreSQL, Flyway) + both `scheme-h2.sql` files |
| Block types and their fields | `frontend/src/utils/template/blockRegistry.ts` |
| Variable registry | `frontend/src/utils/template/variableRegistry.ts` |
| Document type strategy | `backend/src/main/java/de/billery/document/` |
| Environment variables | `backend/src/main/java/de/billery/db/Database.java`, `config/AppConfig.java`, `mail/MailSettings.java`, `backend/env.example` |
| CI workflows | `.github/workflows/*.yml` |
| Docker topology | `docker-compose.yml` (root) + `backend/docker-compose.yml` |

When in doubt, the code wins.
