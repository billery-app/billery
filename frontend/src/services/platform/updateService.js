// @ts-check
import { apiClient } from './baseService.js'

/**
 * Einstellungen → App & Hilfe → Updates of a self-hosted or desktop installation (#54): whether a newer release
 * exists (`GET /api/updates`, the backend asks GitHub at most every 12 hours) and the switch for
 * that check. Not in SaaS, where the operator updates the server.
 *
 * @typedef {object} UpdateState
 * @property {string} current - the installed version, `dev` for a build without one
 * @property {boolean} configurable - false when the operator (`BILLERY_UPDATE_CHECK=false`), the
 *   demo or a `dev` build rules the check out
 * @property {boolean} enabled - whether the check runs
 * @property {string} [latest] - the newest release, while enabled and reachable
 * @property {boolean} [available] - whether it is newer than the installed version
 * @property {string} [releaseUrl] - its page on GitHub (release notes)
 * @property {string} [checkedAt] - when GitHub was asked (ISO time)
 * @property {boolean} [failed] - GitHub could not be asked; retried after an hour
 */
export default {
  /**
   * @param {NonNullable<import('@/api/schema').operations['updateState']['parameters']['query']>['refresh']} [refresh] - ask GitHub now ("Jetzt prüfen")
   * @returns {Promise<UpdateState>}
   */
  async get(refresh = false) {
    return (await apiClient.get('/updates', { params: refresh ? { refresh: true } : {} })).data
  },

  /**
   * @param {import('@/api/schema').operations['switchUpdateCheck']['requestBody']['content']['application/json']['enabled']} enabled
   * @returns {Promise<UpdateState>}
   */
  async setEnabled(enabled) {
    return (await apiClient.put('/updates', { enabled })).data
  }
}
