import { apiClient } from './baseService.js'
import { applyLanguage, LANGUAGES } from '../i18n/index.js'

/**
 * The user's own settings (`/api/preferences`, #15): the interface language. Self-host and desktop
 * keep them per installation, SaaS per user (no `X-Tenant-Id` needed).
 */
const preferencesApi = {
  /** @returns {Promise<{language: string|null}>} */
  async get() {
    return (await apiClient.get('/preferences')).data
  },

  /**
   * @param {string} language - 'de' or 'en'
   * @returns {Promise<{language: string|null}>}
   */
  async setLanguage(language) {
    return (await apiClient.put('/preferences', { language })).data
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
