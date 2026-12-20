// @ts-check
import { apiClient } from '../platform/baseService.js'

/**
 * Templates and word processors: the export of a template and the import of a file
 * (`utils/documents/documentExchange.ts`).
 */
export default {
  /**
   * Reads a DOCX or ODT; nothing is stored. A file of the template export answers with
   * `template`, any other file with its sections.
   * @param {File} file
   * @returns {Promise<import('axios').AxiosResponse<{name: string, sections: import('@/api/types.js').DocumentSection[], template?: import('@/utils/documents/documentExchange.ts').ImportedTemplate | null}>>}
   *   (the endpoint answers a map, so the spec does not describe it)
   */
  importDocument(file) {
    const formData = new FormData()
    formData.append('file', file)
    return apiClient.post('/documents/import', formData)
  },

  /**
   * A template as DOCX or ODT that looks like its PDF and imports again.
   * @param {number} id - the template
   * @param {string} format - `docx` or `odt`
   * @param {Record<string, string[]>} textFields - per block type, its text fields (`exportTextFields`)
   * @returns {Promise<import('axios').AxiosResponse<Blob>>}
   */
  exportTemplate(id, format, textFields) {
    return apiClient.post(`/templates/${id}/export`, /** @satisfies {import('@/api/schema').components['schemas']['TemplateExportRequest']} */ ({ format, textFields }), { responseType: 'blob' })
  }
}
