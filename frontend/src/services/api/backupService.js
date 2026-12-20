// @ts-check
import { apiClient } from '../platform/baseService.js'
import { desktopTokenOptions } from '../platform/desktopToken.js'

/**
 * Backups of the desktop app (`/api/desktop/backups`, Spring profile `desktop` only).
 * @typedef {import('@/api/types.js').BackupStatus} BackupStatus
 */
/**
 * @template T
 * @typedef {import('@/api/types.js').Response<T>} Response
 */
export default {
  /** @returns {Promise<Response<BackupStatus>>} settings and backups (newest first) */
  getStatus() {
    return apiClient.get('/desktop/backups', desktopTokenOptions())
  },

  /**
   * @param {import('@/api/types.js').SettingsRequest} settings - directory, keep, onExit,
   *   `password`: null keeps the current one, '' switches encryption off
   * @returns {Promise<Response<BackupStatus>>} the new status
   */
  updateSettings(settings) {
    return apiClient.put('/desktop/backups/settings', settings, desktopTokenOptions())
  },

  /** @returns {Promise<Response<import('@/api/schema').components['schemas']['BackupFile']>>} the new backup */
  backupNow() {
    return apiClient.post('/desktop/backups', null, desktopTokenOptions())
  },

  /**
   * Chooses a backup to restore at the next start.
   * @param {string} name
   * @param {?string} password - for an encrypted backup
   * @param {boolean} [confirmLoss] - the user confirmed what the restore takes out of the program
   * @returns {Promise<Response<{message: string, code: string}>>}
   */
  restore(name, password, confirmLoss = false) {
    return apiClient.post('/desktop/backups/restore', /** @satisfies {import('@/api/types.js').RestoreRequest} */ ({ name, password: password || null, confirmLoss }), desktopTokenOptions())
  },

  /**
   * Withdraws a chosen restore.
   * @returns {Promise<import('axios').AxiosResponse<void>>}
   */
  cancelRestore() {
    return apiClient.delete('/desktop/backups/restore', desktopTokenOptions())
  }
}
