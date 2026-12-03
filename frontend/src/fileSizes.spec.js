import { describe, expect, it } from 'vitest'
import { writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import baseline from './fileSizes.baseline.json'

/**
 * File-size ratchet (#84): a source file has at most {@link LIMIT} counted lines.
 *
 * Counted are the lines with code: blank lines and comment lines (`//`, `/*`, `*`, `<!--`) are not,
 * so documentation never pushes a file over the limit. A `.vue` file counts as a whole (template,
 * script and style).
 *
 * The files that were larger when the ratchet came in are frozen in `fileSizes.baseline.json` and
 * may only shrink, built like `styles/colorLiterals.spec.js`:
 * - a file above its entry (or, without an entry, above the limit) fails: cut it along its
 *   responsibilities (composable, util, subcomponent; see docs/architecture/frontend.md);
 * - a file below its entry fails too, until the entry is lowered, so the gain is kept
 *   (`UPDATE_FILE_SIZE_BASELINE=1 npm run test:run -- fileSizes` rewrites the file; a file at or
 *   under the limit leaves the baseline).
 * The backend has the same rule (`FileSizeTest`).
 */
export const LIMIT = 300

const sources = import.meta.glob(['./**/*.{vue,js,ts}', '!./**/*.spec.*', '!./**/*.d.ts', '!./test/**'], {
  query: '?raw',
  import: 'default',
  eager: true
})

/** Lines with code: not blank, not a comment line. */
export function countLines(source) {
  let count = 0
  let inBlock = false
  for (const raw of source.split('\n')) {
    const line = raw.trim()
    if (inBlock) {
      if (line.includes('*/') || line.includes('-->')) inBlock = false
      continue
    }
    if (line === '' || line.startsWith('//')) continue
    if (line.startsWith('/*') || line.startsWith('<!--')) {
      inBlock = !(line.includes('*/') || line.includes('-->'))
      continue
    }
    count++
  }
  return count
}

function largeFiles() {
  const sizes = {}
  for (const [path, source] of Object.entries(sources)) {
    const lines = countLines(/** @type {string} */ (source))
    if (lines > LIMIT) sizes[path.replace('./', '')] = lines
  }
  return Object.fromEntries(Object.entries(sizes).sort(([a], [b]) => a.localeCompare(b)))
}

describe('file sizes', () => {
  it('counts code lines only', () => {
    const source = `/**
 * documentation
 */
import { a } from 'b'

// a comment
const c = '/* not a comment */'
<!-- template comment
spanning lines -->
<div>x</div>`
    expect(countLines(source)).toBe(3)
  })

  it('has no file above its baseline or the limit, and no stale baseline entry', () => {
    const actual = largeFiles()
    if (process.env.UPDATE_FILE_SIZE_BASELINE) {
      writeFileSync(
        resolve(process.cwd(), 'src/fileSizes.baseline.json'), // vitest runs in frontend/
        JSON.stringify(actual, null, 2) + '\n'
      )
      return
    }
    const problems = []
    for (const file of new Set([...Object.keys(actual), ...Object.keys(baseline)])) {
      const now = actual[file] ?? 0
      const allowed = baseline[file] ?? LIMIT
      if (now > allowed) {
        problems.push(`${file}: ${now} lines, allowed ${allowed} - cut it along its responsibilities`)
      } else if (file in baseline && now < baseline[file]) {
        problems.push(`${file}: ${now} lines, baseline ${baseline[file]} - lower the baseline (UPDATE_FILE_SIZE_BASELINE=1)`)
      }
    }
    expect(problems).toEqual([])
  })
})
