// @ts-check
import { apiClient } from '../platform/baseService.js'
import { t } from '../../i18n/index.js'

/**
 * Uploads a logo image (PNG, JPG, GIF) to `POST /api/upload`.
 *
 * @param {File} file the image chosen or dropped by the user
 * @returns {Promise<string>} URL of the stored file (`.../uploads/<name>`), which the
 *   PDF renderer reads from the upload directory
 * @throws {Error} with a message in the interface language when the upload fails
 */
export async function uploadLogo(file) {
  const formData = new FormData()
  formData.append('file', file)
  try {
    /** @type {import('axios').AxiosResponse<{url: string}>} */
    const response = await apiClient.post('/upload', formData)
    return response.data.url
  } catch (error) {
    // the interceptor already put the backend's message, translated, into error.message
    throw new Error(t('upload.logoFailed', { reason: /** @type {Error} */ (error).message }), { cause: error })
  }
}
