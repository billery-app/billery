import type { AxiosRequestConfig } from 'axios'
import { apiClient } from './baseService.js'
import { desktopTokenOptions } from './desktopToken.js'

/**
 * The complete export of the company (#17, #76): all data and uploaded files in the documented
 * company format (`docs/reference/company-export.md`). In SaaS only the owner may export.
 */
export default {
  /**
   * Downloads the export (`GET /api/company/export`).
   * @returns the ZIP
   */
  async download(): Promise<Blob> {
    const response = await apiClient.get('/company/export', { responseType: 'blob' })
    return new Blob([response.data], { type: 'application/zip' })
  },

  /**
   * The desktop app writes the export into a folder (`POST /api/desktop/export/company`, with the
   * window's token), complete or not at all.
   * @param directory - the absolute folder the user picked
   * @returns the written file
   */
  async toFolder(directory: string): Promise<string> {
    // desktopTokenOptions is JavaScript and types its headers loosely
    const options = desktopTokenOptions() as AxiosRequestConfig
    const response = await apiClient.post('/desktop/export/company', { directory }, options)
    return response.data.path
  }
}
