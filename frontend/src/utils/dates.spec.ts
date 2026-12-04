// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, expect, it } from 'vitest'
import { localToday } from './dates.ts'

describe('localToday', () => {
  it('is the local calendar day, also shortly after midnight', () => {
    expect(localToday(new Date(2026, 0, 5, 0, 30))).toBe('2026-01-05')
    expect(localToday(new Date(2026, 11, 31, 23, 59))).toBe('2026-12-31')
  })
})
