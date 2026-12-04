// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { afterEach, describe, expect, it } from 'vitest'
import { applyLanguage } from '../i18n/index.js'
import { formatCurrency, formatDate, formatDateTime, formatNumber, uiLocale } from './format.ts'

/** Intl writes a no-break space between amount and euro sign; compare with plain spaces. */
const plain = (text: string) => text.replace(/[\u00a0\u202f]/g, ' ')

afterEach(() => {
  applyLanguage('de')
})

describe('formatCurrency', () => {
  it.each([
    [1234.56, '1.234,56 €'],
    [0, '0,00 €'],
    ['0.00', '0,00 €'],
    [-50, '-50,00 €'],
    ['99.9', '99,90 €']
  ])('%j → %s', (value, expected) => {
    expect(plain(formatCurrency(value))).toBe(expected)
  })

  it.each([null, undefined, '', 'abc', NaN])('a missing amount (%j) gives the fallback', value => {
    expect(formatCurrency(value)).toBe('-')
    expect(formatCurrency(value, '')).toBe('')
  })
})

describe('formatNumber', () => {
  it.each([
    [1.5, {}, '1,5'],
    [2, { maximumFractionDigits: 4 }, '2'],
    [12, { minimumFractionDigits: 2 }, '12,00'],
    [0, { minimumFractionDigits: 2 }, '0,00']
  ])('%j with %j → %s', (value, options, expected) => {
    expect(formatNumber(value, options)).toBe(expected)
  })

  it('gives the fallback for a missing number', () => {
    expect(formatNumber(null)).toBe('-')
  })
})

describe('formatDate', () => {
  it.each([
    ['2026-01-05', '05.01.2026'],
    ['2026-12-31', '31.12.2026'],
    ['2026-03-15T10:30:00', '15.03.2026'],
    ['2026-03-15 10:30:00', '15.03.2026']
  ])('%s → %s', (value, expected) => {
    expect(formatDate(value)).toBe(expected)
  })

  it('reads a day without time as that local day', () => {
    // UTC midnight would be the 4th in any timezone west of Greenwich
    expect(formatDate('2026-01-05')).toBe('05.01.2026')
    expect(new Date(2026, 0, 5).getDate()).toBe(5)
  })

  it.each([null, undefined, '', 'kein Datum'])('a missing date (%j) gives the fallback', value => {
    expect(formatDate(value)).toBe('-')
    expect(formatDate(value, '')).toBe('')
  })
})

describe('formatDateTime', () => {
  it('formats short and medium in German', () => {
    expect(formatDateTime('2026-11-19 14:05:00')).toBe('19.11.2026, 14:05')
    expect(formatDateTime('2026-11-19T14:05:00', 'medium')).toBe('19.11.2026, 14:05')
  })

  it('gives the fallback for a missing value', () => {
    expect(formatDateTime(null)).toBe('-')
    expect(formatDateTime(undefined, 'medium', '')).toBe('')
  })
})

describe('the interface language decides the format (#15)', () => {
  it('formats in English after a switch', () => {
    applyLanguage('en')
    expect(uiLocale()).toBe('en-GB')
    expect(plain(formatCurrency(1234.5))).toBe('€1,234.50')
    expect(formatNumber(1.5)).toBe('1.5')
    expect(formatDate('2026-01-05')).toBe('05/01/2026')
  })
})
