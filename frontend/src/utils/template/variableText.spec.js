// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect } from 'vitest'
import {
  parseVariableText, variablesIn, unknownVariablesIn, resolveVariableText
} from './variableText.js'

describe('variableText', () => {
  it('parses text into text and variable segments', () => {
    const text = 'Hallo {{kunde}},\nRechnung {{ rechnungsnummer }}.'
    const segments = parseVariableText(text)
    expect(segments).toEqual([
      { type: 'text', value: 'Hallo ' },
      { type: 'var', name: 'kunde' },
      { type: 'text', value: ',\nRechnung ' },
      { type: 'var', name: 'rechnungsnummer' },
      { type: 'text', value: '.' }
    ])
  })

  it('handles empty and variable-only text', () => {
    expect(parseVariableText('')).toEqual([])
    expect(parseVariableText(null)).toEqual([])
    expect(parseVariableText('{{firma}}')).toEqual([{ type: 'var', name: 'firma' }])
  })

  it('finds unknown variables, accepting English aliases', () => {
    expect(variablesIn('{{a}} {{b}}')).toEqual(['a', 'b'])
    expect(unknownVariablesIn('{{firma}} {{client_name}} {{rechnungnummer}}')).toEqual(['rechnungnummer'])
  })

  it('resolves known variables and aliases, leaves unknown ones visible', () => {
    const values = { firma: 'ACME', kunde: 'Anna' }
    expect(resolveVariableText('{{firma}} / {{client_name}} / {{x}}', values)).toBe('ACME / Anna / {{x}}')
    expect(resolveVariableText(42, values)).toBe(42)
  })
})
