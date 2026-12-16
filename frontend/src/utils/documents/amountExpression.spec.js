// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, expect, it } from 'vitest'
import { evaluateAmount, formatAmount } from './amountExpression.ts'

const value = (text, scale = 4) => {
  const result = evaluateAmount(text, scale)
  return result.ok ? result.value : result.error
}

describe('evaluateAmount: arithmetic in the quantity and price fields', () => {
  it('reads plain numbers with comma or point', () => {
    expect(value('3,5')).toBe(3.5)
    expect(value('3.5')).toBe(3.5)
    expect(value(' 12 ')).toBe(12)
    expect(evaluateAmount('12', 4)).toEqual({ ok: true, value: 12, calculated: false })
  })

  it('calculates with × * x : / + - and parentheses, point before line', () => {
    expect(value('3,5 × 4,2')).toBe(14.7) // a wall to paint, not 14.700000000000001
    expect(value('3,5*4,2')).toBe(14.7)
    expect(value('3,5 x 4,2')).toBe(14.7)
    expect(value('2 * 45 + 15')).toBe(105)
    expect(value('15 + 2 * 45')).toBe(105)
    expect(value('(3 + 4,5) / 2')).toBe(3.75)
    expect(value('10 : 4')).toBe(2.5)
    expect(value('10 ÷ 4')).toBe(2.5)
    expect(value('8 - 2,5')).toBe(5.5)
    expect(value('-2 + 5')).toBe(3)
    expect(evaluateAmount('2 × 3', 4)).toEqual({ ok: true, value: 6, calculated: true })
  })

  it('rounds a calculation half up to the field, on the decimal value', () => {
    expect(value('10 / 3')).toBe(3.3333)
    expect(value('2 / 3')).toBe(0.6667)
    expect(value('2,01 / 2', 2)).toBe(1.01) // 1,005: binary 1.00499… must still round up
    expect(value('100 / 3', 2)).toBe(33.33)
  })

  it('refuses a plain number with more places than the field keeps, instead of rounding it', () => {
    expect(value('0,12345')).toBe('tooPrecise')
    expect(value('1,234', 2)).toBe('tooPrecise')
    expect(value('0,1234')).toBe(0.1234)
  })

  it('says why a text is no amount', () => {
    expect(value('')).toBe('invalid')
    expect(value('abc')).toBe('invalid')
    expect(value('3,5 ×')).toBe('invalid')
    expect(value('(2 + 3')).toBe('invalid')
    expect(value('1.234,5')).toBe('invalid') // thousands separators are ambiguous: refused
    expect(value('2 / 0')).toBe('divisionByZero')
    expect(value('2 - 5')).toBe('negative')
  })
})

describe('formatAmount', () => {
  it('shows a stored value with a decimal comma', () => {
    expect(formatAmount(3.5)).toBe('3,5')
    expect(formatAmount(45)).toBe('45')
    expect(formatAmount('0.125')).toBe('0,125')
    expect(formatAmount(null)).toBe('')
  })
})
