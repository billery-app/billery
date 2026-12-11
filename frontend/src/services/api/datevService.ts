import axios from 'axios'
import { apiClient, extractErrorMessage } from '../platform/baseService.js'
import { apiBaseUrl } from '../platform/apiBase.js'
import { desktopTokenOptions } from '../platform/desktopToken.js'
import type {
  DatevLinkExportRequest,
  DatevLinkInfo,
  DatevSettingsDto,
  DatevShareLinkCreated,
  DatevShareLinkDto,
  DatevShareLinkRequest
} from '../../api/types.js'

/**
 * DATEV for the tax adviser (#73): Settings → Steuerberater (DATEV), the export of a period (a ZIP
 * with Buchungsstapel and customer master data, read by DATEV Rechnungswesen) and the share links
 * the company hands its tax adviser.
 */
export default {
  /** The settings; the SKR03 suggestions where nothing is stored. */
  async settings(): Promise<DatevSettingsDto> {
    return (await apiClient.get('/settings/datev')).data
  },

  /** Stores the settings; answers them as stored (empty accounts become the suggestions). */
  async saveSettings(settings: DatevSettingsDto): Promise<DatevSettingsDto> {
    return (await apiClient.put('/settings/datev', settings)).data
  },

  /**
   * The export of a period as the ZIP the server sent.
   * @param from first document and payment date (YYYY-MM-DD)
   * @param to last document and payment date (YYYY-MM-DD)
   */
  async export(from: string, to: string): Promise<Blob> {
    return (await apiClient.get('/export/datev', { params: { from, to }, responseType: 'blob' })).data
  },

  /**
   * The desktop app's DATEV export straight into a folder (`POST /api/desktop/export/datev`).
   * @param from first document and payment date (YYYY-MM-DD)
   * @param to last document and payment date (YYYY-MM-DD)
   * @param directory the absolute folder chosen by the user
   * @returns the path of the written ZIP
   */
  async exportToFolder(from: string, to: string, directory: string): Promise<string> {
    const { data } = await apiClient.post('/desktop/export/datev', { from, to, directory }, desktopTokenOptions())
    return data.path
  },

  /** The company's share links that are neither revoked nor expired, without their secrets. */
  async links(): Promise<DatevShareLinkDto[]> {
    return (await apiClient.get('/settings/datev/links')).data
  },

  /** Creates a share link; token and PIN come back this once. */
  async createLink(request: DatevShareLinkRequest): Promise<DatevShareLinkCreated> {
    return (await apiClient.post('/settings/datev/links', request)).data
  },

  /** Revokes a share link; it stops working at once. */
  async revokeLink(id: number): Promise<void> {
    await apiClient.delete(`/settings/datev/links/${id}`)
  }
}

/** The header that carries a share link's token (never the address: it stays in the fragment). */
const LINK_HEADER = 'X-Datev-Link'

/** The header with a share link's PIN. */
const PIN_HEADER = 'X-Datev-Link-Pin'

/**
 * The tax adviser's side of a share link, without sign-in: plain requests with the token in a
 * header, outside the app's API client (no session, no company). A refusal is rethrown with the
 * server's message in the interface language.
 */
export const datevLink = {
  /**
   * What the page shows before the export: company, validity, period, PIN or not. A link with PIN
   * answers without it only that it needs one; a wrong PIN counts toward its lock.
   */
  async info(token: string, pin?: string): Promise<DatevLinkInfo> {
    const headers: Record<string, string> = { [LINK_HEADER]: token }
    if (pin) headers[PIN_HEADER] = pin
    return withMessage(async () => (await axios.get(`${apiBaseUrl()}/datev-link`, { headers })).data)
  },

  /** The export with the adviser's own numbers (never stored), as the ZIP the server sent. */
  async export(token: string, request: DatevLinkExportRequest): Promise<Blob> {
    return withMessage(async () =>
      (await axios.post(`${apiBaseUrl()}/datev-link/export`, request, {
        headers: { [LINK_HEADER]: token },
        responseType: 'blob'
      })).data)
  }
}

/** Runs a request; an error answer becomes an Error with the server's message and its status. */
async function withMessage<T>(request: () => Promise<T>): Promise<T> {
  try {
    return await request()
  } catch (err) {
    const response = (err as { response?: { status?: number, data?: unknown } }).response
    const message = await extractErrorMessage(response?.data)
    const error = new Error(message || (err as Error).message) as Error & { status?: number }
    error.status = response?.status
    throw error
  }
}
