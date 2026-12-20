// @ts-check
import { apiClient } from '../platform/baseService.js'

/**
 * The feedback form of the public demo (#60): `GET /api/demo/feedback` says whether it is offered
 * (only the demo with a configured ntfy topic), `POST` sends a message to the operator. The SPA asks
 * only in the demo; any other installation never calls it.
 *
 * @typedef {object} FeedbackMessage
 * @property {string} message
 * @property {'idea'|'problem'|'question'|null} category
 * @property {string} email - an address for a reply, may be empty
 * @property {string} page - the path the form was sent from
 * @property {string} language - the interface language
 * @property {string} website - the hidden field; people leave it empty
 */
export default {
  /** @returns {Promise<{enabled: boolean, maxLength: number}>} */
  async state() {
    return (await apiClient.get('/demo/feedback')).data
  },

  /**
   * @param {FeedbackMessage} message
   * @returns {Promise<void>}
   */
  async send(message) {
    await apiClient.post('/demo/feedback', message)
  }
}
