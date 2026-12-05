import { existsSync, readFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'

/**
 * The SPA's third-party components and their licences (#18, Einstellungen → Hilfe → "Über diese
 * Version"): every package the production build depends on (the `dependencies` of `package.json`
 * and theirs, never the dev tools), read from `node_modules`, written into the build as
 * `third-party-licenses.json` next to `index.html`. The backend lists its own components from the
 * SBOM in its JAR (`GET /api/about/licenses`).
 */

/**
 * Walks the production dependencies of a package directory.
 * @param {string} directory - the directory with `package.json` and `node_modules`
 * @returns {{name: string, version: string, licenses: string[]}[]} sorted by name
 */
export function collectLicenses(directory) {
  // without a trailing slash: the lookup walks up from nested packages and compares prefixes
  const root = resolve(directory)
  const own = readJson(join(root, 'package.json'))
  const found = new Map()
  const queue = Object.keys(own.dependencies || {}).map(name => ({ name, from: root }))
  while (queue.length > 0) {
    const { name, from } = queue.shift()
    const dir = resolvePackage(root, from, name)
    if (!dir) continue
    const pkg = readJson(join(dir, 'package.json'))
    const key = `${pkg.name}@${pkg.version}`
    if (found.has(key)) continue
    found.set(key, { name: pkg.name, version: pkg.version, licenses: licensesOf(pkg) })
    for (const dependency of Object.keys(pkg.dependencies || {})) {
      queue.push({ name: dependency, from: dir })
    }
  }
  return [...found.values()].sort((a, b) => a.name.localeCompare(b.name) || a.version.localeCompare(b.version))
}

/** The licence fields of a `package.json`: the SPDX expression, or the old object / array forms. */
function licensesOf(pkg) {
  const field = pkg.license ?? pkg.licenses
  if (typeof field === 'string') return [field]
  const list = Array.isArray(field) ? field : field ? [field] : []
  return list.map(entry => (typeof entry === 'string' ? entry : entry?.type)).filter(Boolean)
}

/**
 * Where Node would find `name` when required from `from`: its own `node_modules`, then those of
 * the directories above it, up to the root.
 */
function resolvePackage(root, from, name) {
  for (let dir = from; dir.startsWith(root); dir = dirname(dir)) {
    const candidate = join(dir, 'node_modules', name)
    if (existsSync(join(candidate, 'package.json'))) return candidate
    if (dir === root) break
  }
  return null
}

function readJson(file) {
  return JSON.parse(readFileSync(file, 'utf8'))
}

/**
 * The Vite plugin: emits `third-party-licenses.json` with the production build.
 * @param {string} root - the frontend directory
 * @returns {import('vite').Plugin}
 */
export function thirdPartyLicensesPlugin(root) {
  return {
    name: 'billery-third-party-licenses',
    apply: 'build',
    generateBundle() {
      this.emitFile({
        type: 'asset',
        fileName: 'third-party-licenses.json',
        source: JSON.stringify({ components: collectLicenses(root) })
      })
    }
  }
}
