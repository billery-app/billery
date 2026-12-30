import type { components } from '../../api/schema'
import type { CatalogPriceResolver } from './customerPresets.ts'

export type CatalogArticle = components['schemas']['ArticleDto']
export type CatalogService = components['schemas']['ServiceDto']

export type SuggestionItemType = 'article' | 'service'

export interface DocumentItemLike {
  itemType?: string | null
  itemId?: number | null
  children?: DocumentItemLike[] | null
}

export interface ItemSuggestion {
  key: string
  itemType: SuggestionItemType
  itemId: number
  name: string
  description: string
  unitPrice: number
  unit: string
  taxRate: number
  /** For a usual companion: on how many of the invoices with the line it was billed too. */
  usage?: { together: number, total: number }
}

/** A catalog item that usually comes along with another (`GET /api/catalog/companions`). */
export interface Companion {
  forKey?: string
  itemType?: string
  itemId?: number
  together?: number
  total?: number
}

export type DocumentLineItem = {
  _key: string
  itemType: SuggestionItemType
  itemId: number
  itemName: string
  itemDescription: string
  quantity: number
  unitPrice: number
  unit: string
  taxRate: number
  totalPrice: number
  parentItemId: number | null
  children: DocumentLineItem[]
}

/** Stable identifier for a catalog item on a document (`"article:4"`, `"service:7"`). */
export function suggestionKey(itemType: SuggestionItemType, itemId: number): string {
  return `${itemType}:${itemId}`
}

function normalizeItemType(raw?: string | null): SuggestionItemType | null {
  const lower = (raw || '').toLowerCase()
  if (lower === 'article' || lower === 'service') return lower
  return null
}

function toPositiveId(value: unknown): number | null {
  const num = Number(value)
  return Number.isFinite(num) && num > 0 ? num : null
}

/**
 * Collects every catalog item already present on a document (top-level lines and sub-items)
 * so linked suggestions disappear once adopted and never propose duplicates.
 */
export function collectDocumentItemKeys(
  items?: readonly DocumentItemLike[] | null,
  acc: Set<string> = new Set()
): Set<string> {
  if (!Array.isArray(items)) return acc
  for (const item of items) {
    const type = normalizeItemType(item?.itemType)
    const id = toPositiveId(item?.itemId)
    if (type && id !== null) {
      acc.add(suggestionKey(type, id))
    }
    if (Array.isArray(item?.children) && item.children.length > 0) {
      collectDocumentItemKeys(item.children, acc)
    }
  }
  return acc
}

function toArticleSuggestion(article: CatalogArticle, priceFor?: CatalogPriceResolver): ItemSuggestion | null {
  const id = toPositiveId(article.id)
  if (id === null) return null
  return {
    key: suggestionKey('article', id),
    itemType: 'article',
    itemId: id,
    name: article.name || '',
    description: article.description || '',
    unitPrice: priceFor ? priceFor('article', id, article.salesPrice) : Number(article.salesPrice ?? 0),
    unit: article.unit || 'Stk',
    taxRate: Number(article.taxRate ?? 19)
  }
}

function toServiceSuggestion(service: CatalogService, priceFor?: CatalogPriceResolver): ItemSuggestion | null {
  const id = toPositiveId(service.id)
  if (id === null) return null
  return {
    key: suggestionKey('service', id),
    itemType: 'service',
    itemId: id,
    name: service.name || '',
    description: service.description || '',
    unitPrice: priceFor ? priceFor('service', id, service.hourlyRate) : Number(service.hourlyRate ?? 0),
    unit: service.unit || 'Std',
    taxRate: Number(service.taxRate ?? 19)
  }
}

/**
 * Matching linked catalog items for one line of a document (#79):
 * - a service with `articleId` suggests that article;
 * - an article suggests every service whose `articleId` points to it.
 *
 * Items already present anywhere on the document or explicitly dismissed in this editor session
 * are left out.
 */
export function suggestionsForItem(
  item: DocumentItemLike | null | undefined,
  articles: readonly CatalogArticle[],
  services: readonly CatalogService[],
  allItems: readonly DocumentItemLike[],
  dismissedKeys?: ReadonlySet<string> | readonly string[],
  companions: readonly Companion[] = [],
  priceFor?: CatalogPriceResolver
): ItemSuggestion[] {
  const type = normalizeItemType(item?.itemType)
  const id = toPositiveId(item?.itemId)
  if (!type || id === null) return []

  const present = collectDocumentItemKeys(allItems)
  const dismissed =
    dismissedKeys instanceof Set ? dismissedKeys : new Set(dismissedKeys || [])
  const results = [...linkedSuggestions(type, id, articles, services, present, dismissed, priceFor)]
  // what usually comes along on the invoices (the reminder of a forgotten line)
  for (const companion of companions) {
    if (companion.forKey !== suggestionKey(type, id)) continue
    const companionId = toPositiveId(companion.itemId)
    const article = companion.itemType === 'article' ? articles.find(a => toPositiveId(a.id) === companionId) : undefined
    const service = companion.itemType === 'service' ? services.find(s => toPositiveId(s.id) === companionId) : undefined
    const suggestion = article ? toArticleSuggestion(article, priceFor) : service ? toServiceSuggestion(service, priceFor) : null
    if (!suggestion || present.has(suggestion.key) || dismissed.has(suggestion.key) || results.some(r => r.key === suggestion.key)) continue
    results.push({ ...suggestion, usage: { together: Number(companion.together), total: Number(companion.total) } })
  }
  return results
}

/** The suggestions of the fixed links (#79): a service's article, an article's services. */
function linkedSuggestions(
  type: SuggestionItemType,
  id: number,
  articles: readonly CatalogArticle[],
  services: readonly CatalogService[],
  present: ReadonlySet<string>,
  dismissed: ReadonlySet<string>,
  priceFor?: CatalogPriceResolver
): ItemSuggestion[] {
  const results: ItemSuggestion[] = []

  if (type === 'service') {
    const service = services.find(s => toPositiveId(s.id) === id)
    const linkedArticleId = toPositiveId(service?.articleId)
    if (linkedArticleId !== null) {
      const article = articles.find(a => toPositiveId(a.id) === linkedArticleId)
      const suggestion = article ? toArticleSuggestion(article, priceFor) : null
      if (suggestion && !present.has(suggestion.key) && !dismissed.has(suggestion.key)) {
        results.push(suggestion)
      }
    }
    return results
  }

  for (const service of services) {
    if (toPositiveId(service.articleId) !== id) continue
    const suggestion = toServiceSuggestion(service, priceFor)
    if (suggestion && !present.has(suggestion.key) && !dismissed.has(suggestion.key)) {
      results.push(suggestion)
    }
  }
  return results
}

function collectFlatItems(
  items: readonly DocumentItemLike[] | null | undefined,
  acc: DocumentItemLike[] = []
): DocumentItemLike[] {
  if (!Array.isArray(items)) return acc
  for (const item of items) {
    if (!item) continue
    acc.push(item)
    if (Array.isArray(item.children) && item.children.length > 0) {
      collectFlatItems(item.children, acc)
    }
  }
  return acc
}

/**
 * IDs of linked articles or services matching the lines currently on the document (not yet added
 * and not dismissed). Used to surface matching entries at the top of the document item dropdowns.
 */
export function linkedCatalogIds(
  allItems: readonly DocumentItemLike[],
  articles: readonly CatalogArticle[],
  services: readonly CatalogService[],
  targetType: SuggestionItemType,
  dismissedKeys?: ReadonlySet<string> | readonly string[]
): Set<number> {
  const ids = new Set<number>()
  for (const item of collectFlatItems(allItems)) {
    for (const suggestion of suggestionsForItem(item, articles, services, allItems, dismissedKeys)) {
      if (suggestion.itemType === targetType) {
        ids.add(suggestion.itemId)
      }
    }
  }
  return ids
}

/**
 * Splits a catalog list into matching linked entries (shown first) and the remaining entries,
 * keeping each group's original order.
 */
export function partitionCatalogByIds<T extends { id?: number }>(
  catalog: readonly T[],
  suggestedIds: ReadonlySet<number>
): { suggested: T[]; other: T[] } {
  if (!suggestedIds.size) {
    return { suggested: [], other: [...catalog] }
  }
  const suggested: T[] = []
  const other: T[] = []
  for (const entry of catalog) {
    const id = toPositiveId(entry?.id)
    if (id !== null && suggestedIds.has(id)) {
      suggested.push(entry)
    } else {
      other.push(entry)
    }
  }
  return { suggested, other }
}

/** Builds a reactive document line item from an accepted {@link ItemSuggestion}. */
export function buildLineItemFromSuggestion(
  suggestion: ItemSuggestion,
  key: string,
  parentItemId: number | null = null,
  priceFor?: CatalogPriceResolver
): DocumentLineItem {
  const unitPrice = priceFor
    ? priceFor(suggestion.itemType, suggestion.itemId, suggestion.unitPrice)
    : suggestion.unitPrice
  return {
    _key: key,
    itemType: suggestion.itemType,
    itemId: suggestion.itemId,
    itemName: suggestion.name,
    itemDescription: suggestion.description,
    quantity: 1,
    unitPrice,
    unit: suggestion.unit,
    taxRate: suggestion.taxRate,
    totalPrice: unitPrice,
    parentItemId,
    children: []
  }
}
