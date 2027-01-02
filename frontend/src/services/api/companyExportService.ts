import type { AxiosRequestConfig } from 'axios'
import { apiClient } from '../platform/baseService.js'
import { desktopTokenOptions } from '../platform/desktopToken.js'

/**
 * The complete export of the company (#17, #76): all data and uploaded files in the documented
 * company format (`docs/reference/company-export.md`). In SaaS only the owner may export.
 */
export default {
  /**
   * Downloads the export (`GET /api/company/export`; with a password `POST`, encrypted).
   * @param password - encrypts the export when not empty
   * @returns the ZIP, or the encrypted file
   */
  async download(password = ''): Promise<Blob> {
    // with a password the export is encrypted; the password goes in the body, never the address
    const response = password
      ? await apiClient.post('/company/export', { password }, { responseType: 'blob' })
      : await apiClient.get('/company/export', { responseType: 'blob' })
    return new Blob([response.data], { type: password ? 'application/octet-stream' : 'application/zip' })
  },

  /**
   * The desktop app writes the export into a folder (`POST /api/desktop/export/company`, with the
   * window's token), complete or not at all.
   * @param directory - the absolute folder the user picked
   * @param password - encrypts the export when not empty
   * @returns the written file
   */
  async toFolder(directory: string, password = ''): Promise<string> {
    // desktopTokenOptions is JavaScript and types its headers loosely
    const options = desktopTokenOptions() as AxiosRequestConfig
    const response = await apiClient.post('/desktop/export/company', { directory, password }, options)
    return response.data.path
  },

  /**
   * Imports into an empty company, creating one in SaaS if necessary (`POST /api/company/import`,
   * the file itself as the body). The password of an encrypted export goes Base64-encoded in a
   * header, never in the address.
   * @param file - the export (`.zip` or the encrypted `.zip.enc`)
   * @param password - its password, empty for an unencrypted export
   * @param accepted current contract versions for SaaS provisioning
   * @returns destination, rows per table, missing files, skipped columns
   */
  async importFile(file: Blob, password = '', accepted?: { termsVersion?: string, dpaVersion?: string }): Promise<ImportReport> {
    const headers: Record<string, string> = { 'Content-Type': 'application/octet-stream' }
    if (password) headers['X-Billery-Password'] = utf8Base64(password)
    if (accepted?.termsVersion) headers['X-Billery-Terms-Version'] = accepted.termsVersion
    if (accepted?.dpaVersion) headers['X-Billery-Dpa-Version'] = accepted.dpaVersion
    const response = await apiClient.post('/company/import', file, { headers })
    return response.data
  }
}

/** What an import did (the backend's `CompanyImportService.Report`). */
export interface ImportReport {
  tenantId: number
  rows: Record<string, number>
  missingFiles: number
  skippedColumns: string[]
}

/** The first bytes of an encrypted export (`ExportCipher.MAGIC`). */
const ENCRYPTED = 'BLRYENC1'

/**
 * Whether a chosen file is an encrypted export (then the form asks for its password).
 * @param file - the chosen file
 */
export async function isEncryptedExport(file: Blob): Promise<boolean> {
  const head = new Uint8Array(await file.slice(0, ENCRYPTED.length).arrayBuffer())
  return String.fromCharCode(...head) === ENCRYPTED
}

function utf8Base64(text: string): string {
  let binary = ''
  for (const byte of new TextEncoder().encode(text)) binary += String.fromCharCode(byte)
  return btoa(binary)
}
