// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { lineTotal, lineTotalCents, taxCents, toCents } from './money.ts'
import { calculateVat } from './vat.ts'

// The same cases as MoneyParityTest in the backend (Prüfbericht F4); Vitest runs from frontend/.
const CASES = JSON.parse(readFileSync(
  resolve(process.cwd(), '../backend/src/test/resources/money-parity/cases.json'),
  'utf8'
))

describe('money: the same cents as the backend', () => {
  it.each(CASES.lines)('$quantity × $unitPrice = $total', ({ quantity, unitPrice, total }) => {
    expect(lineTotal(quantity, unitPrice)).toBe(Number(total))
    // as the editor holds them: numbers, not text
    expect(lineTotal(Number(quantity), Number(unitPrice))).toBe(Number(total))
  })

  it.each(CASES.documents)('$name', ({ treatment, items, net, tax, gross }) => {
    const totals = calculateVat(items, treatment)
    expect(totals.net).toBe(Number(net))
    expect(totals.tax).toBe(Number(tax))
    expect(totals.gross).toBe(Number(gross))
  })

  it('rounds half away from zero, like Java HALF_UP', () => {
    expect(toCents('0.005')).toBe(1n)
    expect(toCents('0.0049')).toBe(0n)
    expect(toCents('-0.005')).toBe(-1n)
    expect(toCents(1.005)).toBe(101n) // the binary 1.005 is 1.00499…; the text is what counts
    expect(taxCents(250n, 19)).toBe(48n) // 0.475 → 0.48
  })

  it('reads empty, invalid and exponent input', () => {
    expect(lineTotalCents('', 10)).toBe(0n)
    expect(lineTotalCents(null, 10)).toBe(0n)
    expect(lineTotalCents('abc', 10)).toBe(0n)
    expect(lineTotalCents(1e-7, 1e7)).toBe(100n)
  })

  it('agrees with exact cent arithmetic where floating point did not (668 of 10 000 prices at 1.5)', () => {
    for (let cents = 1; cents <= 10000; cents++) {
      // 1.5 × price in whole cents, half up: (15 × cents + 5) / 10, in integers only
      expect(lineTotalCents(1.5, cents / 100)).toBe(BigInt(Math.floor((cents * 15 + 5) / 10)))
    }
  })
})
