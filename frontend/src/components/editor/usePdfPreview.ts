import { onBeforeUnmount, ref } from 'vue'
import templateAPI from '../../services/api/templateService.js'
import type { TemplatePayload } from '../../utils/template/templateForm.ts'

/**
 * The exact PDF preview of the template editor (out of `TemplateEditor`, #84): the server renders
 * the unsaved draft through the real PDF pipeline, for the real document when there is one and its
 * data is chosen, otherwise with sample data. The PDF is a `blob:` URL that is revoked when the
 * preview closes, a new one opens, or the editor goes.
 *
 * @param onError shows why the preview failed (the server's message where it sent one)
 * @returns the URL of the open preview, whether it shows sample data, the loading state, and open /
 *     close
 */
export function usePdfPreview(onError: (reason: string) => void) {
  const pdfUrl = ref<string | null>(null)
  const pdfIsSample = ref(true)
  const pdfLoading = ref(false)

  function closePdfPreview(): void {
    if (pdfUrl.value) URL.revokeObjectURL(pdfUrl.value)
    pdfUrl.value = null
  }

  /**
   * @param payload the draft as the server stores it
   * @param invoiceId the real document to render with, or null for sample data
   */
  async function openPdfPreview(payload: TemplatePayload, invoiceId: number | null): Promise<void> {
    pdfLoading.value = true
    try {
      const response = await templateAPI.previewPdf(payload, invoiceId)
      closePdfPreview()
      pdfIsSample.value = invoiceId === null
      pdfUrl.value = URL.createObjectURL(new Blob([response.data], { type: 'application/pdf' }))
    } catch (error) {
      onError(await failureReason(error))
    } finally {
      pdfLoading.value = false
    }
  }

  onBeforeUnmount(closePdfPreview)

  return { pdfUrl, pdfIsSample, pdfLoading, openPdfPreview, closePdfPreview }
}

/** The server's message of a failed preview (a JSON error inside a Blob response), or the error's. */
async function failureReason(error: unknown): Promise<string> {
  const failure = error as { message?: string; response?: { data?: unknown } }
  const data = failure.response?.data
  if (data instanceof Blob) {
    try {
      return (JSON.parse(await data.text()) as { message?: string }).message || failure.message || ''
    } catch {
      return failure.message || ''
    }
  }
  if (data && typeof data === 'object' && 'message' in data && (data as { message: unknown }).message) {
    return String((data as { message: unknown }).message)
  }
  return failure.message || ''
}
