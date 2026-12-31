/**
 * What a service package (#143) becomes in the document form: ordinary lines with sub-items, the
 * package's quantities, its own price where it has one and the catalog price otherwise. Nothing
 * on the lines points back at the package, so they are edited, removed and saved like any other.
 */
import type { TreeItem } from './itemTree.ts'
import type { CatalogPriceResolver } from './customerPresets.ts'
import { newItemKey } from './formItems.ts'
import { centsToEuros, lineTotalCents } from './money.ts'

/** A package line as the API answers it (`ServicePackageLineDto`), loosely. */
export interface PackageLineLike {
  itemType?: string
  itemId?: number | null
  note?: string | null
  quantity?: number | string | null
  unitPrice?: number | string | null
  itemName?: string | null
  itemDescription?: string | null
  unit?: string | null
  catalogPrice?: number | string | null
  taxRate?: number | string | null
  children?: PackageLineLike[] | null
}

/** The lines a package inserts, top-level lines with their sub-items. */
export function packageLines(
  lines: readonly PackageLineLike[] | null | undefined,
  priceFor?: CatalogPriceResolver
): TreeItem[] {
  return (lines ?? []).map(line => packageLine(line, 19, priceFor))
}

/** A note is its heading (`itemName`) and takes the VAT rate of its parent, like one added in the editor. */
function packageLine(line: PackageLineLike, parentRate: number, priceFor?: CatalogPriceResolver): TreeItem {
  const kind = (line.itemType ?? '').toLowerCase()
  if (kind === 'custom') {
    return {
      _key: newItemKey(),
      itemType: 'custom',
      itemId: 0,
      itemName: line.note ?? '',
      itemDescription: '',
      quantity: 1,
      unitPrice: 0,
      unit: '',
      taxRate: parentRate,
      children: []
    }
  }
  const taxRate = Number(line.taxRate ?? 19)
  const ownPrice = line.unitPrice !== null && line.unitPrice !== undefined && line.unitPrice !== ''
  const unitPrice = ownPrice
    ? Number(line.unitPrice)
    : priceFor && (kind === 'article' || kind === 'service')
      ? priceFor(kind, line.itemId, line.catalogPrice)
      : Number(line.catalogPrice ?? 0)
  return {
    _key: newItemKey(),
    itemType: kind,
    itemId: line.itemId ?? 0,
    itemName: line.itemName ?? '',
    itemDescription: line.itemDescription ?? '',
    quantity: Number(line.quantity ?? 1),
    unitPrice,
    unit: line.unit || (kind === 'article' ? 'Stk' : 'Std'),
    taxRate,
    children: (line.children ?? []).map(child => packageLine(child, taxRate, priceFor))
  }
}

/** Net sum of a package at its own and the current catalog prices (catalog list, picker). */
export function packageNet(lines: readonly PackageLineLike[] | null | undefined): number {
  return centsToEuros(netCents(lines))
}

function netCents(lines: readonly PackageLineLike[] | null | undefined): bigint {
  return (lines ?? []).reduce((sum, line) => {
    if ((line.itemType ?? '').toLowerCase() === 'custom') return sum
    const price = line.unitPrice ?? line.catalogPrice ?? 0
    return sum + lineTotalCents(line.quantity ?? 0, price) + netCents(line.children)
  }, 0n)
}

/** Lines of a package, sub-lines included. */
export function packageLineCount(lines: readonly PackageLineLike[] | null | undefined): number {
  return (lines ?? []).reduce((count, line) => count + 1 + packageLineCount(line.children), 0)
}
