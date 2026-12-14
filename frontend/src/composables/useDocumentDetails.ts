import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { DocumentHistoryEntry, InvoiceDto, Payment } from '../api/types.js'
import invoiceAPI from '../services/api/invoiceService.js'
import { isInvoice } from '../data/documentTypes.ts'
import { isDraft } from '../utils/documents/documentStatus.ts'

/**
 * One opening owns its document and bookkeeping details. Closing invalidates pending reads,
 * even when the next opening is for the same ID. A reload also supersedes earlier detail reads.
 */
export function useDocumentDetails(selectedId: () => number | null, reset: () => void) {
  const { t } = useI18n()
  const doc = ref<InvoiceDto | null>(null)
  const loading = ref(false)
  const error = ref('')
  const payments = ref<Payment[]>([])
  const history = ref<DocumentHistoryEntry[]>([])
  const relatedNumber = ref('')
  let opening = 0
  let request = 0
  let reload = 0

  /** Capture the opening before awaiting a dialog or a write. */
  function currentOpening() {
    const token = opening
    return () => token === opening
  }

  async function loadBookkeepingDetails() {
    const current = doc.value
    if (!current?.id) return
    const token = ++request
    const related = current.cancelsInvoiceId || current.cancelledByInvoiceId
    const [events, paid, other] = await Promise.all([
      invoiceAPI.getHistory(current.id),
      isInvoice(current.documentTypeId) && !isDraft(current.documentStatusId)
        ? invoiceAPI.getPayments(current.id) : null,
      related ? invoiceAPI.getInvoice(related) : null
    ])
    if (token !== request) return
    history.value = events.data ?? []
    payments.value = paid?.data ?? []
    relatedNumber.value = other?.data.invoiceNumber ?? ''
  }

  async function loadInvoice() {
    const id = selectedId()
    if (!id) return
    const token = ++reload
    const current = () => token === reload
    loading.value = true
    error.value = ''
    try {
      const response = await invoiceAPI.getInvoice(id)
      if (!current()) return
      doc.value = response.data
      await loadBookkeepingDetails()
    } catch (err) {
      if (current()) error.value = t('common.loadFailed', { reason: (err as Error).message })
    } finally {
      if (current()) loading.value = false
    }
  }

  watch(selectedId, (id, _, invalidate) => {
    invalidate(() => { opening++; request++; reload++ })
    reset()
    doc.value = null
    history.value = []
    payments.value = []
    relatedNumber.value = ''
    loading.value = false
    error.value = ''
    if (id) void loadInvoice()
  }, { immediate: true })

  return { doc, loading, error, payments, history, relatedNumber, loadInvoice, loadBookkeepingDetails, currentOpening }
}
