import { apiClient } from '../platform/baseService.js'
import type { components } from '../../api/schema.d.ts'

/** A service package (#143) as the API answers it: its lines carry the current catalog values. */
export type ServicePackage = components['schemas']['ServicePackageDto']
/** One line of a package, with its sub-lines in `children`. */
export type ServicePackageLine = components['schemas']['ServicePackageLineDto']

/**
 * The company's service packages (`/api/service-packages`). Pages are loaded by the catalog tab,
 * the editor's picker and nothing else; a document never refers to a package.
 */
export default {
  async list(page: number, q = '', size = 20): Promise<{ items: ServicePackage[], hasNext: boolean }> {
    return (await apiClient.get('/service-packages', { params: { page, q, size } })).data
  },

  async get(id: number): Promise<ServicePackage> {
    return (await apiClient.get(`/service-packages/${id}`)).data
  },

  /** A missing id means a new package. */
  async save(input: ServicePackage): Promise<ServicePackage> {
    return input.id
      ? (await apiClient.put(`/service-packages/${input.id}`, input)).data
      : (await apiClient.post('/service-packages', input)).data
  },

  async remove(id: number): Promise<void> {
    await apiClient.delete(`/service-packages/${id}`)
  }
}
