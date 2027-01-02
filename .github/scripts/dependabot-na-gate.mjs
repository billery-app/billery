import { createHash } from 'node:crypto'
import { isDeepStrictEqual as same } from 'node:util'
import { pathToFileURL } from 'node:url'

const repo = 'billery-app/billery'
const context = 'billery/test-first'
const bot = 'dependabot[bot]'
const sha = /^[a-f0-9]{40}$/
const paths = ['frontend/package.json', 'frontend/package-lock.json']
const workflows = [
  ['maven', 'Java CI with Maven', ['backend-changes'], ['build', 'postgres', 'saas', 'xrechnung']],
  ['frontend', 'Frontend CI', ['frontend-test']],
  ['e2e', 'E2E smoke', ['e2e-smoke']],
  ['security', 'Security scan', ['dependency-scan', 'image-scan (backend)',
    'image-scan (backend-saas)', 'image-scan (frontend)']],
  ['pr-sast', 'PR SAST Scan', ['SAST Security Checks']],
  ['gitleaks', 'Gitleaks Scan', ['gitleaks']]
]

/** A policy refusal leaves the normal gate outstanding. API failures fail the job. */
class Refusal extends Error {}
function requireEvidence(ok, reason) {
  if (!ok) throw new Refusal(reason)
}

/** Bind both reads of the PR to the same repository, default base and head. */
function checkPull(pr, number, branch, base, head) {
  requireEvidence(pr.number === number && pr.state === 'open' && pr.draft === false &&
    pr.user?.login === bot && pr.user.type === 'Bot' &&
    pr.head?.repo?.full_name === repo && pr.head.repo.fork === false &&
    pr.head.ref.startsWith('dependabot/npm_and_yarn/frontend/') &&
    pr.base?.repo?.full_name === repo && pr.base.ref === branch &&
    sha.test(head) && sha.test(base) && head !== base &&
    pr.head.sha === head && pr.base.sha === base &&
    pr.commits === 1 && pr.changed_files === paths.length, 'Unsupported or stale pull request')
}

/** Compare immutable commits so a moving PR cannot substitute a different file list. */
async function changes(get, base, head) {
  const diff = await get(`/compare/${base}...${head}`)
  // Existing PRs may predate deployment. Compare against their actual fork point.
  const parent = diff.merge_base_commit?.sha
  const current = diff.status === 'ahead' && diff.behind_by === 0 && parent === base
  const older = diff.status === 'diverged' && diff.behind_by > 0 && parent !== base
  requireEvidence((current || older) && sha.test(parent) && diff.ahead_by === 1 &&
    diff.total_commits === 1 &&
    diff.commits?.length === 1 && diff.files?.length === paths.length, 'Incomplete comparison')
  const [entry] = diff.commits
  const commit = entry.commit
  requireEvidence(entry.sha === head && entry.parents?.length === 1 && entry.parents[0].sha === parent &&
    entry.author?.login === bot && entry.author.type === 'Bot' &&
    commit?.author?.name === bot &&
    commit.author.email === '49699333+dependabot[bot]@users.noreply.github.com' &&
    entry.committer?.login === 'web-flow' && commit.committer?.name === 'GitHub' &&
    commit.committer.email === 'noreply@github.com' &&
    commit.verification?.verified === true && commit.verification.reason === 'valid',
    'Unverified Dependabot provenance')
  return Promise.all(paths.map(async path => {
    const file = diff.files.find(f => f.filename === path)
    requireEvidence(file?.status === 'modified' && sha.test(file.sha), 'Unsupported file change')
    return Promise.all([readFile(get, path, parent), readFile(get, path, head, file.sha)])
  }))
}

/** Reject partial content, duplicate JSON keys and nonstandard serialization. */
async function readFile(get, path, ref, expected) {
  const file = await get(`/contents/${path}?ref=${ref}`)
  requireEvidence(file.path === path && file.type === 'file' && file.encoding === 'base64' &&
    !file.truncated && (!expected || expected === file.sha), 'Missing file evidence')
  const bytes = Buffer.from(file.content, 'base64')
  const id = createHash('sha1').update(`blob ${bytes.length}\0`).update(bytes).digest('hex')
  requireEvidence(bytes.length === file.size && id === file.sha, 'Incomplete blob')
  const text = bytes.toString('utf8')
  let data
  try {
    data = JSON.parse(text)
  } catch {
    throw new Refusal('Invalid JSON')
  }
  requireEvidence(JSON.stringify(data, null, 2) + '\n' === text, 'Unsupported JSON formatting')
  return data
}

/** Keep the range operator and major/minor components fixed. */
function patch(before, after, range = false) {
  const pattern = /^([~^]?)(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/
  const a = typeof before === 'string' && pattern.exec(before)
  const b = typeof after === 'string' && pattern.exec(after)
  requireEvidence(a && b && (range || !a[1]) && same(a.slice(1, 4), b.slice(1, 4)) &&
    Number.isSafeInteger(Number(b[4])) && Number(b[4]) > Number(a[4]), 'Unsupported version change')
}

/** Only npm registry tarballs may change, with fresh SHA-512 integrity. */
function checkPackage(path, before, after) {
  const name = path.split('node_modules/').at(-1)
  patch(before.version, after.version)
  for (const entry of [before, after]) {
    const tarball = name.split('/').at(-1) + '-' + entry.version + '.tgz'
    requireEvidence(entry.resolved === `https://registry.npmjs.org/${name}/-/${tarball}` &&
      /^sha512-[A-Za-z0-9+/]{86}==$/.test(entry.integrity), 'Unsupported npm source')
  }
  requireEvidence(before.integrity !== after.integrity, 'Unchanged integrity')
  for (const key of ['version', 'resolved', 'integrity']) before[key] = after[key]
}

/** Check pins after all package patches have passed source validation, so cycles need no recursion. */
function replayPins(parent, packages, updated, patches) {
  const before = packages[parent].dependencies
  const after = updated[parent].dependencies
  if (same(before, after)) return
  requireEvidence([before, after].every(value => value && typeof value === 'object' && !Array.isArray(value)),
    'Unsupported dependencies change')
  for (const [name, pin] of Object.entries(before)) {
    if (pin === after[name]) continue
    requireEvidence(/^(@[a-z0-9._-]+\/)?[a-z0-9_-][a-z0-9._-]*$/.test(name) && Object.hasOwn(after, name),
      'Unsupported dependency pin')
    // Count every visible copy before filtering by version, including unchanged ancestors.
    const candidates = []
    let prefix = parent + '/'
    while (true) {
      const path = prefix + 'node_modules/' + name
      if (Object.hasOwn(packages, path)) candidates.push(path)
      if (!prefix) break
      prefix = prefix.slice(0, prefix.lastIndexOf('node_modules/'))
    }
    const [target] = candidates
    requireEvidence(candidates.length === 1 && patches.get(target) === pin &&
      updated[target].version === after[name], 'Unverified dependency pin')
    before[name] = after[name]
  }
}

/** Replay allowed edits on the base objects and compare the entire resulting documents. */
function checkNpm([[manifest, next], [lock, updated]]) {
  const root = lock.packages['']
  const changes = new Set()
  requireEvidence(lock.lockfileVersion === 3, 'Unsupported lockfile')
  for (const group of ['dependencies', 'devDependencies']) {
    requireEvidence(same(root[group], manifest[group]) &&
      same(updated.packages?.['']?.[group], next[group]), 'Inconsistent lock root')
    for (const [name, old] of Object.entries(manifest[group])) {
      const version = next[group]?.[name]
      if (old === version) continue
      patch(old, version, true)
      const path = 'node_modules/' + name
      requireEvidence(updated.packages[path]?.version === version.replace(/^[~^]/, ''),
        'Missing locked version')
      changes.add(path)
      manifest[group][name] = root[group][name] = version
    }
  }
  requireEvidence(changes.size && same(manifest, next), 'Unsupported manifest change')
  const patches = new Map()
  for (const [path, entry] of Object.entries(lock.packages)) {
    const replacement = updated.packages[path]
    if (same(entry, replacement)) continue
    requireEvidence(path.startsWith('node_modules/') && replacement, 'Unsupported package change')
    patches.set(path, entry.version)
    checkPackage(path, entry, replacement)
    changes.delete(path)
  }
  for (const parent of patches.keys()) replayPins(parent, lock.packages, updated.packages, patches)
  requireEvidence(!changes.size && same(lock, updated), 'Unsupported lockfile change')
}

/** Reject ambiguous runs and partial pages. Job names alone cannot identify a workflow. */
async function checkCI(get, number, head) {
  const result = await get(`/actions/runs?event=pull_request&head_sha=${head}&per_page=100`)
  const runs = result.workflow_runs
  requireEvidence(result.total_count === runs.length, 'Incomplete workflow list')
  for (const [file, name, required, skipped = []] of workflows) {
    const matches = runs.filter(r => r.path === `.github/workflows/${file}.yml`)
    const [run] = matches
    requireEvidence(matches.length === 1 && run.name === name && run.event === 'pull_request' &&
      run.repository?.full_name === repo && run.head_repository?.full_name === repo &&
      run.pull_requests?.some(pr => pr.number === number) && run.head_sha === head &&
      run.status === 'completed' && run.conclusion === 'success' && Number.isSafeInteger(run.id),
      `Waiting for trusted ${name} evidence`)
    const { jobs, total_count } = await get(`/actions/runs/${run.id}/jobs?filter=latest&per_page=100`)
    const expected = [...required, ...skipped]
    requireEvidence(total_count === jobs.length && same(jobs.map(j => j.name).sort(), expected.sort()) &&
      jobs.every(j => j.run_id === run.id && j.head_sha === head && j.status === 'completed' &&
        j.conclusion === (skipped.includes(j.name) ? 'skipped' : 'success')), `Unexpected jobs in ${name}`)
    console.log(`Verified ${name} run ${run.id}`)
  }
}

/** Evaluate one event using only REST data and the trusted checkout. */
export async function main({ env, fetch }) {
  const number = Number(env.PR_NUMBER)
  const request = async (path, body) => {
    const response = await fetch(env.GITHUB_API_URL + '/repos/' + repo + path, {
      method: body ? 'POST' : 'GET', redirect: 'error',
      headers: { Authorization: 'Bearer ' + env.GITHUB_TOKEN, 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    })
    if (!response.ok) throw new Error(`GitHub API returned ${response.status}`)
    return response.json()
  }
  try {
    requireEvidence(env.GITHUB_REPOSITORY === repo && env.GITHUB_TOKEN &&
      /^[1-9]\d*$/.test(env.GITHUB_RUN_ID) && /^[1-9]\d*$/.test(env.PR_NUMBER) &&
      Number.isSafeInteger(number), 'Missing event evidence')
    const repository = await request('')
    const branch = repository.default_branch
    requireEvidence(repository.full_name === repo && branch && env.GITHUB_REF === 'refs/heads/' + branch,
      'Untrusted branch')
    const path = '/pulls/' + number
    const pr = await request(path)
    const head = pr.head.sha
    const base = pr.base.sha
    checkPull(pr, number, branch, base, head)
    requireEvidence((env.GITHUB_EVENT_NAME === 'workflow_run' && env.HEAD_SHA === head) ||
      (env.GITHUB_EVENT_NAME === 'workflow_dispatch' && env.HEAD_SHA === ''), 'Unexpected event head')
    console.log(`Evaluating #${number} at ${head} against ${base}`)
    checkNpm(await changes(request, base, head))
    await checkCI(request, number, head)
    checkPull(await request(path), number, branch, base, head)
    const statuses = await request(`/commits/${head}/statuses?per_page=100`)
    requireEvidence(Array.isArray(statuses) && statuses.length < 100 &&
      statuses.every(s => typeof s.context === 'string' && s.context.toLowerCase() !== context),
      'Existing status or incomplete status history')
    await request('/statuses/' + head, {
      context, state: 'success', description: 'N/A: verified Dependabot npm patch update with passing CI',
      target_url: `${env.GITHUB_SERVER_URL}/${repo}/actions/runs/${env.GITHUB_RUN_ID}`
    })
    console.log(`Published ${context} on ${head}`)
  } catch (error) {
    if (!(error instanceof Refusal)) throw error
    console.log('No status written: ' + error.message)
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  await main({ env: process.env, fetch: globalThis.fetch })
}
