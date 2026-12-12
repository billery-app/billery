import invoiceAPI from '../../services/api/invoiceService.js'

/**
 * Converts an accepted offer into an invoice draft, or a cost calculation into an offer, in one
 * server step (`POST /api/invoices/{id}/convert`, Prüfbericht F1 / F2): the draft keeps customer,
 * items, service period, notes, tax treatment and exemption reason; the source becomes
 * "Umgewandelt" and is linked to it. Repeating the call after a lost answer returns the same
 * draft instead of a second one.
 *
 * <p>An invoice created this way stays a draft: it gets its number only when it is issued
 * ("Ausstellen"), after the user has checked it. Issuing is an explicit, irreversible step
 * (GoBD).</p>
 *
 * @param {{id: number}} source - The offer / cost calculation as returned by the API
 * @param {{invoiceDate: string, dueDate: string}} dates - From the ConvertModal
 * @returns {Promise<Object>} - The new document
 */
export async function convertDocument(source, dates) {
  const response = await invoiceAPI.convertDocument(source.id, {
    invoiceDate: dates.invoiceDate,
    dueDate: dates.dueDate || null
  })
  return response.data
}
