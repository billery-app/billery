// @vitest-environment node -- exercises a Node script of the CI, no DOM
import { execFile } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, readFileSync } from 'node:fs'
import { createServer } from 'node:http'
import type { AddressInfo } from 'node:net'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

/**
 * The Dependabot N/A gate (`.github/scripts/dependabot-na-gate.mjs`, started by the trusted
 * default-branch workflow `.github/workflows/dependabot-test-first.yml`) publishes the commit status
 * `billery/test-first` as an English "N/A" success, and only for a verified dependency-only
 * Dependabot pull request whose applicable CI passed on the same head. Everything else keeps the
 * normal T3 gate: the script writes nothing and resolves.
 *
 * Contract exercised here, offline, through the real entry points:
 * - `export async function main({ env, fetch })`: `fetch` replaces the global fetch for every
 *   GitHub REST call; `env` carries `GITHUB_REPOSITORY`, `GITHUB_RUN_ID`, `GITHUB_SERVER_URL`,
 *   `GITHUB_API_URL`, `GITHUB_TOKEN`, `GITHUB_EVENT_NAME`, `GITHUB_REF`, `PR_NUMBER` and, for a
 *   `workflow_run` event, `HEAD_SHA` (the head the finished CI run belongs to). The workflow wires
 *   exactly these (`DependabotNaGateWorkflowTest`).
 * - `node .github/scripts/dependabot-na-gate.mjs`, as the workflow runs it, calls `main` with
 *   `process.env` and the global fetch.
 * - The fake API below serves the standard REST endpoints (repository, pull request, its commits
 *   and files, file contents at a ref, blobs, compare, commit statuses, workflow runs and their
 *   jobs). Changed files come without `patch`: the gate compares the complete files. Every
 *   non-GET request counts as a write.
 * Expected jobs and skips are hardcoded from the workflows of this repository, independently of
 * the implementation, and checked against those workflow files.
 */
const ROOT = resolve(process.cwd(), '..')
const SCRIPT = resolve(ROOT, '.github/scripts/dependabot-na-gate.mjs')
const REPO = 'billery-app/billery'
const API = `https://api.github.com/repos/${REPO}`
const HEAD = 'a'.repeat(40)
const BASE = 'b'.repeat(40)
const RACED = 'c'.repeat(40)
const RUN_ID = '4242'

type Json = Record<string, unknown>
type Main = (args: { env: Record<string, string>, fetch: typeof fetch }) => Promise<unknown>
interface Write { method: string, url: string, body: Json }
interface FileChange { path: string, base: string | null, head: string | null }
interface Job { name: string, conclusion: string }
interface Run { path: string, name: string, conclusion: string, headSha: string, jobs: Job[] }

/** Loads the real entry point; fails with an assertion while it does not exist. */
async function loadMain(): Promise<Main> {
  expect(existsSync(SCRIPT), `${SCRIPT} exists`).toBe(true)
  const mod = (await import(/* @vite-ignore */ SCRIPT)) as { main?: unknown }
  expect(typeof mod.main, 'exported main').toBe('function')
  return mod.main as Main
}

const json = (value: unknown): string => JSON.stringify(value, null, 2) + '\n'
/** The git blob id of a text, as GitHub reports it. */
const blobSha = (text: string): string =>
  createHash('sha1').update(`blob ${Buffer.byteLength(text)}\0`).update(text).digest('hex')
/** An npm integrity value in the real format (sha512, base64, 88 characters). */
const integrity = (name: string, version: string): string =>
  'sha512-' + createHash('sha512').update(`${name}@${version}`).digest('base64')

/** frontend/package.json before and after the #211 pattern: grouped npm patch updates. */
function manifest(vue: string, vitest: string, scripts: Json = { dev: 'vite', test: 'vitest' }): string {
  return json({
    name: 'billery-frontend', version: '0.6.2', private: true, type: 'module', scripts,
    dependencies: { vue }, devDependencies: { vitest }
  })
}

/** One lockfile package entry as npm writes it. */
const lockPackage = (name: string, version: string, extra: Json = {}): Json => ({
  version,
  resolved: `https://registry.npmjs.org/${name}/-/${name}-${version}.tgz`,
  integrity: integrity(name, version),
  license: 'MIT',
  ...extra
})

/** frontend/package-lock.json (lockfile v3) whose root entry mirrors the manifest. */
function lockfile(root: [string, string], vue: Json, vitest: Json): string {
  return json({
    name: 'billery-frontend', version: '0.6.2', lockfileVersion: 3, requires: true,
    packages: {
      '': {
        name: 'billery-frontend', version: '0.6.2',
        dependencies: { vue: root[0] }, devDependencies: { vitest: root[1] }
      },
      'node_modules/vitest': vitest,
      'node_modules/vue': vue
    }
  })
}

const HEAD_ROOT: [string, string] = ['^3.5.14', '^3.1.2']
const headVitest = (): Json => lockPackage('vitest', '3.1.2', { dev: true })

function npmPatch(): FileChange[] {
  return [
    { path: 'frontend/package.json', base: manifest('^3.5.13', '^3.1.1'), head: manifest('^3.5.14', '^3.1.2') },
    {
      path: 'frontend/package-lock.json',
      base: lockfile(['^3.5.13', '^3.1.1'], lockPackage('vue', '3.5.13'), lockPackage('vitest', '3.1.1', { dev: true })),
      head: lockfile(HEAD_ROOT, lockPackage('vue', '3.5.14'), headVitest())
    }
  ]
}

/**
 * The applicable CI of a frontend npm update on a pull request and its documented skips: the
 * backend jobs of maven.yml skip when no backend file changed (docs/operations/ci.md); the
 * dependency and all image scans run for frontend/package(-lock).json.
 */
function ciRuns(): Run[] {
  const ok = (name: string): Job => ({ name, conclusion: 'success' })
  const skip = (name: string): Job => ({ name, conclusion: 'skipped' })
  const run = (path: string, name: string, jobs: Job[]): Run =>
    ({ path: `.github/workflows/${path}`, name, conclusion: 'success', headSha: HEAD, jobs })
  return [
    run('maven.yml', 'Java CI with Maven',
      [ok('backend-changes'), skip('build'), skip('postgres'), skip('saas'), skip('xrechnung')]),
    run('frontend.yml', 'Frontend CI', [ok('frontend-test')]),
    run('e2e.yml', 'E2E smoke', [ok('e2e-smoke')]),
    run('security.yml', 'Security scan', [ok('dependency-scan'), ok('image-scan (backend)'),
      ok('image-scan (backend-saas)'), ok('image-scan (frontend)')]),
    run('pr-sast.yml', 'PR SAST Scan', [ok('SAST Security Checks')]),
    run('gitleaks.yml', 'Gitleaks Scan', [ok('gitleaks')])
  ]
}

/** One complete, valid scenario; each test changes exactly one thing. */
function scenario() {
  return {
    env: {
      GITHUB_REPOSITORY: REPO, GITHUB_RUN_ID: RUN_ID, GITHUB_SERVER_URL: 'https://github.com',
      GITHUB_API_URL: 'https://api.github.com', GITHUB_TOKEN: 'test-token',
      GITHUB_EVENT_NAME: 'workflow_run', GITHUB_REF: 'refs/heads/main', PR_NUMBER: '211', HEAD_SHA: HEAD
    } as Record<string, string>,
    pull: {
      number: 211, state: 'open', draft: false, commits: 1, changed_files: 2,
      user: { login: 'dependabot[bot]', type: 'Bot' },
      head: { sha: HEAD, ref: 'dependabot/npm_and_yarn/frontend/npm-minor-and-patch-1a2b3c4d5e', repo: { full_name: REPO, fork: false } },
      base: { sha: BASE, ref: 'main', repo: { full_name: REPO } }
    },
    commits: [{
      sha: HEAD, parents: [{ sha: BASE }],
      author: { login: 'dependabot[bot]', type: 'Bot' }, committer: { login: 'web-flow', type: 'User' },
      commit: {
        author: { name: 'dependabot[bot]', email: '49699333+dependabot[bot]@users.noreply.github.com' },
        committer: { name: 'GitHub', email: 'noreply@github.com' },
        message: 'chore(deps): bump the npm-minor-and-patch group in /frontend with 2 updates',
        verification: { verified: true, reason: 'valid' }
      }
    }] as Json[],
    files: npmPatch(),
    /** Commit statuses by commit: T3 evidence counts only on the head it names. */
    statuses: { [HEAD]: [], [BASE]: [] } as Record<string, Json[]>,
    runs: ciRuns(),
    headAfterFirstRead: null as string | null
  }
}
type Scenario = ReturnType<typeof scenario>

/** The unchanged scenario is what it claims to be: complete, valid and true to the workflows. */
function expectConsistentFixture(): void {
  const s = scenario()
  expect(s.pull.changed_files).toBe(s.files.length)
  expect(s.pull.commits).toBe(s.commits.length)
  const texts = s.files.flatMap(f => [f.base, f.head]).filter((t): t is string => t !== null)
  expect(new Set(texts.map(blobSha)).size, 'unique blob ids').toBe(4)
  const [pkg, lock] = s.files.map(f => JSON.parse(f.head!) as Json)
  const root = (lock.packages as Record<string, Json>)['']
  expect(root.dependencies).toEqual(pkg.dependencies)
  expect(root.devDependencies).toEqual(pkg.devDependencies)
  for (const entry of Object.values(lock.packages as Record<string, Json>).slice(1)) {
    expect(entry.integrity).toMatch(/^sha512-[A-Za-z0-9+/]{86}==$/)
    expect(entry.resolved).toMatch(/^https:\/\/registry\.npmjs\.org\//)
  }
  for (const run of s.runs) {
    const yml = readFileSync(resolve(ROOT, run.path), 'utf8')
    expect(yml, run.path).toMatch(new RegExp(`^name: ${run.name}$`, 'm'))
    for (const { name } of run.jobs) {
      const image = name.match(/^image-scan \((.+)\)$/)
      if (image) expect(yml).toMatch(new RegExp(`- image: ${image[1]}$`, 'm'))
      else expect(yml, `${run.path}: ${name}`).toMatch(new RegExp(`^ {2}${name}:$|^ {4}name: ${name}$`, 'm'))
    }
  }
}

const b64 = (text: string): string => Buffer.from(text, 'utf8').toString('base64')

/** A fake GitHub REST API over the scenario; records every write. */
function fakeApi(s: Scenario) {
  const writes: Write[] = []
  let pullReads = 0
  const reply = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })
  const filesJson = () => s.files.map(f => ({
    filename: f.path,
    status: f.base === null ? 'added' : f.head === null ? 'removed' : 'modified',
    sha: f.head === null ? null : blobSha(f.head), additions: 1, deletions: 1, changes: 2
  }))
  const blob = (sha: string) => s.files.flatMap(f => [f.head, f.base])
    .find((t): t is string => t !== null && blobSha(t) === sha)
  const runsJson = (sha: string) => s.runs.map((r, i) => ({ r, i })).filter(x => x.r.headSha === sha).map(({ r, i }) => ({
    id: 100 + i, name: r.name, path: r.path, head_sha: r.headSha, event: 'pull_request',
    status: 'completed', conclusion: r.conclusion, run_attempt: 1,
    repository: { full_name: REPO }, head_repository: { full_name: REPO },
    pull_requests: [{ number: 211 }]
  }))
  const fakeFetch = async (input: string | URL | Request, init?: RequestInit): Promise<Response> => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url)
    const method = (init?.method ?? (input instanceof Request ? input.method : 'GET')).toUpperCase()
    if (method !== 'GET') {
      const raw = typeof init?.body === 'string' ? init.body : '{}'
      writes.push({ method, url: url.pathname, body: JSON.parse(raw) as Json })
      return reply(201, {})
    }
    const page = Number(url.searchParams.get('page') ?? '1')
    const path = url.pathname.replace(`/repos/${REPO}`, '')
    const paged = (items: unknown[]) => page > 1 ? [] : items
    const runsFor = (sha: string | null) => {
      const runs = paged(runsJson(sha ?? ''))
      return { total_count: runs.length, workflow_runs: runs }
    }
    let m: RegExpMatchArray | null
    if (path === '' || path === '/') return reply(200, { full_name: REPO, default_branch: 'main' })
    if (path === '/pulls/211') {
      pullReads += 1
      const sha = pullReads > 1 && s.headAfterFirstRead ? s.headAfterFirstRead : s.pull.head.sha
      return reply(200, { ...s.pull, head: { ...s.pull.head, sha } })
    }
    if (path === '/pulls/211/commits') return reply(200, paged(s.commits))
    if (path === '/pulls/211/files') return reply(200, paged(filesJson()))
    if ((m = path.match(/^\/compare\/([0-9a-f]{40})\.\.\.([0-9a-f]{40})$/))) {
      return reply(200, { status: 'ahead', ahead_by: s.commits.length, behind_by: 0,
        total_commits: s.pull.commits, merge_base_commit: { sha: BASE }, commits: s.commits, files: filesJson() })
    }
    if ((m = path.match(/^\/contents\/(.+)$/))) {
      const f = s.files.find(x => x.path === decodeURIComponent(m![1]))
      const ref = url.searchParams.get('ref')
      const text = f && (ref === HEAD || ref === s.pull.head.ref ? f.head : ref === BASE || ref === 'main' ? f.base : null)
      if (f && typeof text === 'string') {
        return reply(200, { type: 'file', path: f.path, sha: blobSha(text), size: text.length, encoding: 'base64', content: b64(text) })
      }
      return reply(404, { message: 'Not Found' })
    }
    if ((m = path.match(/^\/git\/blobs\/([0-9a-f]{40})$/))) {
      const text = blob(m[1])
      return text === undefined ? reply(404, { message: 'Not Found' })
        : reply(200, { sha: m[1], size: text.length, encoding: 'base64', content: b64(text) })
    }
    if ((m = path.match(/^\/commits\/([0-9a-f]{40})\/statuses$/))) return reply(200, paged(s.statuses[m[1]] ?? []))
    if ((m = path.match(/^\/commits\/([0-9a-f]{40})\/status$/))) {
      const statuses = s.statuses[m[1]] ?? []
      return reply(200, { sha: m[1], state: statuses.length ? 'pending' : 'success', total_count: statuses.length, statuses })
    }
    if (path === '/actions/runs') return reply(200, runsFor(url.searchParams.get('head_sha')))
    if ((m = path.match(/^\/actions\/workflows\/([^/]+)\/runs$/))) {
      const all = runsFor(url.searchParams.get('head_sha')).workflow_runs
        .filter(r => r.path === `.github/workflows/${decodeURIComponent(m![1])}`)
      return reply(200, { total_count: all.length, workflow_runs: all })
    }
    if ((m = path.match(/^\/actions\/runs\/(\d+)\/jobs$/))) {
      const run = s.runs[Number(m[1]) - 100]
      const jobs = paged((run?.jobs ?? []).map((j, i) => ({
        id: Number(m![1]) * 10 + i, run_id: Number(m![1]), name: j.name, head_sha: run!.headSha,
        status: 'completed', conclusion: j.conclusion
      })))
      return reply(200, { total_count: jobs.length, jobs })
    }
    return reply(404, { message: 'Not Found' })
  }
  return { writes, fetch: fakeFetch as unknown as typeof fetch }
}

/** Runs the gate once over a scenario and returns its writes. */
async function gate(s: Scenario): Promise<Write[]> {
  expectConsistentFixture()
  const main = await loadMain()
  const api = fakeApi(s)
  await main({ env: s.env, fetch: api.fetch })
  return api.writes
}

/** Runs `node <script>` as the workflow does, against the fake API served over local HTTP. */
async function gateProcess(s: Scenario): Promise<{ code: number, writes: Write[] }> {
  expectConsistentFixture()
  expect(existsSync(SCRIPT), `${SCRIPT} exists`).toBe(true)
  const api = fakeApi(s)
  const server = createServer((req, res) => {
    const chunks: Buffer[] = []
    req.on('data', (c: Buffer) => chunks.push(c))
    req.on('end', () => {
      const body = chunks.length ? Buffer.concat(chunks).toString('utf8') : undefined
      void api.fetch(`https://api.github.com${req.url ?? '/'}`, { method: req.method, body })
        .then(async r => { res.writeHead(r.status, { 'content-type': 'application/json' }); res.end(await r.text()) })
    })
  })
  await new Promise<void>(done => server.listen(0, '127.0.0.1', done))
  const port = (server.address() as AddressInfo).port
  const env = { PATH: process.env.PATH ?? '', ...s.env, GITHUB_API_URL: `http://127.0.0.1:${port}` }
  const code = await new Promise<number>(done => {
    execFile(process.execPath, [SCRIPT], { cwd: ROOT, env, timeout: 20000 }, error => done(error ? Number(error.code ?? 1) : 0))
  })
  await new Promise(done => server.close(done))
  return { code, writes: api.writes }
}

const job = (s: Scenario, name: string): Job => {
  const found = s.runs.flatMap(r => r.jobs).find(j => j.name === name)
  if (!found) throw new Error(`fixture job ${name}`)
  return found
}

const lockOf = (s: Scenario): FileChange => s.files[1]

/** A manual dispatch as the workflow starts it: no head of its own, `HEAD_SHA` is empty. */
function asDispatch(s: Scenario): void {
  s.env.GITHUB_EVENT_NAME = 'workflow_dispatch'
  s.env.HEAD_SHA = ''
}

const T3 = (state: string): Json => ({ context: 'billery/test-first', state, description: 'T3 test-first run' })

describe('Dependabot N/A gate: publication', () => {
  it('publishes one English N/A success on the exact head with a link to this run', async () => {
    const writes = await gate(scenario())
    expect(writes).toHaveLength(1)
    expect(writes[0].method).toBe('POST')
    expect(writes[0].url).toBe(new URL(`${API}/statuses/${HEAD}`).pathname)
    expect(writes[0].body.state).toBe('success')
    expect(writes[0].body.context).toBe('billery/test-first')
    expect(writes[0].body.target_url).toBe(`https://github.com/${REPO}/actions/runs/${RUN_ID}`)
    const description = String(writes[0].body.description)
    expect(description).toMatch(/\bN\/A\b/)
    expect(description).toMatch(/Dependabot/)
    expect(description).toMatch(/^[\x20-\x7e]{1,140}$/)
  })

  it('re-evaluates an existing pull request on a manual dispatch from the default branch', async () => {
    const s = scenario()
    asDispatch(s)
    const writes = await gate(s)
    expect(writes.map(w => [w.url, w.body.state, w.body.target_url])).toEqual([
      [`/repos/${REPO}/statuses/${HEAD}`, 'success', `https://github.com/${REPO}/actions/runs/${RUN_ID}`]
    ])
  })

  it('ignores T3 evidence that sits only on the base commit', async () => {
    const s = scenario()
    s.statuses[BASE] = [T3('failure'), T3('success')]
    s.statuses[HEAD] = [{ context: 'ci/other', state: 'success' }]
    const writes = await gate(s)
    expect(writes.map(w => [w.method, w.url, w.body.context, w.body.state])).toEqual([
      ['POST', `/repos/${REPO}/statuses/${HEAD}`, 'billery/test-first', 'success']
    ])
  })

  it('publishes the same status when the workflow starts the script with node', async () => {
    const { code, writes } = await gateProcess(scenario())
    expect(code).toBe(0)
    expect(writes.map(w => [w.method, w.url, w.body.context, w.body.state, w.body.target_url])).toEqual([
      ['POST', `/repos/${REPO}/statuses/${HEAD}`, 'billery/test-first', 'success', `https://github.com/${REPO}/actions/runs/${RUN_ID}`]
    ])
  })

  it('writes nothing from the node entry point when the head moves', async () => {
    const s = scenario()
    s.headAfterFirstRead = RACED
    const { writes } = await gateProcess(s)
    expect(writes).toEqual([])
  })
})

describe('Dependabot N/A gate: keeps the normal gate (no write)', () => {
  const cases: Array<[string, (s: Scenario) => void]> = [
    ['the head moves before the status is written', s => { s.headAfterFirstRead = RACED }],
    ['a T3 status already exists (pending)', s => { s.statuses[HEAD].push(T3('pending')) }],
    ['a T3 status already exists (failure)', s => { s.statuses[HEAD].push(T3('failure')) }],
    ['a T3 status already exists (success)', s => { s.statuses[HEAD].push(T3('success')) }],
    ['the CI run belongs to an older head', s => { s.env.HEAD_SHA = RACED }],
    ['a dispatch runs from another branch', s => { asDispatch(s); s.env.GITHUB_REF = 'refs/heads/feature/x' }],
    ['the author is not Dependabot', s => { s.pull.user = { login: 'mallory', type: 'User' } }],
    ['the head comes from a fork', s => { s.pull.head.repo = { full_name: 'mallory/billery', fork: true } }],
    ['the base is not the default branch', s => { s.pull.base.ref = 'release/0.6' }],
    ['the commit signature is not verified', s => {
      (s.commits[0].commit as { verification: Json }).verification = { verified: false, reason: 'unsigned' }
    }],
    ['a commit by someone else sits on top', s => {
      s.commits.push({ ...s.commits[0], sha: HEAD, parents: [{ sha: 'd'.repeat(40) }], author: { login: 'mallory', type: 'User' },
        commit: { ...(s.commits[0].commit as Json), author: { name: 'mallory', email: 'm@example.org' } } })
      s.commits[0] = { ...s.commits[0], sha: 'd'.repeat(40) }
      s.pull.commits = 2
    }],
    ['the only, validly signed commit is authored by someone else', s => {
      // Single commit, PR author Dependabot, signature valid: only the commit author is foreign.
      s.commits[0] = { ...s.commits[0], author: { login: 'mallory', type: 'User' },
        commit: { ...(s.commits[0].commit as Json), author: { name: 'mallory', email: 'mallory@users.noreply.github.com' } } }
    }],
    ['commits are missing from the listing', s => { s.pull.commits = 2 }],
    ['files are missing from the listing (truncated)', s => { s.pull.changed_files = 3 }],
    ['a changed file is truncated JSON', s => { lockOf(s).head = lockOf(s).head!.slice(0, 120) }],
    ['the manifest adds a script with a version-like value', s => {
      s.files[0].head = manifest('^3.5.14', '^3.1.2', { dev: 'vite', test: 'vitest', postinstall: '1.2.3' })
    }],
    ['the manifest changes a script to a version-like value', s => {
      s.files[0].head = manifest('^3.5.14', '^3.1.2', { dev: 'vite', test: '^3.1.2' })
    }],
    ['the manifest changes without its lockfile', s => { s.files = [s.files[0]]; s.pull.changed_files = 1 }],
    ['the lockfile root does not follow the manifest', s => {
      lockOf(s).head = lockfile(['^3.5.13', '^3.1.2'], lockPackage('vue', '3.5.14'), headVitest())
    }],
    ['manifest and lock root both switch an allowed dependency to an npm alias', s => {
      // Keys and the lock package stay valid; only the specifier changes, consistently in both.
      s.files[0].head = manifest('npm:evil-vue@^3.5.14', '^3.1.2')
      lockOf(s).head = lockfile(['npm:evil-vue@^3.5.14', '^3.1.2'], lockPackage('vue', '3.5.14'), headVitest())
    }],
    ['manifest and lock root both switch an allowed dependency to a git source', s => {
      s.files[0].head = manifest('github:mallory/vue#v3.5.14', '^3.1.2')
      lockOf(s).head = lockfile(['github:mallory/vue#v3.5.14', '^3.1.2'], lockPackage('vue', '3.5.14'), headVitest())
    }],
    ['a lock package resolves from another domain', s => {
      lockOf(s).head = lockfile(HEAD_ROOT,
        lockPackage('vue', '3.5.14', { resolved: 'https://registry.evil.example/vue/-/vue-3.5.14.tgz' }), headVitest())
    }],
    ['a lock package gains an extra field', s => {
      lockOf(s).head = lockfile(HEAD_ROOT, lockPackage('vue', '3.5.14', { hasInstallScript: true }), headVitest())
    }],
    ['code changes next to the dependencies', s => {
      s.files.push({ path: 'frontend/src/main.js', base: 'export {}\n', head: 'export const x = 1\n' })
      s.pull.changed_files = 3
    }],
    ['an npm configuration file changes', s => {
      s.files.push({ path: 'frontend/.npmrc', base: null, head: 'registry=https://evil.example/\n' })
      s.pull.changed_files = 3
    }],
    ['the dependency scan was skipped', s => { job(s, 'dependency-scan').conclusion = 'skipped' }],
    ['an applicable job was skipped without a documented reason', s => { job(s, 'frontend-test').conclusion = 'skipped' }],
    ['an applicable job failed', s => { job(s, 'e2e-smoke').conclusion = 'failure' }],
    ['a job is missing from a successful workflow', s => {
      const security = s.runs.find(r => r.name === 'Security scan')!
      security.jobs = security.jobs.filter(j => j.name !== 'image-scan (frontend)')
    }],
    ['a required workflow did not run', s => { s.runs = s.runs.filter(r => r.name !== 'E2E smoke') }],
    ['a workflow of the same name comes from another file', s => {
      s.runs[0].path = '.github/workflows/maven-copy.yml'
    }],
    ['a workflow ran on another head', s => { s.runs[1].headSha = RACED }]
  ]

  it.each(cases)('%s', async (_name, change) => {
    const s = scenario()
    change(s)
    const writes = await gate(s)
    expect(writes).toEqual([])
  })
})

/**
 * The #211 topology (vue-i18n 11.7.2 → 11.7.3, run 53315053096): npm updates the exact
 * `dependencies` pins inside the patched vue-i18n and @intlify entries, including the
 * core-base ⇄ devtools-types cycle. Base integrities are the real 11.7.2 values; a nested
 * @vue/devtools-api copy, a dev-only parent with ranges and a shared range target stay untouched.
 */
const I18N = ['vue-i18n', '@intlify/core-base', '@intlify/devtools-types', '@intlify/message-compiler', '@intlify/shared']
const REAL_INTEGRITY: Record<string, string> = {
  'vue-i18n': 'sha512-yC04guO63eJXLgjFonX6/XUC2zzB8rE6VJRudoSFHg4ukvXpgPGDW+fDEea2uDvsglTGmL19o6ebli3JDNz+MQ==',
  '@intlify/core-base': 'sha512-fc+P+ySRISs0ELmJvQNoHjbvyRyKgwYegNKtlRQMEbwJpEyHQ6o4vRfuhjUt91KXavufc7YgcmM3Zc2piwErrg==',
  '@intlify/devtools-types': 'sha512-WoBOr5KLtQ0grh8TL9Hod8OzAuMNpMnZdJVSVjYD5e/hrH36VwjRN4ffUTjJsQ9StY+WL+2FcpvDKmg6Hvw9GA==',
  '@intlify/message-compiler': 'sha512-ayzNYwc8jjWyuX/upKr8vcFDb5UOOICKtbr4dxgRN9FApDva042QKlNWlnQjKrJnBdmVzHVM+WzVDYsZ4+3geg==',
  '@intlify/shared': 'sha512-6Ahif3gBQt1SDP1OdLUIuWyhAnZowaglSi2IXR/nQ1+O8B40CO+HcvO3hnnC4tKdNLVwbXNwNhtfpzETo4AuGQ=='
}
type Packages = Record<string, Json>

/** A registry entry as npm writes it for a (possibly scoped) package. */
const registryEntry = (name: string, version: string, extra: Json = {}): Json => ({
  version,
  resolved: `https://registry.npmjs.org/${name}/-/${name.split('/').at(-1)}-${version}.tgz`,
  integrity: version === '11.7.2' && REAL_INTEGRITY[name] ? REAL_INTEGRITY[name] : integrity(name, version),
  license: 'MIT',
  ...extra
})

/** The lock packages of the vue-i18n subtree with every @intlify/vue-i18n entry at `v`. */
function i18nPackages(v: string): Packages {
  const engines = { node: '>= 22' }
  const funding = { url: 'https://github.com/sponsors/kazupon' }
  const intlify = (name: string, dependencies?: Record<string, string>): Json =>
    registryEntry(name, v, { ...(dependencies ? { dependencies } : {}), engines, funding })
  return {
    'node_modules/@intlify/core-base': intlify('@intlify/core-base', {
      '@intlify/devtools-types': v, '@intlify/message-compiler': v, '@intlify/shared': v }),
    'node_modules/@intlify/devtools-types': intlify('@intlify/devtools-types', { '@intlify/core-base': v, '@intlify/shared': v }),
    'node_modules/@intlify/eslint-plugin-vue-i18n': registryEntry('@intlify/eslint-plugin-vue-i18n', '4.5.1', {
      dev: true, dependencies: { '@intlify/core-base': '^11.0.0', '@intlify/message-compiler': '^11.0.0' } }),
    'node_modules/@intlify/message-compiler': intlify('@intlify/message-compiler', { '@intlify/shared': v, 'source-map-js': '^1.2.2' }),
    'node_modules/@intlify/shared': intlify('@intlify/shared'),
    'node_modules/@vue/devtools-api': registryEntry('@vue/devtools-api', '8.2.1'),
    'node_modules/source-map-js': registryEntry('source-map-js', '1.2.2', { license: 'BSD-3-Clause' }),
    'node_modules/vue-i18n': registryEntry('vue-i18n', v, {
      dependencies: { '@intlify/core-base': v, '@intlify/devtools-types': v, '@intlify/shared': v, '@vue/devtools-api': '^6.5.0' },
      engines, funding, peerDependencies: { vue: '^3.0.0' } }),
    'node_modules/vue-i18n/node_modules/@vue/devtools-api': registryEntry('@vue/devtools-api', '6.6.4')
  }
}

/** package.json and package-lock.json of #211: an exact manifest pin and the subtree above. */
function i18nFiles(change: (base: Packages, head: Packages) => void = () => {}): FileChange[] {
  const pkg = (v: string) => json({ name: 'billery-frontend', version: '0.6.2', private: true, type: 'module',
    scripts: { dev: 'vite' }, dependencies: { 'vue-i18n': v }, devDependencies: { '@intlify/eslint-plugin-vue-i18n': '^4.5.1' } })
  const base = i18nPackages('11.7.2')
  const head = i18nPackages('11.7.3')
  change(base, head)
  const lock = (v: string, packages: Packages) => json({ name: 'billery-frontend', version: '0.6.2', lockfileVersion: 3, requires: true,
    packages: { '': { name: 'billery-frontend', version: '0.6.2', dependencies: { 'vue-i18n': v },
      devDependencies: { '@intlify/eslint-plugin-vue-i18n': '^4.5.1' } }, ...packages } })
  return [
    { path: 'frontend/package.json', base: pkg('11.7.2'), head: pkg('11.7.3') },
    { path: 'frontend/package-lock.json', base: lock('11.7.2', base), head: lock('11.7.3', head) }
  ]
}

const deps = (p: Packages, name: string): Record<string, string> => {
  const found = p[`node_modules/${name}`]?.dependencies as Record<string, string> | undefined
  if (!found) throw new Error(`fixture dependencies of ${name}`)
  return found
}
/** Keeps one package at its base entry in the head lockfile (not patch-updated). */
const keep = (base: Packages, head: Packages, name: string): void => {
  head[`node_modules/${name}`] = structuredClone(base[`node_modules/${name}`])
}

describe('Dependabot N/A gate: synchronized exact pins of #211', () => {
  it('accepts vue-i18n 11.7.2 → 11.7.3 with its cyclic @intlify pins and writes one success', async () => {
    const s = scenario()
    s.files = i18nFiles()
    const [, lock] = s.files.map(f => JSON.parse(f.head!) as { packages: Packages })
    for (const name of I18N) expect(lock.packages[`node_modules/${name}`]?.version).toBe('11.7.3')
    expect(deps(lock.packages, '@intlify/devtools-types')['@intlify/core-base'], 'cycle').toBe('11.7.3')
    const writes = await gate(s)
    expect(writes.map(w => [w.method, w.url, w.body.context, w.body.state])).toEqual([
      ['POST', `/repos/${REPO}/statuses/${HEAD}`, 'billery/test-first', 'success']
    ])
  })

  const guards: Array<[string, (base: Packages, head: Packages) => void]> = [
    ['a pin names a version the target is not locked at', (_b, h) => { deps(h, 'vue-i18n')['@intlify/shared'] = '11.7.4' }],
    ['a pin follows a target that was not patch-updated', (b, h) => {
      keep(b, h, '@intlify/message-compiler')
      deps(h, '@intlify/core-base')['@intlify/message-compiler'] = '11.7.3'
    }],
    ['a pin changes inside a parent that was not patch-updated', (b, h) => {
      keep(b, h, '@intlify/devtools-types')
      deps(h, '@intlify/devtools-types')['@intlify/core-base'] = '11.7.3'
      deps(h, 'vue-i18n')['@intlify/devtools-types'] = '11.7.2'
      deps(h, '@intlify/core-base')['@intlify/devtools-types'] = '11.7.2'
    }],
    ['the base pin did not match the base target', (b) => { deps(b, 'vue-i18n')['@intlify/shared'] = '11.7.1' }],
    ['a range dependency changes', (_b, h) => { deps(h, 'vue-i18n')['@vue/devtools-api'] = '^6.6.0' }],
    ['an exact pin becomes a range', (_b, h) => { deps(h, 'vue-i18n')['@intlify/shared'] = '^11.7.3' }],
    ['a range in an unpatched parent changes', (_b, h) => {
      deps(h, '@intlify/eslint-plugin-vue-i18n')['@intlify/core-base'] = '^11.7.3'
    }],
    ['a pin key is added', (_b, h) => {
      h['node_modules/@intlify/shared'].dependencies = { '@intlify/message-compiler': '11.7.3' }
    }],
    ['a pin key is removed', (_b, h) => { delete deps(h, 'vue-i18n')['@intlify/devtools-types'] }],
    ['a pin key is renamed to a package outside the update', (_b, h) => {
      const d = deps(h, '@intlify/message-compiler')
      delete d['@intlify/shared']
      d['@intlify/evil'] = '11.7.3'
    }],
    ['a pin names a package missing from the lockfile', (b, h) => {
      deps(b, 'vue-i18n')['@intlify/ghost'] = '11.7.2'
      deps(h, 'vue-i18n')['@intlify/ghost'] = '11.7.3'
    }],
    ['a pin resolves to a shadowing nested copy that stayed unpatched', (b, h) => {
      const nested = 'node_modules/vue-i18n/node_modules/@intlify/shared'
      b[nested] = registryEntry('@intlify/shared', '11.7.2')
      h[nested] = registryEntry('@intlify/shared', '11.7.2')
    }],
    ['a pin resolves to a shadowing nested copy although both copies are validly patched', (b, h) => {
      const nested = 'node_modules/vue-i18n/node_modules/@intlify/shared'
      b[nested] = registryEntry('@intlify/shared', '11.7.2')
      h[nested] = registryEntry('@intlify/shared', '11.7.3')
      expect(b['node_modules/@intlify/shared']?.version, 'root base').toBe('11.7.2')
      expect(h['node_modules/@intlify/shared']?.version, 'root head').toBe('11.7.3')
      expect(deps(h, 'vue-i18n')['@intlify/shared'], 'pin matches both copies').toBe('11.7.3')
    }],
    ['an exact peerDependencies pin changes', (b, h) => {
      b['node_modules/vue-i18n'].peerDependencies = { vue: '^3.0.0', '@intlify/shared': '11.7.2' }
      h['node_modules/vue-i18n'].peerDependencies = { vue: '^3.0.0', '@intlify/shared': '11.7.3' }
    }],
    ['a patched package changes other metadata next to its pins', (_b, h) => {
      h['node_modules/@intlify/core-base'].engines = { node: '>= 18' }
    }],
    ['a patched package gains an install script next to its pins', (_b, h) => {
      h['node_modules/@intlify/shared'].hasInstallScript = true
    }]
  ]

  it.each(guards)('writes nothing when %s', async (_name, change) => {
    const s = scenario()
    s.files = i18nFiles(change)
    const writes = await gate(s)
    expect(writes).toEqual([])
  })
})
