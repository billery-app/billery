import { currentLanguage } from '../i18n/index.js'

/**
 * Formatting of amounts, numbers, dates and times for the user interface, in the interface
 * language (#15): German "1.234,56 €" / "05.01.2026", English "€1,234.56" / "05/01/2026".
 *
 * One place instead of a local copy per view (#84). Two rules the copies got wrong:
 * - **0 is a value.** Only `null`, `undefined`, `''` and non-numbers are "missing" and give the
 *   fallback; `0` gives "0,00 €", never "-".
 * - **A date without time is a calendar day.** `'2026-01-05'` is read as that local day, not as
 *   UTC midnight (which shows the previous day west of Greenwich).
 *
 * Documents (PDF, XRechnung, the editor's preview of the document) stay German and do not use this
 * module: they render the document, not the interface.
 *
 * Called from templates, the functions read the language on every render, so a language switch
 * re-renders the values at once.
 */

const LOCALES: Record<string, string> = { de: 'de-DE', en: 'en-GB' }

/** The `Intl` locale of the interface language (German when unknown). */
export function uiLocale(): string {
  return LOCALES[currentLanguage()] ?? LOCALES.de
}

const formatters = new Map<string, Intl.NumberFormat>()

function numberFormat(options: Intl.NumberFormatOptions): Intl.NumberFormat {
  const locale = uiLocale()
  const key = locale + JSON.stringify(options)
  let format = formatters.get(key)
  if (!format) {
    format = new Intl.NumberFormat(locale, options)
    formatters.set(key, format)
  }
  return format
}

/** The number in a value (numbers and numeric strings, as amounts arrive from the API), or null. */
function toNumber(value: unknown): number | null {
  if (value === null || value === undefined || value === '') return null
  const number = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(number) ? number : null
}

/**
 * An amount in euros: "1.234,56 €".
 * @param value the amount (0 included)
 * @param fallback shown for a missing amount
 */
export function formatCurrency(value: unknown, fallback = '-'): string {
  const number = toNumber(value)
  return number === null ? fallback : numberFormat({ style: 'currency', currency: 'EUR' }).format(number)
}

/**
 * A plain number: by default up to two decimals ("1,5"); pass options for fixed decimals.
 * @param value the number (0 included)
 * @param options e.g. `{ minimumFractionDigits: 2 }` for prices, `{ maximumFractionDigits: 4 }` for quantities
 * @param fallback shown for a missing number
 */
export function formatNumber(
  value: unknown,
  options: Intl.NumberFormatOptions = {},
  fallback = '-'
): string {
  const number = toNumber(value)
  return number === null ? fallback : numberFormat(options).format(number)
}

const DAY_ONLY = /^(\d{4})-(\d{2})-(\d{2})$/

/** The date in a value: `YYYY-MM-DD` as that local day, timestamps (also with a space), or null. */
function toDate(value: unknown): Date | null {
  if (value === null || value === undefined || value === '') return null
  if (value instanceof Date) return isNaN(value.getTime()) ? null : value
  const text = String(value)
  const day = DAY_ONLY.exec(text)
  const date = day
    ? new Date(Number(day[1]), Number(day[2]) - 1, Number(day[3]))
    : new Date(text.replace(' ', 'T'))
  return isNaN(date.getTime()) ? null : date
}

/**
 * A calendar date: "05.01.2026".
 * @param value an ISO date or timestamp
 * @param fallback shown for a missing or unreadable date
 */
export function formatDate(value: unknown, fallback = '-'): string {
  const date = toDate(value)
  return date === null
    ? fallback
    : date.toLocaleDateString(uiLocale(), { day: '2-digit', month: '2-digit', year: 'numeric' })
}

/**
 * A date with time: `short` "05.01.2026, 14:05", `medium` with the locale's medium date
 * ("05.01.2026, 14:05" in German, "5 Jan 2026, 14:05" in English).
 * @param value an ISO timestamp (a space instead of `T` is accepted)
 * @param style the date style
 * @param fallback shown for a missing or unreadable value
 */
export function formatDateTime(
  value: unknown,
  style: 'short' | 'medium' = 'short',
  fallback = '-'
): string {
  const date = toDate(value)
  if (date === null) return fallback
  return style === 'medium'
    ? date.toLocaleString(uiLocale(), { dateStyle: 'medium', timeStyle: 'short' })
    : date.toLocaleString(uiLocale(), {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit'
      })
}
