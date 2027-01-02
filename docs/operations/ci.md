# CI (GitHub Actions)

The workflows in `.github/workflows/` are the source of truth; this page explains what is not obvious from them. Non-obvious points:

- `maven.yml`: `mvn verify` (tests, JaCoCo, Spotless check, PMD check), a `postgres` job that runs the whole backend suite against a PostgreSQL service container (`POSTGRES_TEST_URL`) **only when the self-host schema, its migrations, demo data or the database bootstrap change** (everything else on PostgreSQL is covered by the next job), a `saas` job that runs the whole suite with `-Psaas` on PostgreSQL (plus a SeaweedFS container as S3-compatible store, `S3_TEST_URL`), a step that fails the `build` job if the self-host JAR contains SaaS code or Spring Security (pull requests run these checks for any base branch), and an `xrechnung` job that validates generated XRechnungs with the KoSIT validator (`scripts/fetch-kosit-validator.sh`, official release, checksummed) (only when e-invoice, PDF, VAT code or the validator change). The `backend-changes` job decides; a push to `main` after a merge runs only `build`.
- `frontend.yml`: `npm ci`, `npm run lint`, both type checks, `npm run test:run`, `npm run build` (job `frontend-test`). `maven.yml` and `frontend.yml` start on **every** pull request, deliberately without a `paths` filter on `pull_request`: they are meant to be required status checks, and a required check that never starts leaves the PR waiting forever (the `push` trigger keeps its filter). Instead `maven.yml` has a `backend-changes` job, and `frontend-test` / `e2e-smoke` / `dependency-scan` check the changed files in their first step and skip the rest (one billed job instead of two); a job skipped by its condition, or one whose steps are skipped, counts as passed. E2E ignores tests, unit specs and Markdown; the dependency scan runs for manifests and lockfiles, the image scans for Dockerfiles and the dependencies that go into an image; `saas-stack` runs only for the kit, the Dockerfile, `pom.xml`, the SaaS code and migrations (weekly on `main`). Keep the patterns of these jobs in step with what a workflow really tests. The filters of `backend-changes` name packages; `CiPathFiltersTest` (backend) evaluates them against real files and fails when a moved package would stop the PostgreSQL or KoSIT job (Prüfbericht F8, 12.2026: `data/Database…`, `xmlgenerator/`, `service/` had moved to `db/`, `einvoice/`, `document/`). **Actions minutes are limited:** every pull-request workflow has `concurrency` with `cancel-in-progress` for pull requests, SAST, Gitleaks, E2E and the security scan do not run again on `main` after the merge (SAST and Gitleaks scan `main` weekly instead, for direct pushes), Pages deploys weekly, Dependabot proposes monthly. Push fixes to a pull request in one go, not one push per review comment. **Rules for agents:** see *CI budget* below.
- `e2e.yml` (job `e2e-smoke`): packages the app like `backend/Dockerfile` (built SPA inside the `-Pdesktop` JAR), starts it on an empty in-memory H2 and runs the Playwright suite in `frontend/e2e/` (`npm run test:e2e`, `E2E_BASE_URL`). It fails on console errors, CSP violations and `/api` responses >= 400, so header or filter changes that break a screen show up here; a new screen should get a step in `smoke.spec.js`, a new write flow one in `flows.spec.js` (core flows through the forms: issue, payments, mail through a Mailpit the workflow starts, cancel, GoBD export, a recurring series set up and deleted, offer; it leaves issued documents behind, so never run it against real data). Starts on every pull request, no `paths` filter (its first step skips the rest when nothing of the product changed: tests, unit specs and Markdown do not count, the smoke suite itself does); no run on `main` after the merge.
- `security.yml` (jobs `dependency-scan`, `image-scan (backend|frontend)`): Trivy over the manifests and lockfiles and over the two Docker images; fails on HIGH or CRITICAL **with a fix**, the weekly run writes the full report to the job summary. Accepted findings go into `.trivyignore` with a reason and an expiry date. `release.yml` (tag `v*.*.*`) runs `mvn verify`, builds and scans the image (a finding blocks the release), pushes **two images** to **GHCR** (`ghcr.io/billery-app/billery` self-host and `ghcr.io/billery-app/billery-saas`, private packages; tags `1.2.3`, `1.2`, `latest`, a hyphenated tag only its own). `backend/Dockerfile` builds both (`--build-arg MAVEN_PROFILES=saas SPRING_PROFILE=saas` for the SaaS one, which has the Spring profile `saas` built in: a SaaS JAR without it would run without authentication); `scripts/check-image-variant.sh` checks each image is the variant it claims to be and creates a **GitHub** release with the JAR, CycloneDX SBOMs, the scan report, the image digest and checksums. The `build` job has a read-only token; `publish` pushes the very image that was scanned. Policy and workflow: `docs/operations/supply-chain.md`. Java 25 and Node 24 are the one version everywhere (pom, workflows, Dockerfiles, desktop runtime).
- `gitleaks.yml`: The checkout fetches the full history (`fetch-depth: 0`). Gitleaks uses `--log-opts="--full-history HEAD"` to scan all commits reachable from the checked-out commit, including merged branches and secrets later removed. Secrets confined to unrelated unmerged branches cannot fail a pull request. The weekly scan covers the full history of `main`.
- `pr-sast.yml`: `semgrep scan --config auto --error` over the whole repo; exclusions in `.semgrepignore`. Two rules are excluded on purpose (action version tags, Dependabot cooldown). Reviewed `v-html` uses carry a `nosemgrep` comment with the **full** rule id (`...avoid-v-html.avoid-v-html`).
- **Review policy (ruleset `main`):** a pull request needs the required checks, one approving review of a code owner (`.github/CODEOWNERS`: the maintainer, security-relevant paths listed on their own), a new push dismisses the approval, the last push must be approved by someone other than its author, and review threads must be resolved. Administrators may bypass only when merging a pull request (no direct push to `main`): that is how the maintainer merges their own and agents' pull requests (residual risk G10 in `docs/architecture/threat-model.md`). Workflows of fork pull requests run only after approval; no workflow uses `pull_request_target`. A new security-relevant path goes into `CODEOWNERS`. Contributor guide: `CONTRIBUTING.md`.
- `llm-review.yml`: advisory LLM security review of pull requests (one edited comment, never a required check). It runs only when the actor is the maintainer named in the workflow (`REVIEWER_LOGIN`), the PR comes from the same repository and the head commit has a verified signature by that author; the diff (minus lockfiles, demo data, generated files, docs) goes to `<LLM_ENDPOINT>/chat/completions` (`LLM_ENDPOINT` is a repository variable holding the base URL of an OpenAI-compatible API, default GitHub Models API) with the secret `LLM_API_TOKEN`. The PR content is untrusted: it only travels through files and env vars, the model has no tools.

## Test-first

The [Billery quality gate](https://github.com/billery-app/billery/rules/29982161) applies to
the default branch, including administrators. It requires the nine existing Actions checks,
`backend-changes` (which decides which backend jobs run) and the commit status
`billery/test-first`. The review bypass in `main` does not bypass this separate ruleset.
The maintainer's T3 host publishes test-first evidence. Only the verified Dependabot
updates described below can receive an N/A status from Actions. There is no automatic issue selection, push or merge.

1. Start the selected issue with `billery-tdd start 152` (example) or pass a task with
   `billery-tdd start --kind bug --request "…"` (or `--kind feature` or `--kind maintenance`). The local `billery-issue`
   workflow starts on the fetched `origin/main` in a new worktree. Track the run with
   `t3 workflow show RUN --json`. Before any test design, the intake requires every task to be
   classified, also with `--head`:
   - For [issues](../../.github/ISSUE_TEMPLATE), use the label `bug` or type Bug for incorrect behaviour
     and the label `enhancement` or type Feature for new or changed behaviour. A complete feature or
     maintenance form also identifies the kind without a GitHub label. A title alone is insufficient.
   - Use [Maintenance](../../.github/ISSUE_TEMPLATE/maintenance.yml) for all engineering work
     that preserves observable product behaviour, including refactoring, TypeScript and typing,
     code organisation, technical debt, tests, build and CI, developer tooling, dependencies
     and internal configuration. There is no separate refactor kind.
     For `billery-tdd start --kind maintenance --request "…"`, supply the four form headings
     in order, each followed by its answer: `### Technical goal`, `### Technical scope`,
     `### Behaviour to preserve`, `### Technical verification`. Specify what stays unchanged
     and how to verify it. Maintenance requires no feature acceptance criteria.
   - A task without an issue needs `--kind`; `kind` is the field in the workflow input.
   - A feature needs every required section of the feature form filled in, as headings in the
     issue or the `--request` text (`N/A` only under "Out of scope").
   - Ideas are refused; work them out as a feature first.
   - Intake rejects unknown kinds, incomplete specifications and conflicts between labels,
     types, titles, markers or headings.

   The check is local to this workflow on the maintainer's host: it does not judge the content,
   and other hosts or tools are not covered by it.
2. Opus designs the tests. The controller runs focused Vitest or JUnit cases and records the
   failed assertions. Astra reviews the tests, then implements in a fresh context. Opus reviews
   the code in another context. Gemini Neon via AGY may cover one side on provider failure.
   The controller checks the actual models, freezes the tests and repeats the focused checks
   before and after review. It also runs the affected frontend, backend and desktop checks.
3. Use green characterization tests for refactors. Record a manual plan for presentation or
   documentation changes. Without a red test, changes outside the documentation, text,
   translation and stylesheet allowlist need an explicit exception in T3.
4. Inspect `billery-tdd verify RUN`. For an authorized publication, commit the exact reviewed
   tree as one commit on its tested base in the reported worktree. Push that branch, then run
   `billery-tdd publish RUN FULL_HEAD_SHA` on the same host. It checks the remote commit
   and binds the run to that SHA. A changed head requires another run. A rehearsal cannot
   publish. Keep the worktree and execution records until publication.
5. To verify an existing trusted Billery branch, supply its full SHA with `--head` and an
   issue or a task with `--kind`. The workflow reviews the existing diff without editing it. The status
   identifies retrospective checks. Review external contributions first in isolation. Only
   run trusted code locally, on a branch in the Billery repository.

The versioned source for `billery-tdd` and the workflow lives in `agent-playbook`.
Maintenance support requires a separate installation on the T3 host. Checking out Billery
does not update the local workflow.

The local CLI, workflow and execution records live on the maintainer's host. If it is offline,
checks requiring T3 stay outstanding. GitHub enforces the status name without a dedicated GitHub App.
Anyone able to write commit statuses could imitate it. Restrict write access accordingly.

### Dependabot patch updates

`dependabot-test-first.yml` evaluates successful pull request workflow completions for
same-repository Dependabot frontend branches. Each evaluation takes one short Linux job
(typically one billed minute, up to six evaluations per update). The existing CI jobs run
PR code and cannot safely hold the status writer. The new job checks out the default branch
without stored credentials and runs `.github/scripts/dependabot-na-gate.mjs`. It reads PR
data through REST and never builds, installs or runs anything from the PR.

An open, ready Dependabot PR against the default branch must contain one GitHub-signed
Dependabot commit. The comparison uses its parent as the merge base even if the default
branch has advanced. Only grouped or individual patch increases in existing frontend npm
dependencies and devDependencies qualify. Both package.json and package-lock.json must
change in the repository's standard JSON format. The v3 lock root must match, and changed
packages must update their patch version, npm registry tarball URL and SHA-512 integrity.
A patched package may also change an existing exact `dependencies` pin if exactly one
copy is visible along its npm lookup path and both pins match that copy's old and new
versions. The evaluator validates each package patch independently before checking pins,
so cycles are allowed. Shadowed copies block publication even if both versions match.
Dependency keys, ranges and peer dependencies must stay unchanged within each package.
Other ecosystems, package additions, changes to metadata or scripts and incomplete evidence
leave the regular T3 gate in place.

For the same PR and head, the script requires successful runs from the six workflow paths
listed above (Maven, frontend, E2E, security, PR SAST and Gitleaks). All expected jobs must
succeed, including dependency-scan and all three image scans. Only Maven's build, postgres,
saas and xrechnung must be skipped because backend-changes found no backend input.
The job rechecks the PR and reads the head's status history before publishing. Any existing
`billery/test-first` status blocks publication, including pending and failed T3 runs.
Evaluations serialize per PR. GitHub has no atomic status reservation, so avoid starting T3
publication concurrently. A successful evaluation job can also mean no write. Check its log.

**Live verification after deployment.** For an existing eligible PR, open Actions → Dependabot
test-first evaluation → Run workflow, select the default branch and enter the PR number in
`pr`. For a new update, observe the automatic evaluation after the last applicable CI run.
Match the logged head and CI run IDs to the PR. Confirm one successful `billery/test-first`
status on that exact SHA with an English N/A description and a link back to the evaluation.
Repeat the dispatch and confirm no duplicate. Check an unsupported PR and a head with T3
evidence for no writes. Confirm that required checks, reviews and branch protections remain
in force. The maintainer reviews and merges manually.

## CI budget

Actions minutes are limited. A pull request run costs roughly 15–40 runner minutes (every job is
rounded up to a whole minute), and agents that push often use them up quickly. So:

- **Fewer, larger pull requests.** Bundle related work instead of one pull request per small step.
  Run the checks locally first (`mvn verify`, `mvn -Psaas verify` against a throwaway PostgreSQL,
  `npm run test:run`, KoSIT / veraPDF where relevant), so CI confirms instead of discovering.
- **One push per review round.** Collect every fix (review comments, CI failures) and push once;
  every push restarts all workflows of the pull request.
- **No blind re-runs.** Read the failing log first. Re-run only a single failed job, and only when
  the log shows an outside cause (a mirror or registry that did not answer); never re-run a whole
  workflow "to see". A cause that persists gets a fix in the workflow, not a second re-run.
- **Dependabot:** ask for rebases only once the fix they need is on `main`, and handle several
  dependency pull requests in one go.
- **Before adding a job or widening a trigger,** say what it costs per run and why the existing
  jobs do not cover it; prefer the weekly schedule for slow checks that rarely find anything.
- **Every job has `timeout-minutes`** (about three to four times its usual duration), so a hung
  job ends instead of running for GitHub's default six hours; a new job gets one too.
- **When the budget is used up,** say so instead of pushing more; work continues locally.
  Usage: the organisation's Settings → Billing and licensing → Usage.
