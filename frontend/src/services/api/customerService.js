// @ts-check
import { apiClient } from '../platform/baseService.js'

/**
 * Customers (`/api/customers`).
 * @typedef {import('@/api/types.js').CustomerDto} CustomerDto
 * @typedef {import('@/api/types.js').Customer} Customer
 * @typedef {import('@/api/types.js').CustomerPageDto} CustomerPageDto
 * @typedef {import('@/api/types.js').CustomerSummaryDto} CustomerSummaryDto
 * @typedef {import('@/api/types.js').InvoicePageDto} InvoicePageDto
 * @typedef {import('@/api/types.js').CustomerItemDto} CustomerItem
 */
/**
 * @template T
 * @typedef {import('@/api/types.js').Response<T>} Response
 */
export default {
  /**
   * One page of customers, searched on the server.
   * @param {Object} query
   * @param {number} query.page - 0-based page
   * @param {number} query.size - Customers per page (max 200)
   * @param {string} [query.q] - Search text (name, address, phone, e-mail)
   * @param {'id'|'name'} [query.sort] - 'id' for the list, 'name' for the picker
   * @returns {Promise<Response<CustomerPageDto>>}
   */
  getCustomerPage({ page, size, q, sort = 'id' }) {
    /** @type {Record<string, string|number>} */
    const params = { page, size, sort }
    if (q) params.q = q
    return apiClient.get('/customers/page', { params })
  },

  /**
   * @param {number} id
   * @returns {Promise<Response<Customer>>}
   */
  getCustomer(id) {
    return apiClient.get(`/customers/${id}`)
  },

  /**
   * One page of a tab of the customer card (Prüfbericht F7).
   * @param {number} id - Customer ID
   * @param {'invoices' | 'offers' | 'calculations'} tab - issued invoices, or offers / cost
   *   calculations still in play
   * @param {number} page - 0-based page
   * @param {number} size - documents per page
   * @returns {Promise<Response<InvoicePageDto>>}
   */
  getDocuments(id, tab, page, size) {
    return apiClient.get(`/customers/${id}/documents`, { params: { tab, page, size } })
  },

  /**
   * One page of the lines the customer was offered or billed before, newest first.
   * @param {number} id - Customer ID
   * @param {{q?: string, page?: number, size?: number}} query - search text and page
   * @returns {Promise<Response<Required<import('@/api/schema').components['schemas']['CustomerItemPageDto']>>>}
   */
  getItems(id, { q = '', page = 0, size = 20 } = {}) {
    return apiClient.get(`/customers/${id}/items`, { params: { q: q || undefined, page, size } })
  },

  /**
   * The newest line of each of the given catalog items the customer was offered or billed.
   * @param {number} id - Customer ID
   * @param {string[]} keys - catalog items as `type:id`, e.g. `service:7`
   * @returns {Promise<Response<CustomerItem[]>>}
   */
  getLastPrices(id, keys) {
    return apiClient.get(`/customers/${id}/last-prices`, {
      params: { items: keys.join(',') }
    })
  },

  /**
   * The figures of the customer card, summed on the server.
   * @param {number} id - Customer ID
   * @returns {Promise<Response<CustomerSummaryDto>>}
   */
  getSummary(id) {
    return apiClient.get(`/customers/${id}/summary`)
  },

  /**
   * @param {CustomerDto} customer
   * @returns {Promise<Response<Customer>>} the stored customer
   */
  createCustomer(customer) {
    return apiClient.post('/customers', customer)
  },

  /**
   * @param {number} id
   * @param {CustomerDto} customer
   * @returns {Promise<Response<Customer>>} the stored customer
   */
  updateCustomer(id, customer) {
    return apiClient.put(`/customers/${id}`, customer)
  },

  /**
   * Refused with 409 while the customer has documents.
   * @param {number} id
   * @returns {Promise<import('axios').AxiosResponse<void>>}
   */
  deleteCustomer(id) {
    return apiClient.delete(`/customers/${id}`)
  }
}
