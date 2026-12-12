/**
 * A document as DOCX or ODT, laid out like its PDF (`GET /api/invoices/{id}/export`): an editable
 * copy for Word or LibreOffice. For an issued document the PDF and the e-invoice stay the record.
 */
import { useI18n } from 'vue-i18n'
import invoiceAPI from '../services/api/invoiceService.js'
import { downloadBlob } from '../utils/fileValidation.ts'
import { showToast } from './useToast.ts'

const TYPES: Record<string, string> = {
  docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  odt: 'application/vnd.oasis.opendocument.text'
}

/**
 * @returns `exportWord(id, baseName, format)`: downloads the document as `<baseName>.<format>`;
 *   a failure shows a notice
 */
export function useWordExport() {
  const { t } = useI18n()
  async function exportWord(id: number, baseName: string, format: string): Promise<void> {
    try {
      const response = await invoiceAPI.exportDocument(id, format)
      downloadBlob(new Blob([response.data], { type: TYPES[format] }), `${baseName}.${format}`)
    } catch {
      showToast(t('view.wordFailed'), { kind: 'error' })
    }
  }
  return { exportWord }
}
