// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, expect, it } from 'vitest'
import { catalogLine, itemFromApi, itemToApi, lineFromEarlier, lineFromUnbilled, unbilledIdsOf } from './formItems.ts'

describe('formItems: the lines of the document form', () => {
  it('reads a stored line with its sub-items and sends it back without its form key', () => {
    const stored = { id: 4, itemType: 'service', itemId: 7, itemName: 'Montage', quantity: 2, unitPrice: '45.00', unit: 'Std', taxRate: '7.00',
      children: [{ id: 5, itemType: 'article', itemId: 3, itemName: 'Kabel', quantity: 1, unitPrice: 2.5, taxRate: null, children: [] }] }
    const line = itemFromApi(stored)
    expect(line).toMatchObject({ id: 4, unitPrice: 45, taxRate: 7 })
    expect(line._key).toMatch(/^item-/)
    expect(line.children[0]).toMatchObject({ id: 5, taxRate: 19 })
    const sent = itemToApi(line)
    expect(sent).not.toHaveProperty('_key')
    expect(sent).toMatchObject({ id: 4, itemType: 'service', quantity: 2, unitPrice: 45, taxRate: 7 })
    expect(sent.children[0]).toMatchObject({ id: 5, itemName: 'Kabel' })
  })

  it('makes a new line from a catalog article or service', () => {
    expect(catalogLine('article', { id: 3, name: 'Kabel', salesPrice: 2.5, taxRate: 19 }))
      .toMatchObject({ itemType: 'article', itemId: 3, quantity: 1, unitPrice: 2.5, unit: 'Stk', children: [] })
    expect(catalogLine('service', { id: 7, name: 'Montage', hourlyRate: 45, unit: 'h', taxRate: '7' }))
      .toMatchObject({ itemType: 'service', unitPrice: 45, unit: 'h', taxRate: 7 })
  })

  it('takes a line of an earlier document over as a new line', () => {
    const line = lineFromEarlier({ documentId: 9, documentNumber: 'RE-1', itemType: 'service', itemId: 7, itemName: 'Montage',
      unit: 'Std', quantity: 3, unitPrice: 65, taxRate: 19 })
    expect(line).toMatchObject({ itemType: 'service', itemId: 7, itemName: 'Montage', quantity: 3, unitPrice: 65, taxRate: 19 })
    expect(line).not.toHaveProperty('id')
    expect(line).not.toHaveProperty('documentId')
  })

  it('bills unbilled work by a line that carries the row, and keeps the reference through the form', () => {
    const line = lineFromUnbilled({ id: 12, itemType: 'article', itemId: 0, itemName: 'Silikon', unit: 'Kartusche', quantity: 3, unitPrice: 8.9, taxRate: 19 })
    expect(line).toMatchObject({ unbilledItemId: 12, itemName: 'Silikon', quantity: 3, unitPrice: 8.9 })
    expect(line).not.toHaveProperty('id')
    expect(itemToApi(line).unbilledItemId).toBe(12)
    expect(itemFromApi({ id: 1, itemName: 'X', unbilledItemId: 12 }).unbilledItemId).toBe(12)
    expect(itemToApi(lineFromEarlier({ itemName: 'Y' })).unbilledItemId).toBeNull()
    expect(unbilledIdsOf([line, { _key: 'a', children: [{ _key: 'b', unbilledItemId: 4 }] }])).toEqual([12, 4])
  })
})
