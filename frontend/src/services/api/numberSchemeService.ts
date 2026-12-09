import { apiClient } from '../platform/baseService.js'
import type { components } from '../../api/schema'

/** Prefix, structure, counter and next number of one document type. */
export type TypeScheme = components['schemas']['TypeScheme']
/** A change of one type; fields left out keep their value. */
export type SchemeChange = components['schemas']['SchemeChange']

/**
 * The number schemes of the document types (`/api/settings/number-schemes`, #82): Einstellungen →
 * Nummernkreise.
 */
export default {
  /** @returns one entry per numbered type */
  async list(): Promise<TypeScheme[]> {
    return (await apiClient.get('/settings/number-schemes')).data
  },

  /**
   * Stores changes. Refused (400, with a message) when a change could give a number twice: an
   * invalid or shared prefix, an invalid or shared structure, a yearly counter without the year, a
   * lower next number, or a structure that repeats a number a document carries.
   * @param changes - the changes per type
   * @returns every type afterwards
   */
  async change(changes: SchemeChange[]): Promise<TypeScheme[]> {
    return (await apiClient.put('/settings/number-schemes', changes)).data
  }
}
