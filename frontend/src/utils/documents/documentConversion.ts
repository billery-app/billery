import type { InvoiceDto } from '@/api/types.js'
import type { INVOICE, OFFER } from '@/data/documentTypes.ts'
import { t } from '@/i18n/index.js'
import invoiceAPI from '@/services/api/invoiceService.js'
import { CONVERTED, DRAFT } from './documentStatus.ts'

/** An offer becomes an invoice draft and a cost calculation becomes an offer. */
export type ConversionTarget = typeof INVOICE | typeof OFFER

/** Dates chosen in ConvertModal. An empty due date leaves the deadline unset. */
interface ConversionDates {
  invoiceDate: string
  dueDate: string
}

/**
 * Create the draft first, then link it from the accepted source. An invoice gets its
 * number only when the user explicitly issues it after checking the service dates.
 */
export async function convertDocument(
  source: InvoiceDto,
  targetType: ConversionTarget,
  dates: ConversionDates
): Promise<InvoiceDto> {
  if (source.id == null) throw new Error(t('common.failed'))
  const response = await invoiceAPI.createInvoice({
    customerId: source.customerId,
    invoiceDate: dates.invoiceDate,
    dueDate: dates.dueDate,
    workStartDate: source.workStartDate || null,
    workEndDate: source.workEndDate || null,
    notes: source.notes || '',
    documentStatusId: DRAFT,
    documentTypeId: targetType,
    items: source.items || []
  })
  if (response.data.id == null) throw new Error(t('common.failed'))
  await invoiceAPI.updateInvoiceStatus(source.id, CONVERTED, {
    convertedToInvoiceId: response.data.id
  })
  return response.data
}
