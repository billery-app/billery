// @ts-check
import { apiClient } from '../platform/baseService.js'

/**
 * "Über diese Version" (#18): the third-party components of the backend (`GET /api/about/licenses`,
 * from the SBOM in its JAR) and of the SPA (`third-party-licenses.json`, written next to
 * `index.html` by the build, `vite-plugins/thirdPartyLicenses.js`).
 * @typedef {{name: string, version: string, licenses: string[]}} Component
 */
export default {
  /** @returns {Promise<Component[]>} */
  async backendComponents() {
    /** @type {{components: Component[]}} */
    const body = (await apiClient.get('/about/licenses')).data
    return body.components
  },

  /**
   * The SPA's list; the dev server has none (it is made by the build), which reads as empty.
   * @returns {Promise<Component[]>}
   */
  async frontendComponents() {
    const response = await fetch(`${import.meta.env.BASE_URL}third-party-licenses.json`)
    if (!response.ok) return []
    const body = await response.json()
    return Array.isArray(body?.components) ? body.components : []
  }
}
