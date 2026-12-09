/**
 * The structure of a document number (#82, step 2), for the preview in Einstellungen →
 * Nummernkreise: free text with placeholders. The server builds the real numbers with the same
 * rules (`numbering/NumberPattern.java`); both are checked against
 * `backend/src/test/resources/number-pattern/cases.json`.
 *
 * Placeholders: `{präfix}` (also `{praefix}`), `{jahr}` (2026), `{jahr2}` (26), `{monat}` (01–12),
 * `{nr}` and `{nr:N}` (the counter with at least N digits, 1–9). The counter appears exactly once;
 * the text around may hold any visible characters except `/` and braces, at most 40 in all.
 */

/** The structure every type has unless changed. */
export const DEFAULT_PATTERN = '{präfix}-{jahr}-{nr:3}'

const MAX_LENGTH = 40
const TOKEN = /\{([^{}]*)\}/g
const COUNTER = /^nr(?::([1-9]))?$/
const LITERAL = /^[^/{}\s\p{Cc}]*$/u

/** One part of a pattern: literal text, or a placeholder with the counter's width. */
type Part = { literal: string } | { token: 'präfix' | 'jahr' | 'jahr2' | 'monat' | 'nr'; width: number }

/** A pattern that was read: its parts and whether it names the year. */
export interface NumberPattern {
  parts: Part[]
  hasYear: boolean
}

function addLiteral(text: string, parts: Part[]): void {
  if (!text) return
  if (!LITERAL.test(text)) throw new Error('character')
  parts.push({ literal: text })
}

/**
 * Reads a pattern.
 * @param pattern - as the user wrote it
 * @returns the pattern
 * @throws {Error} when it is not valid (the server refuses it the same way)
 */
export function parsePattern(pattern: string): NumberPattern {
  if (!pattern || !pattern.trim() || pattern.length > MAX_LENGTH) throw new Error('length')
  const parts: Part[] = []
  let at = 0
  let counters = 0
  for (const match of pattern.matchAll(TOKEN)) {
    addLiteral(pattern.slice(at, match.index), parts)
    const token = (match[1] ?? '').toLowerCase()
    const counter = COUNTER.exec(token)
    if (counter) {
      counters++
      parts.push({ token: 'nr', width: counter[1] ? Number(counter[1]) : 1 })
    } else if (token === 'präfix' || token === 'praefix') {
      parts.push({ token: 'präfix', width: 0 })
    } else if (token === 'jahr' || token === 'jahr2' || token === 'monat') {
      parts.push({ token, width: 0 })
    } else {
      throw new Error('placeholder')
    }
    at = (match.index ?? 0) + match[0].length
  }
  addLiteral(pattern.slice(at), parts)
  if (counters !== 1) throw new Error('counter')
  const hasYear = parts.some(part => 'token' in part && (part.token === 'jahr' || part.token === 'jahr2'))
  return { parts, hasYear }
}

/**
 * @param pattern - the pattern as written
 * @returns whether it can be used
 */
export function isValidPattern(pattern: string): boolean {
  try {
    parsePattern(pattern)
    return true
  } catch {
    return false
  }
}

/**
 * Builds a number like the server does.
 * @param pattern - a pattern that was read
 * @param prefix - the type's prefix
 * @param date - the date the number belongs to, ISO `yyyy-MM-dd`
 * @param sequence - the counter
 * @returns the number
 */
export function formatNumber(pattern: NumberPattern, prefix: string, date: string, sequence: number): string {
  const [year = '', month = ''] = date.split('-')
  return pattern.parts
    .map(part => {
      if ('literal' in part) return part.literal
      switch (part.token) {
        case 'präfix': return prefix
        case 'jahr': return year
        case 'jahr2': return year.slice(-2)
        case 'monat': return month
        default: return String(sequence).padStart(part.width, '0')
      }
    })
    .join('')
}
