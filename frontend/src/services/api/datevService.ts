import { apiClient } from '../platform/baseService.js'
import { desktopTokenOptions } from '../platform/desktopToken.js'
import type { DatevSettingsDto } from '../../api/types.js'

/**
 * DATEV for the tax adviser (#73): Settings → Steuerberater (DATEV) and the export of a period as a
 * DATEV Buchungsstapel (EXTF CSV in Windows-1252, read by DATEV Rechnungswesen / Unternehmen
 * online).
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
   * The Buchungsstapel of a period, as the bytes the server sent (Windows-1252: never decoded).
   * @param from first document date (YYYY-MM-DD)
   * @param to last document date (YYYY-MM-DD)
   */
  async export(from: string, to: string): Promise<Blob> {
    return (await apiClient.get('/export/datev', { params: { from, to }, responseType: 'blob' })).data
  },

  /**
   * The desktop app's DATEV export straight into a folder (`POST /api/desktop/export/datev`).
   * @param from first document date (YYYY-MM-DD)
   * @param to last document date (YYYY-MM-DD)
   * @param directory the absolute folder chosen by the user
   * @returns the path of the written file
   */
  async exportToFolder(from: string, to: string, directory: string): Promise<string> {
    const { data } = await apiClient.post('/desktop/export/datev', { from, to, directory }, desktopTokenOptions())
    return data.path
  }
}
