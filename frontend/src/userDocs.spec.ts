import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { dirname, join, relative, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

/**
 * Validates the end-user documentation in `user-docs/` that billery.de/hilfe/ renders: the German
 * articles carry a complete frontmatter, unique ids, links and images that resolve inside the
 * repository, and `user-docs/en/` is either empty or mirrors `user-docs/de/` article by article.
 * The developer docs say where user docs live and that they change with user-facing changes.
 */
const ROOT = resolve(process.cwd(), '..') // vitest runs in frontend/
const USER_DOCS = resolve(ROOT, 'user-docs')
const FIELDS = ['id', 'title', 'description', 'section', 'order'] as const
const V1_ARTICLES = 6

interface Article { file: string, meta: Record<string, string>, body: string }

/** Every Markdown file below a folder, recursively; none when the folder does not exist. */
function markdownFiles(dir: string): string[] {
  if (!existsSync(dir)) return []
  return readdirSync(dir).flatMap(name => {
    const path = join(dir, name)
    if (statSync(path).isDirectory()) return markdownFiles(path)
    return name.endsWith('.md') ? [path] : []
  })
}

/** Splits a file into its `---` frontmatter (flat `key: value` lines) and the body. */
function parse(file: string): Article {
  const text = readFileSync(file, 'utf8').replace(/\r\n/g, '\n')
  const meta: Record<string, string> = {}
  if (!text.startsWith('---\n')) return { file, meta, body: text }
  const end = text.indexOf('\n---', 4)
  if (end < 0) return { file, meta, body: text }
  for (const line of text.slice(4, end).split('\n')) {
    const colon = line.indexOf(':')
    if (colon > 0) meta[line.slice(0, colon).trim()] = line.slice(colon + 1).trim().replace(/^["']|["']$/g, '')
  }
  return { file, meta, body: text.slice(end + 4) }
}

function articles(lang: string): Article[] {
  return markdownFiles(join(USER_DOCS, lang)).map(parse)
}

/** Relative link and image targets of a Markdown body (Markdown link syntax, no external URLs). */
function localTargets(body: string): string[] {
  return [...body.matchAll(/!?\[[^\]]*\]\(([^)\s]+)(?:\s+"[^"]*")?\)/g)]
    .map(match => match[1] ?? '')
    .filter(target => !/^(?:[a-z]+:|#|\/\/)/i.test(target))
    .map(target => decodeURIComponent(target.split('#')[0] ?? ''))
    .filter(target => target !== '')
}

describe('user docs (user-docs/)', () => {
  it('holds the six v1 guides in German', () => {
    expect(articles('de').length).toBeGreaterThanOrEqual(V1_ARTICLES)
  })

  it('gives every article a complete frontmatter with a numeric order', () => {
    const all = [...articles('de'), ...articles('en')]
    expect(all.length).toBeGreaterThanOrEqual(V1_ARTICLES)
    const gaps = all.flatMap(article => FIELDS
      .filter(field => !article.meta[field])
      .map(field => `${relative(ROOT, article.file)}: ${field}`))
    expect(gaps).toEqual([])
    const badOrder = all.filter(article => !Number.isFinite(Number(article.meta.order))).map(article => relative(ROOT, article.file))
    expect(badOrder).toEqual([])
  })

  it('uses every id (and slug) only once per language', () => {
    expect(articles('de').length).toBeGreaterThanOrEqual(V1_ARTICLES)
    for (const lang of ['de', 'en']) {
      const ids = articles(lang).map(article => article.meta.id)
      expect(ids.filter((id, index) => ids.indexOf(id) !== index), lang).toEqual([])
    }
  })

  it('links only to files and images that exist', () => {
    const all = [...articles('de'), ...articles('en')]
    expect(all.length).toBeGreaterThanOrEqual(V1_ARTICLES)
    const broken = all.flatMap(article => localTargets(article.body)
      .filter(target => !existsSync(resolve(dirname(article.file), target)))
      .map(target => `${relative(ROOT, article.file)} → ${target}`))
    expect(broken).toEqual([])
  })

  it('keeps English either empty or a mirror of the German articles by id', () => {
    const de = articles('de').map(article => article.meta.id).sort()
    expect(de.length).toBeGreaterThanOrEqual(V1_ARTICLES)
    const en = articles('en').map(article => article.meta.id).sort()
    if (en.length > 0) expect(en, 'user-docs/en/ must contain exactly the ids of user-docs/de/').toEqual(de)
  })

  it('is explained next to the developer docs in README.md, docs/README.md and AGENTS.md', () => {
    const missing = ['README.md', 'docs/README.md', 'AGENTS.md']
      .filter(file => !readFileSync(resolve(ROOT, file), 'utf8').includes('user-docs/'))
    expect(missing).toEqual([])
  })
})
