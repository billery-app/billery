import type { InvoiceDto } from '@/api/types.js'
import type { INVOICE, OFFER } from '@/data/documentTypes.ts'
import { t } from '@/i18n/index.js'
import invoiceAPI from '@/services/api/invoiceService.js'

/** An offer becomes an invoice draft and a cost calculation becomes an offer. */
export type ConversionTarget = typeof INVOICE | typeof OFFER

/** Dates chosen in ConvertModal. An empty due date leaves the deadline unset. */
interface ConversionDates {
  invoiceDate: string
  dueDate: string
}

/**
 * Converts an accepted offer into an invoice draft, or a cost calculation into an offer, in one
 * server step (`POST /api/invoices/{id}/convert`, Prüfbericht F1 / F2). The draft keeps customer,
 * items, service period, notes, tax treatment and exemption reason; the source becomes
 * "Umgewandelt" and is linked to it. Repeating the call after a lost answer returns the same draft
 * instead of a second one. The server picks the target type from the source.
 *
 * An invoice created this way stays a draft: it gets its number only when the user issues it after
 * checking it (GoBD).
 * @param source - the offer or cost calculation as returned by the API
 * @param dates - from ConvertModal
 * @returns the new draft
 */
export async function convertDocument(source: InvoiceDto, dates: ConversionDates): Promise<InvoiceDto> {
  if (source.id == null) throw new Error(t('common.failed'))
  const response = await invoiceAPI.convertDocument(source.id, {
    invoiceDate: dates.invoiceDate,
    dueDate: dates.dueDate || null
  })
  return response.data
}
