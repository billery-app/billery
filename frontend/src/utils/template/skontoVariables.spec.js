// @vitest-environment node -- pure logic, no DOM
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { VARIABLE_REGISTRY } from './variableRegistry.ts'
import { buildPreviewVariables } from './invoiceVariables.ts'

/**
 * The Skonto variables of #142: offered in the "Zahlung" group, filled in the editor preview from
 * the document's Skonto (`cashDiscountPercent`, `cashDiscountDays`, counted from the invoice date)
 * and documented. Without Skonto they are empty: no sample data, no fallback.
 */
const SKONTO = ['skonto_prozent', 'skonto_tage', 'skonto_frist']

describe('Skonto variables', () => {
  it('are offered in the payment group', () => {
    for (const name of SKONTO) {
      expect(VARIABLE_REGISTRY.find(v => v.name === name)?.category, name).toBe('Payment')
    }
  })

  it('show the Skonto of the document in the preview', () => {
    const { variables } = buildPreviewVariables({
      invoice: { invoiceDate: '2026-03-01', dueDate: '2026-03-31', cashDiscountPercent: 2.5, cashDiscountDays: 10 }
    })

    expect(String(variables.skonto_prozent)).toMatch(/^2,50?$/)
    expect(String(variables.skonto_tage)).toBe('10')
    expect(variables.skonto_frist).toBe('11.03.2026')
  })

  it('are empty for a document without Skonto', () => {
    const { variables } = buildPreviewVariables({ invoice: { invoiceDate: '2026-03-01' } })

    for (const name of SKONTO) {
      expect(variables[name], name).toBe('')
    }
  })

  it('are documented in variables.md', () => {
    const docs = readFileSync(resolve(process.cwd(), '../docs/reference/variables.md'), 'utf8')
    for (const name of SKONTO) {
      expect(docs, name).toContain(`\`${name}\``)
    }
  })
})
