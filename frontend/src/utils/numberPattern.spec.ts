// @vitest-environment node -- pure logic, no DOM
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { DEFAULT_PATTERN, formatNumber, isValidPattern, parsePattern } from './numberPattern.ts'

/** The cases the server's NumberPattern is checked against too (NumberPatternParityTest). */
interface Cases {
  valid: { pattern: string, prefix: string, date: string, sequence: number, number: string, hasYear: boolean }[]
  invalid: string[]
}

const cases = JSON.parse(
  readFileSync(resolve(process.cwd(), '../backend/src/test/resources/number-pattern/cases.json'), 'utf8')
) as Cases

describe('number structures like the server (number-pattern/cases.json, #82)', () => {
  it.each(cases.valid)('$pattern gives $number', ({ pattern, prefix, date, sequence, number, hasYear }) => {
    const parsed = parsePattern(pattern)
    expect(formatNumber(parsed, prefix, date, sequence)).toBe(number)
    expect(parsed.hasYear).toBe(hasYear)
  })

  it.each(cases.invalid)('refuses "%s"', pattern => {
    expect(isValidPattern(pattern)).toBe(false)
  })

  it('has the structure every type had before as its default', () => {
    expect(formatNumber(parsePattern(DEFAULT_PATTERN), 'RE', '2026-03-09', 7)).toBe('RE-2026-007')
  })
})
