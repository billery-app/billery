// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect } from 'vitest'
import { readFileSync, readdirSync, writeFileSync } from 'node:fs'
import { join, relative, resolve } from 'node:path'
import baseline from './colorLiterals.baseline.json'

/**
 * Guard of the design system: colours live in `tokens.css`; a `.vue` file (its style blocks) and
 * every other stylesheet do not write their own hex / rgb() / hsl() literal. Stylesheets count
 * too, so CSS moved out of a component (`<style scoped src="./X.css">`, #84) stays checked.
 *
 * Existing literals are tolerated per file (`colorLiterals.baseline.json`) and may only go down:
 * - a file with MORE literals than its baseline fails (new literal: use a token from tokens.css);
 * - a file with FEWER fails too, until the baseline is lowered, so the gain cannot be lost again
 *   (`UPDATE_COLOR_BASELINE=1 npm run test:run -- colorLiterals` rewrites the file);
 * - a file that is not in the baseline must have none.
 *
 * Exempt: the document preview of the template editor. It mirrors the PDF, and its colours come
 * from the template, not from the app (renderer parity, see AGENTS.md).
 */
const EXEMPT = new Set(['components/template/TemplateThumbnail.vue', 'styles/tokens.css'])

const LITERAL = /#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3,4})\b|\b(?:rgba?|hsla?)\(/g

const sources = import.meta.glob('../**/*.vue', { query: '?raw', import: 'default', eager: true })

const SRC = resolve(process.cwd(), 'src') // vitest runs in frontend/

/** Every stylesheet under src/, read from disk (Vitest hands CSS to `?raw` imports empty). */
function stylesheets() {
  const sheets = {}
  for (const entry of readdirSync(SRC, { recursive: true, withFileTypes: true })) {
    if (entry.isFile() && entry.name.endsWith('.css')) {
      const path = join(entry.parentPath, entry.name)
      sheets[relative(SRC, path).split('\\').join('/')] = readFileSync(path, 'utf8')
    }
  }
  return sheets
}

/** Literals in the style blocks of a single-file component, comments removed. */
export function countLiterals(source) {
  let count = 0
  for (const block of source.matchAll(/<style\b[^>]*>([\s\S]*?)<\/style>/g)) {
    const css = block[1].replace(/\/\*[\s\S]*?\*\//g, '')
    count += (css.match(LITERAL) || []).length
  }
  return count
}

/** Literals in a plain stylesheet, comments removed. */
export function countStylesheetLiterals(css) {
  return (css.replace(/\/\*[\s\S]*?\*\//g, '').match(LITERAL) || []).length
}

function actualCounts() {
  const counts = {}
  for (const [path, source] of Object.entries(sources)) {
    const file = path.replace('../', '')
    if (EXEMPT.has(file)) continue
    const count = countLiterals(source)
    if (count > 0) counts[file] = count
  }
  for (const [file, css] of Object.entries(stylesheets())) {
    if (EXEMPT.has(file)) continue
    const count = countStylesheetLiterals(css)
    if (count > 0) counts[file] = count
  }
  return Object.fromEntries(Object.entries(counts).sort(([a], [b]) => a.localeCompare(b)))
}

describe('colour literals in .vue files and stylesheets', () => {
  it('counts hex, rgb(a) and hsl(a) literals in style blocks only', () => {
    const source = `<template><a href="#top" id="x">&#39;</a></template>
<script>const c = '#fff'</script>
<style scoped>
/* #000 in a comment */
a { color: #3498db; background: rgba(0,0,0,.5); border: 1px solid #ddd; }
#app { color: var(--color-text); }
</style>`
    expect(countLiterals(source)).toBe(3)
  })

  it('counts a whole stylesheet, comments removed', () => {
    expect(countStylesheetLiterals('/* #000 (#110) */\n.a { color: #fff; box-shadow: 0 0 rgba(0,0,0,.2); }')).toBe(2)
  })

  it('has no more and no fewer literals than the baseline', () => {
    const actual = actualCounts()
    if (process.env.UPDATE_COLOR_BASELINE) {
      writeFileSync(
        resolve(process.cwd(), 'src/styles/colorLiterals.baseline.json'), // vitest runs in frontend/
        JSON.stringify(actual, null, 2) + '\n'
      )
      return
    }
    const problems = []
    for (const file of new Set([...Object.keys(actual), ...Object.keys(baseline)])) {
      const now = actual[file] || 0
      const allowed = baseline[file] || 0
      if (now > allowed) {
        problems.push(`${file}: ${now} colour literals, baseline ${allowed} - use a token from styles/tokens.css`)
      } else if (now < allowed) {
        problems.push(`${file}: ${now} colour literals, baseline ${allowed} - lower the baseline (UPDATE_COLOR_BASELINE=1)`)
      }
    }
    expect(problems).toEqual([])
  })
})
