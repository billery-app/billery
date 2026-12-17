import { describe, expect, it } from 'vitest'
import { packageLineCount, packageLines, packageNet } from './packageLines.ts'

const tapJob = [
  {
    itemType: 'service', itemId: 7, quantity: '1.5000', unitPrice: null, itemName: 'Montage',
    itemDescription: 'Einbau', unit: 'Std', catalogPrice: '65.00', taxRate: '19.00',
    children: [
      { itemType: 'custom', note: 'inkl. Anfahrt', children: [] },
      { itemType: 'article', itemId: 3, quantity: '1', unitPrice: null, itemName: 'Dichtung', unit: null, catalogPrice: '2.50', taxRate: '7', children: [] }
    ]
  },
  { itemType: 'article', itemId: 3, quantity: '2', unitPrice: '79.00', itemName: 'Wasserhahn', unit: 'Stk', catalogPrice: '89.90', taxRate: '19', children: [] }
]

describe('packageLines', () => {
  it('inserts ordinary lines with the package quantities and the right price', () => {
    const [work, tap] = packageLines(tapJob)
    expect(work).toMatchObject({ itemType: 'service', itemId: 7, itemName: 'Montage', itemDescription: 'Einbau', quantity: 1.5, unitPrice: 65, unit: 'Std', taxRate: 19 })
    expect(tap).toMatchObject({ itemType: 'article', quantity: 2, unitPrice: 79, unit: 'Stk' })
    expect(work?.children?.map(child => child.itemType)).toEqual(['custom', 'article'])
    expect(work?.children?.[0]).toMatchObject({ itemName: 'inkl. Anfahrt', itemDescription: '', taxRate: 19, unitPrice: 0 })
    expect(work?.children?.[1]).toMatchObject({ unit: 'Stk', unitPrice: 2.5, taxRate: 7 })
  })

  it('keeps no link to the package and gives every line its own key', () => {
    const lines = packageLines(tapJob)
    const keys = [...lines, ...(lines[0]?.children ?? [])].map(line => line._key)
    expect(new Set(keys).size).toBe(4)
    expect(lines.every(line => !('packageId' in line) && line.id === undefined)).toBe(true)
    expect(packageLines(tapJob)[0]?._key).not.toBe(lines[0]?._key)
  })

  it('sums the net at own and catalog prices and counts sub-lines', () => {
    expect(packageNet(tapJob)).toBe(97.5 + 2.5 + 158)
    expect(packageLineCount(tapJob)).toBe(4)
    expect(packageLines(null)).toEqual([])
  })
})
