// @ts-check
import { apiClient } from '../platform/baseService.js'

/**
 * The catalog: articles and services (`/api/articles`, `/api/services`).
 * @typedef {import('@/api/types.js').ArticleDto} ArticleDto
 * @typedef {import('@/api/types.js').Article} Article
 * @typedef {import('@/api/types.js').ServiceDto} ServiceDto
 * @typedef {import('@/api/types.js').Service} Service
 * @typedef {{id: number, name: string, before: number, after: number}} PriceChange
 */
/**
 * @template T
 * @typedef {import('@/api/types.js').Response<T>} Response
 */
export default {
  /** @returns {Promise<Response<ArticleDto[]>>} every article */
  getArticles() {
    return apiClient.get('/articles')
  },
  /**
   * @param {ArticleDto} article
   * @returns {Promise<Response<Article>>} the stored article
   */
  createArticle(article) {
    return apiClient.post('/articles', article)
  },
  /**
   * @param {number} id
   * @param {ArticleDto} article
   * @returns {Promise<Response<Article>>} the stored article
   */
  updateArticle(id, article) {
    return apiClient.put(`/articles/${id}`, article)
  },
  /**
   * @param {number} id
   * @returns {Promise<import('axios').AxiosResponse<void>>}
   */
  deleteArticle(id) {
    return apiClient.delete(`/articles/${id}`)
  },

  /**
   * The catalog items that usually come along with the given ones on the invoices.
   * @param {string[]} keys - catalog items as `type:id`, at most 20
   * @returns {Promise<Response<import('@/api/types.js').CompanionDto[]>>}
   */
  getCompanions(keys) {
    return apiClient.get('/catalog/companions', { params: { items: keys.join(',') } })
  },

  /**
   * Raises or lowers the sales prices of selected articles and services by a percentage; with
   * `apply: false` only the preview.
   * @param {Required<import('@/api/schema').components['schemas']['PriceAdjustmentRequest']>} request
   * @returns {Promise<Response<{articles: PriceChange[], services: PriceChange[], applied: boolean}>>}
   */
  adjustPrices(request) {
    return apiClient.post('/catalog/price-adjustment', request)
  },

  /** @returns {Promise<Response<ServiceDto[]>>} every service */
  getServices() {
    return apiClient.get('/services')
  },
  /**
   * @param {ServiceDto} service
   * @returns {Promise<Response<Service>>} the stored service
   */
  createService(service) {
    return apiClient.post('/services', service)
  },
  /**
   * @param {number} id
   * @param {ServiceDto} service
   * @returns {Promise<Response<Service>>} the stored service
   */
  updateService(id, service) {
    return apiClient.put(`/services/${id}`, service)
  },
  /**
   * @param {number} id
   * @returns {Promise<import('axios').AxiosResponse<void>>}
   */
  deleteService(id) {
    return apiClient.delete(`/services/${id}`)
  }
}
