import { apiClient } from './baseService.js'

/**
 * The number prefixes of the document types (`/api/settings/number-prefixes`, #82):
 * Einstellungen → Nummernkreise.
 */
export default {
  /** @returns {Promise<import('@/api/types.js').TypePrefix[]>} one entry per numbered type */
  async list() {
    return (await apiClient.get('/settings/number-prefixes')).data
  },

  /**
   * Stores new prefixes; types not named keep theirs. Refused (400, with a message) when a prefix is
   * invalid, used twice or already carried by another type's documents.
   * @param {Record<number, string>} prefixes - the new prefix per document type id
   * @returns {Promise<import('@/api/types.js').TypePrefix[]>} every type afterwards
   */
  async change(prefixes) {
    return (await apiClient.put('/settings/number-prefixes', prefixes)).data
  }
}
