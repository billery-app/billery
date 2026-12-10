// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect } from 'vitest'
import { SAMPLE_DATA } from './templatePreview.js'
import { VARIABLE_REGISTRY } from './variableRegistry.ts'

describe('SAMPLE_DATA', () => {
  it('has a value for every variable the picker offers, so the preview never shows a gap', () => {
    const missing = VARIABLE_REGISTRY.map(v => v.name).filter(name => SAMPLE_DATA[name] === undefined || SAMPLE_DATA[name] === '')
    expect(missing).toEqual([])
  })

  it('adds up: net plus tax at the rate gives the total', () => {
    const { netto, steuersatz, steuer, betrag } = SAMPLE_DATA
    expect(netto * steuersatz / 100).toBe(steuer)
    expect(netto + steuer).toBe(betrag)
  })
})
