import { describe, expect, it } from 'vitest'
import { INVOICE, OFFER } from '../../data/documentTypes.ts'
import { resolveVariableText } from '../template/variableText.js'
import { calculateVat } from './vat.ts'
import { documentSnippetValues } from './snippetText.ts'

describe('snippet values in the document form', () => {
  const totals = calculateVat([{ quantity: 2, unitPrice: 50, taxRate: 19 }], 'STANDARD')

  it('uses the live customer, company, invoice dates and formatted totals for aliases too', () => {
    const values = documentSnippetValues(
      { customerId: 7, documentTypeId: INVOICE, dueDate: '2026-03-15', invoiceDate: '2026-03-01', notes: '<b>Text</b>' },
      { id: 7, firstName: 'Ada', lastName: 'Muster' }, { companyName: 'A & B', iban: 'DE12' }, totals
    )
    expect(resolveVariableText('{{kunde}} / {{firma}} / {{iban}} / {{notizen}}', values))
      .toBe('Ada Muster / A & B / DE12 / <b>Text</b>')
    expect(resolveVariableText('{{invoice_number}} {{rechnungsdatum}} {{due_date}}/{{gueltig_bis}}', values))
      .toBe('ENTWURF 01.03.2026 15.03.2026/')
    expect(resolveVariableText('{{netto}} + {{steuer}} = {{ gross_amount }}', values))
      .toBe('100,00 € + 19,00 € = 119,00 €')
  })

  it('does not insert the previous customer while switching documents', () => {
    const values = documentSnippetValues({ customerId: 2 }, { id: 1, firstName: 'Ada' }, null, totals)
    expect(resolveVariableText('{{kunde}}', values)).toBe('')
  })

  it('uses offer validity and leaves unavailable fields empty without preview samples', () => {
    const values = documentSnippetValues(
      { documentTypeId: OFFER, invoiceNumber: 'A-1', dueDate: '2026-12-31' }, null, null, totals
    )
    expect(resolveVariableText('{{rechnungsnummer}} {{gueltig_bis}}/{{faelligkeitsdatum}}', values))
      .toBe('A-1 31.12.2026/')
    expect(resolveVariableText('{{kunde}}{{firma}}{{mahngebuehr}}{{bic}}', values)).toBe('')
  })
})
