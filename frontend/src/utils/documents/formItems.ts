/**
 * The lines of the document form and how they come and go: from the API, from the catalog, from a
 * customer's earlier documents, and back to the API. Out of DocumentModal (#84); the form keeps
 * each line with a `_key` for Vue and its sub-items in `children`.
 */
import type { TreeItem } from './itemTree.ts'

/** A catalog article as the API sends it. */
export interface CatalogArticleLike {
  id?: number
  name?: string
  description?: string
  salesPrice?: number
  unit?: string
  taxRate?: number | string | null
}

/** A catalog service as the API sends it. */
export interface CatalogServiceLike {
  id?: number
  name?: string
  description?: string
  hourlyRate?: number
  unit?: string
  taxRate?: number | string | null
}

/** A line of a customer's earlier document (`GET /api/customers/{id}/items`). */
export interface EarlierLine {
  itemType?: string
  itemId?: number
  itemName?: string | null
  itemDescription?: string | null
  unit?: string | null
  quantity?: number
  unitPrice?: number
  taxRate?: number
}

/** A line of the API (`InvoiceItemDto`), loosely: the form only reads these fields. */
export interface ApiItem {
  id?: number | null
  itemType?: string
  itemId?: number
  itemName?: string
  itemDescription?: string
  quantity?: number | string | null
  unitPrice?: number | string | null
  unit?: string
  taxRate?: number | string | null
  parentItemId?: number | null
  unbilledItemId?: number | null
  children?: ApiItem[] | null
}

let keyCounter = 0

/** A key unique in this window, for `v-for`. */
export function newItemKey(): string {
  keyCounter += 1
  return `item-${Date.now()}-${keyCounter}`
}

/** A line of a stored document as the form edits it. */
export function itemFromApi(item: ApiItem): TreeItem {
  return {
    _key: newItemKey(),
    id: item.id,
    itemType: item.itemType,
    itemId: item.itemId,
    itemName: item.itemName,
    itemDescription: item.itemDescription,
    quantity: item.quantity || 0,
    unitPrice: item.unitPrice ? Number(item.unitPrice) : 0,
    unit: item.unit,
    taxRate: item.taxRate !== null && item.taxRate !== undefined ? Number(item.taxRate) : 19,
    parentItemId: item.parentItemId || null,
    unbilledItemId: item.unbilledItemId ?? null,
    children: Array.isArray(item.children) ? item.children.map(itemFromApi) : []
  }
}

/** A form line as the API takes it; the server computes the totals. */
export function itemToApi(item: TreeItem): ApiItem {
  return {
    id: item.id as number | null | undefined,
    itemType: item.itemType as string,
    itemId: item.itemId as number,
    itemName: item.itemName as string,
    itemDescription: item.itemDescription as string,
    quantity: (item.quantity as number | string | null) || 0,
    unitPrice: (item.unitPrice as number | string | null) || 0,
    unit: item.unit as string,
    taxRate: (item.taxRate as number | string | null | undefined) ?? 19,
    parentItemId: item.parentItemId || null,
    unbilledItemId: (item.unbilledItemId as number | null | undefined) ?? null,
    children: Array.isArray(item.children) ? item.children.map(itemToApi) : []
  }
}

/** A new line for a catalog article or service, with its price, unit and VAT rate. */
export function catalogLine(kind: 'article', entry: CatalogArticleLike, unitPrice?: number): TreeItem
export function catalogLine(kind: 'service', entry: CatalogServiceLike, unitPrice?: number): TreeItem
export function catalogLine(kind: 'article' | 'service', entry: CatalogArticleLike & CatalogServiceLike, unitPrice?: number): TreeItem {
  const price = unitPrice ?? (kind === 'article' ? entry.salesPrice : entry.hourlyRate)
  return {
    _key: newItemKey(),
    itemType: kind,
    itemId: entry.id,
    itemName: entry.name,
    itemDescription: entry.description,
    quantity: 1,
    unitPrice: price,
    unit: entry.unit || (kind === 'article' ? 'Stk' : 'Std'),
    taxRate: Number(entry.taxRate ?? 19),
    children: []
  }
}

/** A line taken over from an earlier document of the customer: as it was, as a new line. */
export function lineFromEarlier(line: EarlierLine): TreeItem {
  return newLine(line)
}

/**
 * A line that bills a row of unbilled work: its values, and the reference that marks the row as
 * billed once the document is saved (removing the line opens the row again).
 */
export function lineFromUnbilled(row: EarlierLine & { id?: number }): TreeItem {
  return { ...newLine(row), unbilledItemId: row.id ?? null }
}

function newLine(line: EarlierLine): TreeItem {
  return {
    _key: newItemKey(),
    itemType: line.itemType ?? 'service',
    itemId: line.itemId ?? 0,
    itemName: line.itemName ?? '',
    itemDescription: line.itemDescription ?? '',
    quantity: Number(line.quantity ?? 1),
    unitPrice: Number(line.unitPrice ?? 0),
    unit: line.unit ?? '',
    taxRate: Number(line.taxRate ?? 19),
    children: []
  }
}

/** The rows of unbilled work the form's lines bill, sub-items included. */
export function unbilledIdsOf(items: readonly TreeItem[]): number[] {
  return items.flatMap(item => [
    ...(typeof item.unbilledItemId === 'number' ? [item.unbilledItemId] : []),
    ...unbilledIdsOf(item.children ?? [])
  ])
}
