import { describe, expect, it } from 'vitest'
import { documentContentChanged, type DocumentContentSource } from './documentContent.ts'

const original: DocumentContentSource = {
  customerId: 4,
  documentTypeId: 2,
  invoiceNumber: 'AN-2026-021',
  documentStatusId: 2,
  invoiceDate: '2026-12-01',
  dueDate: null,
  offerValidUntil: '2026-12-31',
  workStartDate: '2026-12-02',
  workEndDate: null,
  notes: '',
  taxTreatment: 'STANDARD',
  taxRate: 19,
  taxExemptionReason: '',
  templateId: null,
  paidDate: null,
  items: [{
    id: 7,
    itemType: 'SERVICE',
    itemId: 3,
    itemName: 'Beratung',
    itemDescription: 'Vor Ort',
    quantity: 1,
    unitPrice: 100,
    unit: 'Std',
    taxRate: 19,
    unbilledItemId: null,
    children: []
  }]
}

describe('documentContentChanged', () => {
  it('ignores status, number, payment data, ids and equivalent API form values', () => {
    const edited = {
      ...original,
      customerId: '4',
      dueDate: '2026-12-31',
      taxRate: '19',
      invoiceNumber: 'client-value-is-not-content',
      documentStatusId: 4,
      paidDate: '2026-12-17',
      items: [{
        ...(original.items as Array<Record<string, unknown>>)[0],
        id: null,
        itemType: 'service',
        quantity: '1.00',
        unitPrice: '100.00'
      }]
    }

    expect(documentContentChanged(original, edited)).toBe(false)
  })

  it.each([
    ['customer', { customerId: 5 }],
    ['document date', { invoiceDate: '2026-12-03' }],
    ['deadline', { offerValidUntil: '2027-01-01' }],
    ['service start', { workStartDate: '2026-12-04' }],
    ['service end', { workEndDate: '2026-12-05' }],
    ['notes', { notes: 'Neue Absprachen' }],
    ['tax treatment', { taxTreatment: 'TAX_EXEMPT' }],
    ['tax rate', { taxRate: 7 }],
    ['exemption reason', { taxExemptionReason: '§ 4 UStG' }],
    ['template', { templateId: 12 }]
  ])('detects a change to %s', (_label, change) => {
    expect(documentContentChanged(original, { ...original, ...change })).toBe(true)
  })

  it.each(['REVERSE_CHARGE', 'TAX_EXEMPT'])('ignores the unused document tax rate for %s', taxTreatment => {
    const withoutVat = { ...original, taxTreatment, taxRate: 0 }
    expect(documentContentChanged(withoutVat, { ...withoutVat, taxRate: 19 })).toBe(false)
  })

  it('compares the effective deadline for a quote and ignores deadlines on cost calculations', () => {
    const inconsistentOffer = {
      ...original,
      dueDate: '2026-12-20',
      offerValidUntil: '2026-12-31'
    }
    expect(documentContentChanged(inconsistentOffer, {
      ...inconsistentOffer,
      offerValidUntil: '2027-01-31'
    })).toBe(true)

    const calculation = { ...original, documentTypeId: 3, dueDate: null, offerValidUntil: null }
    expect(documentContentChanged(calculation, {
      ...calculation,
      dueDate: '2027-01-31',
      offerValidUntil: '2027-01-31'
    })).toBe(false)
  })

  it.each([
    ['description', { itemDescription: 'Neue Beschreibung' }],
    ['price', { unitPrice: 125 }],
    ['quantity', { quantity: 2 }],
    ['line VAT', { taxRate: 7 }],
    ['unit', { unit: 'Pauschal' }],
    ['unbilled reference', { unbilledItemId: 45 }]
  ])('detects a line-item %s change, including price-only edits', (_label, change) => {
    const [item] = original.items as Array<Record<string, unknown>>
    const edited = { ...original, items: [{ ...item, ...change }] }
    expect(documentContentChanged(original, edited)).toBe(true)
  })

  it('detects changes in nested line trees', () => {
    const [item] = original.items as Array<Record<string, unknown>>
    const edited = {
      ...original,
      items: [{ ...item, children: [{ itemType: 'article', itemName: 'Material', unitPrice: 5 }] }]
    }
    expect(documentContentChanged(original, edited)).toBe(true)
  })
})
