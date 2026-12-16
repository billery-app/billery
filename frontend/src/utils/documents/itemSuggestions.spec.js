// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, expect, it } from 'vitest'
import {
  buildLineItemFromSuggestion,
  collectDocumentItemKeys,
  linkedCatalogIds,
  partitionCatalogByIds,
  suggestionKey,
  suggestionsForItem
} from './itemSuggestions.ts'

const articles = [
  { id: 10, name: 'Eiche-Parkett', description: 'Massivholz', salesPrice: 49.5, unit: 'm²', taxRate: 19 },
  { id: 11, name: 'Sockelleiste', description: 'Weiß', salesPrice: 6.2, unit: 'm', taxRate: 19 }
]

const services = [
  { id: 20, name: 'Parkett verlegen', description: 'Inkl. Trittschall', hourlyRate: 75, unit: 'Std', taxRate: 19, articleId: 10 },
  { id: 21, name: 'Parkett ölen', description: 'Zwei Schichten', hourlyRate: 60, unit: 'Std', taxRate: 19, articleId: 10 },
  { id: 22, name: 'Beratung', description: 'Vor Ort', hourlyRate: 90, unit: 'Std', taxRate: 19, articleId: null }
]

describe('itemSuggestions (#79)', () => {
  it('suggests the linked article when a service has articleId', () => {
    const line = { itemType: 'service', itemId: 20 }
    const result = suggestionsForItem(line, articles, services, [line])
    expect(result).toHaveLength(1)
    expect(result[0]).toMatchObject({
      key: 'article:10',
      itemType: 'article',
      itemId: 10,
      name: 'Eiche-Parkett',
      unitPrice: 49.5,
      unit: 'm²',
      taxRate: 19
    })
  })

  it('suggests every service linked to an article', () => {
    const line = { itemType: 'article', itemId: 10 }
    const result = suggestionsForItem(line, articles, services, [line])
    expect(result.map(s => s.key)).toEqual(['service:20', 'service:21'])
  })

  it('omits items already present at the top level or as a sub-item', () => {
    const articleLine = {
      itemType: 'article',
      itemId: 10,
      children: [{ itemType: 'service', itemId: 20 }]
    }
    const result = suggestionsForItem(articleLine, articles, services, [articleLine])
    expect(result.map(s => s.key)).toEqual(['service:21'])
  })

  it('omits dismissed suggestions', () => {
    const line = { itemType: 'article', itemId: 10 }
    const result = suggestionsForItem(line, articles, services, [line], new Set(['service:20']))
    expect(result.map(s => s.key)).toEqual(['service:21'])
  })

  it('returns nothing for custom lines or unlinked items', () => {
    expect(suggestionsForItem({ itemType: 'custom', itemId: 0 }, articles, services, [])).toEqual([])
    expect(suggestionsForItem({ itemType: 'service', itemId: 22 }, articles, services, [])).toEqual([])
    expect(suggestionsForItem({ itemType: 'article', itemId: 11 }, articles, services, [])).toEqual([])
  })

  it('collects keys across nested children', () => {
    const keys = collectDocumentItemKeys([
      { itemType: 'article', itemId: 10, children: [{ itemType: 'SERVICE', itemId: 20 }] }
    ])
    expect([...keys].sort()).toEqual(['article:10', 'service:20'])
  })

  it('surfaces linked services first when partitioning the catalog dropdown', () => {
    const items = [{ itemType: 'article', itemId: 10 }]
    const ids = linkedCatalogIds(items, articles, services, 'service')
    expect([...ids]).toEqual([20, 21])

    const { suggested, other } = partitionCatalogByIds(services, ids)
    expect(suggested.map(s => s.id)).toEqual([20, 21])
    expect(other.map(s => s.id)).toEqual([22])
  })

  it('builds a document line item from a suggestion', () => {
    const line = buildLineItemFromSuggestion(
      {
        key: suggestionKey('service', 20),
        itemType: 'service',
        itemId: 20,
        name: 'Parkett verlegen',
        description: 'Inkl. Trittschall',
        unitPrice: 75,
        unit: 'Std',
        taxRate: 19
      },
      'k-1'
    )
    expect(line).toEqual({
      _key: 'k-1',
      itemType: 'service',
      itemId: 20,
      itemName: 'Parkett verlegen',
      itemDescription: 'Inkl. Trittschall',
      quantity: 1,
      unitPrice: 75,
      unit: 'Std',
      taxRate: 19,
      totalPrice: 75,
      parentItemId: null,
      children: []
    })
  })

  it('reminds of what usually comes along on the invoices, with how often', () => {
    const line = { itemType: 'service', itemId: 22 }
    const companions = [
      { forKey: 'service:22', itemType: 'service', itemId: 20, together: 4, total: 6 },
      { forKey: 'service:22', itemType: 'article', itemId: 11, together: 3, total: 6 },
      { forKey: 'service:20', itemType: 'article', itemId: 10, together: 5, total: 5 },
      { forKey: 'service:22', itemType: 'article', itemId: 99, together: 3, total: 6 }
    ]
    const result = suggestionsForItem(line, articles, services, [line, { itemType: 'article', itemId: 11 }], [], companions)
    expect(result.map(s => s.key)).toEqual([suggestionKey('service', 20)])
    expect(result[0].usage).toEqual({ together: 4, total: 6 })
    expect(suggestionsForItem(line, articles, services, [line], ['service:20'], companions).map(s => s.key)).toEqual(['article:11'])
  })

  it('does not repeat a fixed link as a habit', () => {
    const line = { itemType: 'service', itemId: 20 }
    const result = suggestionsForItem(line, articles, services, [line], [], [{ forKey: 'service:20', itemType: 'article', itemId: 10, together: 5, total: 5 }])
    expect(result).toHaveLength(1)
    expect(result[0].usage).toBeUndefined()
  })
})

