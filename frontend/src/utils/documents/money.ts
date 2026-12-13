/**
 * Exact decimal arithmetic for line totals and VAT, the same as the backend's `BigDecimal` with
 * `RoundingMode.HALF_UP` (`InvoiceItem.lineTotal`, `VatCalculator`). Floating point would give a
 * different cent now and then (Prüfbericht F4: 1.5 × 1.45 € showed 2.17 € instead of 2.18 €), so
 * values are read from their decimal text into whole numbers with a scale.
 *
 * Shared cases with the backend: `backend/src/test/resources/money-parity/cases.json`.
 */

/** A decimal as whole units and the number of digits after the point: 1.45 is {145n, 2}. */
interface Decimal {
  units: bigint
  scale: number
}

/** A value as the editor or the API hands it over. */
export type DecimalInput = number | string | null | undefined

const ZERO: Decimal = { units: 0n, scale: 0 }

function pow10(exponent: number): bigint {
  return 10n ** BigInt(exponent)
}

/**
 * Reads a value exactly as it is written: `1.45` (number or text) is 145 hundredths, not the
 * nearest binary fraction. Empty or invalid input is 0.
 */
function parse(value: DecimalInput): Decimal {
  if (value === null || value === undefined || value === '') return ZERO
  const number = typeof value === 'number' ? value : Number(String(value).trim())
  if (!Number.isFinite(number)) return ZERO
  // String() is the shortest text that reads back as the same number; very small or large
  // numbers come as 1e-7, which toFixed writes out
  let text = typeof value === 'number' ? String(value) : String(value).trim()
  if (/e/i.test(text)) text = number.toFixed(20).replace(/\.?0+$/, '')
  const match = /^([+-]?)(\d*)(?:\.(\d*))?$/.exec(text)
  if (!match) return ZERO
  const fraction = match[3] ?? ''
  const units = BigInt(`${match[2] || '0'}${fraction}`)
  return { units: match[1] === '-' ? -units : units, scale: fraction.length }
}

/** Units at the given scale, rounded half away from zero (Java `HALF_UP`). */
function roundTo(value: Decimal, scale: number): bigint {
  if (value.scale <= scale) return value.units * pow10(scale - value.scale)
  const divisor = pow10(value.scale - scale)
  const negative = value.units < 0n
  const magnitude = negative ? -value.units : value.units
  let quotient = magnitude / divisor
  if ((magnitude % divisor) * 2n >= divisor) quotient += 1n
  return negative ? -quotient : quotient
}

/** A value rounded half-up to cents, in cents. */
export function toCents(value: DecimalInput): bigint {
  return roundTo(parse(value), 2)
}

/**
 * Quantity × unit price in cents, as the server stores it: the price is rounded to cents first
 * (the precision of `unit_price`), the quantity is taken as entered, the product is rounded once.
 */
export function lineTotalCents(quantity: DecimalInput, unitPrice: DecimalInput): bigint {
  const q = parse(quantity)
  return roundTo({ units: q.units * toCents(unitPrice), scale: q.scale + 2 }, 2)
}

/** {@link lineTotalCents} in euros, for display. */
export function lineTotal(quantity: DecimalInput, unitPrice: DecimalInput): number {
  return centsToEuros(lineTotalCents(quantity, unitPrice))
}

/** VAT of a net amount in cents at a rate in percent (rounded to two decimals first), in cents. */
export function taxCents(netCents: bigint, ratePercent: DecimalInput): bigint {
  // net (scale 2) × rate (scale 2) / 100 (two more places) = scale 6
  return roundTo({ units: netCents * roundTo(parse(ratePercent), 2), scale: 6 }, 2)
}

/** Whole cents as euros, for display (exact for every amount an invoice can hold). */
export function centsToEuros(cents: bigint): number {
  return Number(cents) / 100
}
