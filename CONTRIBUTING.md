# Contributing to Billery

Ideas, bug reports and pull requests are welcome. Billery handles invoices, so it has to follow
GoBD and German tax rules, and in the SaaS mode it keeps the companies' data apart. Because of
that, every change goes through review and a set of required checks. This page says what a pull
request needs before it can be merged.

**Security problems are never reported in an issue or a pull request.** Report them privately as
described in [`SECURITY.md`](./SECURITY.md).

## Before you start

- For anything bigger than a small fix, open an issue first and describe what you plan. A change
  that does not fit the GoBD rules or the architecture is cheaper to discuss before it is written.
  Pick the matching [issue template](./.github/ISSUE_TEMPLATE):
  - **Bug:** the incorrect behaviour, the expected behaviour and how to check the fix.
  - **Feature (specified):** problem and goal, new or changed behaviour, testable acceptance criteria, out of
    scope and a test plan.
  - **[Maintenance](./.github/ISSUE_TEMPLATE/maintenance.yml)** covers any engineering work
    that preserves observable product behaviour, including refactoring, TypeScript and typing,
    code organisation, technical debt, tests, build and CI, developer tooling, dependencies
    and internal configuration. Use the same form for refactors.
  - **Idea:** free text, to explore. It is not implemented as it stands; once worked out, it
    becomes a feature issue.

  The complete Maintenance form identifies the kind without a GitHub label. For a task
  without an issue, use `billery-tdd start --kind maintenance --request "…"` with four filled
  headings in order: Technical goal, Technical scope, Behaviour to preserve, Technical verification.
  Describe what stays the same and how to check it. The intake rejects incomplete or conflicting
  specifications. The [local workflow](./docs/operations/ci.md#test-first) requires a separate
  installation from the versioned source in `agent-playbook`.
- Read [`AGENTS.md`](./AGENTS.md), even if you are not an agent. It lists the parts of the
  architecture that are easy to get wrong: transactions, money as `BigDecimal`, the two migration
  systems, the invoice lifecycle and the parity between the editor and the PDF renderers. The
  [`docs/`](./docs/README.md) tree describes the rest.

## Making the change

- Branch from `main` and open the pull request against `main`.
- Run the checks locally first. CI should confirm your work, not find the problems:

  ```bash
  cd backend && mvn spotless:apply && mvn verify    # tests, formatting, PMD
  cd frontend && npm run lint && npm run typecheck && npm run test:run && npm run build
  ```

  For changes to the SaaS code, the schema or the database layer, also run the suite against a
  throwaway PostgreSQL (`POSTGRES_TEST_URL`, `mvn -Psaas verify`). See
  [`docs/guides/testing.md`](./docs/guides/testing.md).
- Add tests. A check that refuses something also needs a test showing that valid input still
  passes, with a realistic input. If existing tests fail after your change and you edit them to
  fit, first decide whether the change or the test is wrong.
- **Exercise the change in the running app**, not only in unit tests: use the affected feature and
  the ones next to it. A change that touches every request or response (filters, headers, error
  handling, configuration, dependencies) can break any screen, so check the main flows (PDF
  preview and download, import and export, saving a document). A green CI only proves what the
  tests cover.
- Look for what the change can break outside the diff: search for callers and consumers (frontend,
  desktop shell, tests, docs).
- State in the pull request what was verified and what was not.
- Update the documentation in the same pull request when your change alters a documented fact
  (commands, environment variables, architecture). Stale docs are treated as a bug.
- Keep pull requests focused, and push your fixes for one review round together. Each push
  restarts every workflow, and the project's Actions minutes are limited
  ([CI budget](./docs/operations/ci.md#ci-budget)).

## What a pull request needs before merging

- The maintainer verifies the exact head commit through the [test-first workflow](./docs/operations/ci.md#test-first).
  For a behaviour change, include a regression test that fails on the original code and passes
  with your fix. Describe how to reproduce both results. A new commit needs fresh verification.
  Contributors do not need a local T3 installation or permission to write commit statuses.
- **Required checks:** build and tests (H2, PostgreSQL, SaaS), XRechnung validation, frontend
  tests, the end-to-end smoke test, dependency scan, SAST and secret scan. A job that does not
  apply to your change skips itself and counts as passed.
- **Workflows of pull requests from forks run only after a maintainer approves them.** This keeps
  untrusted code away from the runners. Until a maintainer starts them, the checks show as
  pending.
- **An approving review by a code owner** ([`.github/CODEOWNERS`](./.github/CODEOWNERS)). A new
  push dismisses the approval, so the reviewed state is the state that gets merged. Review threads
  must be resolved.
- Changes to the paths listed separately in `CODEOWNERS` get a closer review and may take
  longer. These are tenant isolation and authentication, migrations, security headers, uploads,
  PDF rendering, imports, backups, workflows, images and deployment.

## License

Billery is licensed under the [AGPL-3.0](./LICENSE). By opening a pull request, you agree that your
contribution is licensed under the same terms. There is no separate contributor agreement.
