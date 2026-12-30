import type { InjectionKey } from 'vue'

/**
 * Customer presets (#142) for the document editor and master-data forms: payment term inheritance,
 * customer-specific catalog prices or customer-wide discount (mutually exclusive), alternate
 * billing address, and effective Skonto (company default / own / none).
 */

export type CashDiscountMode = 'company' | 'own' | 'none'

export type CatalogPriceResolver = (
  kind: 'article' | 'service',
  itemId: number | null | undefined,
  catalogPrice: number | string | null | undefined
) => number

/** Shared price resolver provided by `DocumentModal` to sub-item picker, suggestions and packages. */
export const CATALOG_PRICE: InjectionKey<CatalogPriceResolver> = Symbol('catalogPrice')

export interface CustomerPriceEntry {
  itemType?: string | null
  itemId?: number | null
  unitPrice?: number | null
}

export interface CashDiscountInfo {
  percent: number
  days: number
}

export interface CustomerPresetLike {
  paymentTermDays?: number | null
  cashDiscountPercent?: number | null
  cashDiscountDays?: number | null
  discountPercent?: number | null
  billingStreet?: string | null
  billingHouseNumber?: number | string | null
  billingPostalCode?: string | null
  billingCity?: string | null
  preferredTemplateId?: number | null
  itemPrices?: readonly CustomerPriceEntry[] | null
}

export interface OwnerPresetLike {
  paymentTermDays?: number | null
  cashDiscountPercent?: number | null
  cashDiscountDays?: number | null
}

/** Converts an optional form input to a finite number or null (never empty string or NaN). */
export function optionalNumber(value: unknown): number | null {
  if (value === '' || value === null || value === undefined) return null
  const n = Number(value)
  return Number.isFinite(n) ? n : null
}

/** Whether any alternate billing address field is filled (requires postal code and city). */
export function hasAnyBillingField(
  customer: Pick<CustomerPresetLike, 'billingStreet' | 'billingHouseNumber' | 'billingPostalCode' | 'billingCity'> | null | undefined
): boolean {
  if (!customer) return false
  return Boolean(
    String(customer.billingStreet ?? '').trim() ||
    String(customer.billingHouseNumber ?? '').trim() ||
    String(customer.billingPostalCode ?? '').trim() ||
    String(customer.billingCity ?? '').trim()
  )
}

/** Whether the customer has an alternate billing address configured. */
export function hasBillingAddress(
  customer: Pick<CustomerPresetLike, 'billingStreet' | 'billingPostalCode' | 'billingCity'> | null | undefined
): boolean {
  if (!customer) return false
  return Boolean(
    (customer.billingStreet ?? '').trim() ||
    (customer.billingPostalCode ?? '').trim() ||
    (customer.billingCity ?? '').trim()
  )
}

/** Formats the customer's alternate billing address for display, or empty when none is set. */
export function formatBillingAddress(customer: CustomerPresetLike | null | undefined): string {
  if (!customer || !hasBillingAddress(customer)) return ''
  const street = (customer.billingStreet ?? '').trim()
  const house = Number(customer.billingHouseNumber) > 0 ? ` ${customer.billingHouseNumber}` : ''
  const streetLine = `${street}${house}`.trim()
  const cityLine = `${(customer.billingPostalCode ?? '').trim()} ${(customer.billingCity ?? '').trim()}`.trim()
  return [streetLine, cityLine].filter(Boolean).join(', ')
}

/** Effective payment term in days: customer override, else company default, else null. */
export function effectivePaymentTermDays(
  customer: CustomerPresetLike | null | undefined,
  owner: OwnerPresetLike | null | undefined
): number | null {
  const customerDays = optionalNumber(customer?.paymentTermDays)
  if (customerDays !== null && customerDays >= 0) return customerDays
  const ownerDays = optionalNumber(owner?.paymentTermDays)
  if (ownerDays !== null && ownerDays >= 0) return ownerDays
  return null
}

/** Adds whole calendar days to an ISO date (`YYYY-MM-DD`) without timezone drift. */
export function addDaysIso(isoDate: string, days: number): string {
  const match = isoDate.match(/^(\d{4})-(\d{2})-(\d{2})$/)
  if (!match) return ''
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])))
  date.setUTCDate(date.getUTCDate() + days)
  const y = date.getUTCFullYear()
  const m = String(date.getUTCMonth() + 1).padStart(2, '0')
  const d = String(date.getUTCDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

/** Derives the three-way Skonto mode of a customer: company default, own, or none (0 %, no days). */
export function cashDiscountModeOf(
  customer: Pick<CustomerPresetLike, 'cashDiscountPercent' | 'cashDiscountDays'> | null | undefined
): CashDiscountMode {
  if (!customer) return 'company'
  const p = optionalNumber(customer.cashDiscountPercent)
  const d = optionalNumber(customer.cashDiscountDays)
  if (p === 0 && d === null) return 'none'
  if (p !== null && p > 0 && d !== null && d > 0) return 'own'
  return 'company'
}

/** Effective Skonto: explicit "none" suppresses company default; own wins; else company default. */
export function effectiveCashDiscount(
  customer: Pick<CustomerPresetLike, 'cashDiscountPercent' | 'cashDiscountDays'> | null | undefined,
  owner: Pick<OwnerPresetLike, 'cashDiscountPercent' | 'cashDiscountDays'> | null | undefined
): CashDiscountInfo | null {
  if (customer) {
    if (cashDiscountModeOf(customer) === 'none') return null
    const own = cashDiscountOf(customer.cashDiscountPercent, customer.cashDiscountDays)
    if (own) return own
  }
  return cashDiscountOf(owner?.cashDiscountPercent, owner?.cashDiscountDays)
}

function cashDiscountOf(percent: unknown, days: unknown): CashDiscountInfo | null {
  const p = optionalNumber(percent)
  const d = optionalNumber(days)
  if (p !== null && d !== null && p > 0 && d > 0) return { percent: p, days: d }
  return null
}

/** Formats a Skonto percentage with German decimal comma, trimming trailing zeros (`2`, `2,5`). */
export function formatSkontoPercent(percent: number): string {
  const rounded = Math.round(percent * 100) / 100
  return String(rounded).replace('.', ',')
}

/** Complete German Skonto sentence (`{{skonto_hinweis}}`), or empty without a deadline. */
export function formatSkontoNotice(percent: number, deadline: string): string {
  if (!deadline) return ''
  return `Bei Zahlung bis ${deadline} gewähren wir ${formatSkontoPercent(percent)} % Skonto.`
}

/**
 * Resolves the unit price of a catalog item for the given customer: a customer-specific price
 * wins for that item; otherwise a customer-wide percentage discount is applied and rounded to
 * cents; otherwise the catalog price is returned unchanged.
 */
export function resolveCatalogUnitPrice(
  kind: 'article' | 'service',
  itemId: number | null | undefined,
  catalogPrice: number | string | null | undefined,
  customer: CustomerPresetLike | null | undefined
): number {
  const base = Number(catalogPrice ?? 0)
  if (!customer) return base
  const prices = customer.itemPrices
  if (Array.isArray(prices) && itemId != null) {
    const match = prices.find(
      p => String(p.itemType).toLowerCase() === kind && Number(p.itemId) === Number(itemId)
    )
    if (match && match.unitPrice != null) return Number(match.unitPrice)
  }
  const discount = optionalNumber(customer.discountPercent)
  if (discount !== null && discount > 0) {
    return Math.round(base * (100 - discount) + 1e-9) / 100
  }
  return base
}
