// @vitest-environment node -- pure logic, no DOM
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { VARIABLE_REGISTRY } from './variableRegistry.ts'
import { buildPreviewVariables } from './invoiceVariables.ts'
import { SAMPLE_DATA } from './templatePreview.js'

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

/**
 * `skonto_hinweis` (#142, user decision): like `kleinunternehmer_hinweis` a complete German
 * sentence or empty, so a template never prints an incomplete line for a document without Skonto.
 * It names the deadline (`skonto_frist`) and the percent (`skonto_prozent`).
 */
describe('Skonto notice', () => {
  it('is offered in the payment group with a label in both languages', () => {
    expect(VARIABLE_REGISTRY.find(v => v.name === 'skonto_hinweis')?.category).toBe('Payment')
    for (const locale of ['de', 'en']) {
      const messages = JSON.parse(readFileSync(resolve(process.cwd(), `src/locales/${locale}.json`), 'utf8'))
      expect(messages.variables?.labels?.skonto_hinweis, locale).toEqual(expect.any(String))
      expect(messages.variables.labels.skonto_hinweis.length, locale).toBeGreaterThan(0)
    }
  })

  it('is a complete sentence in the preview of a document with Skonto', () => {
    const { variables } = buildPreviewVariables({
      invoice: { invoiceDate: '2026-03-01', dueDate: '2026-03-31', cashDiscountPercent: 2, cashDiscountDays: 10 }
    })

    expect(variables.skonto_hinweis).toBe('Bei Zahlung bis 11.03.2026 gewähren wir 2 % Skonto.')
  })

  it('uses the formatted percent of skonto_prozent', () => {
    const { variables } = buildPreviewVariables({
      invoice: { invoiceDate: '2026-03-01', cashDiscountPercent: 2.5, cashDiscountDays: 10 }
    })

    expect(variables.skonto_hinweis).toBe(`Bei Zahlung bis 11.03.2026 gewähren wir ${variables.skonto_prozent} % Skonto.`)
    expect(String(variables.skonto_hinweis)).toMatch(/ 2,50? % Skonto\.$/)
  })

  it('is empty without Skonto and without a deadline', () => {
    const none = buildPreviewVariables({ invoice: { invoiceDate: '2026-03-01' } }).variables
    const noDate = buildPreviewVariables({ invoice: { cashDiscountPercent: 2, cashDiscountDays: 10 } }).variables

    expect(none, 'the preview knows the notice').toHaveProperty('skonto_hinweis')
    expect(none.skonto_hinweis).toBe('')
    expect(noDate.skonto_hinweis).toBe('')
  })

  it('has a sentence as sample data', () => {
    expect(String(SAMPLE_DATA.skonto_hinweis ?? '')).toMatch(/^Bei Zahlung bis \d{2}\.\d{2}\.\d{4} gewähren wir [\d,]+ % Skonto\.$/)
  })

  it('is documented in variables.md and recommended over a line of the single variables', () => {
    const docs = readFileSync(resolve(process.cwd(), '../docs/reference/variables.md'), 'utf8')

    expect(docs).toContain('`skonto_hinweis`')
    const section = docs.slice(docs.indexOf('`skonto_hinweis`'))
    expect(section).toMatch(/Bei Zahlung bis/)
    expect(docs).toMatch(/\{\{skonto_hinweis\}\}/)
  })
})
