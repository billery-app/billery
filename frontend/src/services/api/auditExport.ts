import type { AxiosRequestConfig } from 'axios'
import type { components } from '../../api/schema.d.ts'
import { apiClient } from '../platform/baseService.js'
import { desktopTokenOptions } from '../platform/desktopToken.js'

/** Only a package selects records by date. Both exports use the current settings. */
export type AuditRequest = Pick<components['schemas']['AuditFolderRequest'], 'from' | 'to' | 'documents'> & { format: 'docx' | 'odt' }

function endpoint(request: AuditRequest): string {
  return request.from ? '/export/audit-package' : '/export/procedure-documentation'
}

/** Browser downloads are checked for a complete ZIP before saving. */
export async function downloadAudit(request: AuditRequest): Promise<Blob> {
  const response = await apiClient.get(endpoint(request), { params: request, responseType: 'blob' })
  return response.data
}

/** Desktop writes directly into the selected folder with the window token. */
export async function saveAudit(request: AuditRequest, directory: string): Promise<string> {
  const body = { ...request, directory } satisfies components['schemas']['AuditFolderRequest']
  const response = await apiClient.post('/desktop' + endpoint(request), body, desktopTokenOptions() as AxiosRequestConfig)
  return response.data.path
}
