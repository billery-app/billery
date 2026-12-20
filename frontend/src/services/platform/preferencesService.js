// @ts-check
import { apiClient } from './baseService.js'
import { applyLanguage, LANGUAGES } from '../../i18n/index.js'

/**
 * The user's own settings (`/api/preferences`): the interface language (#15) and whether the
 * introductory tour was seen (#14; the SaaS reads it from here, self-host and desktop from
 * `/api/tour`). Self-host and desktop keep them per installation, SaaS per user (no
 * `X-Tenant-Id` needed).
 * @typedef {import('@/api/schema').paths['/api/preferences']['put']['requestBody']['content']['application/json']} PreferenceUpdate
 */
const preferencesApi = {
  /** @returns {Promise<{language: string|null, tourSeen: boolean}>} */
  async get() {
    return (await apiClient.get('/preferences')).data
  },

  /**
   * @param {string} language - 'de' or 'en'
   * @returns {Promise<{language: string|null}>}
   */
  async setLanguage(language) {
    return (await apiClient.put('/preferences', /** @satisfies {PreferenceUpdate} */ ({ language }))).data
  },

  /**
   * Stores that the user finished or skipped the introductory tour.
   * @param {boolean} seen
   * @returns {Promise<{language: string|null, tourSeen: boolean}>}
   */
  async setTourSeen(seen) {
    return (await apiClient.put('/preferences', /** @satisfies {PreferenceUpdate} */ ({ tourSeen: seen }))).data
  }
}

export default preferencesApi

/** Whether a language was stored when the app started (false: the first start asks for one). */
let languageChosen = true

/**
 * Applies the stored language before the app is shown. A failed request leaves German: the app
 * must start even when the preferences cannot be read (and then does not ask for a language).
 * @param {{get: () => Promise<{language: string|null}>}} [api]
 * @returns {Promise<string>} the language now active
 */
export async function loadLanguage(api = preferencesApi) {
  try {
    const { language } = await api.get()
    languageChosen = LANGUAGES.some(option => option.code === language)
    return applyLanguage(language)
  } catch {
    languageChosen = true
    return applyLanguage(null)
  }
}

/**
 * Whether the user (self-host / desktop: the installation, SaaS: the account) has chosen a
 * language; read by the first start ({@link loadLanguage} must have run).
 * @returns {boolean}
 */
export function hasChosenLanguage() {
  return languageChosen
}
