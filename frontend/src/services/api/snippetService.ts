import { apiClient } from '../platform/baseService.js'
import type { components } from '../../api/schema.d.ts'

/** Insertion fields, also the boolean flags on the snippet DTO. */
export const locations = ['documentNotes', 'lineDescription', 'freeText', 'mail'] as const
export type SnippetLocation = typeof locations[number]
export type Snippet = Required<components['schemas']['TextSnippetDto']>
export type SnippetInput = Omit<Snippet, 'id'> & { id?: number }

/** Pages are loaded only in settings or when a picker opens, never per document line. */
export default {
  async list(page: number, location?: SnippetLocation): Promise<{ items: Snippet[], hasNext: boolean }> {
    return (await apiClient.get('/snippets', { params: { page, location } })).data
  },

  /** A missing id means a new snippet. */
  async save(input: SnippetInput): Promise<Snippet> {
    return input.id
      ? (await apiClient.put(`/snippets/${input.id}`, input)).data
      : (await apiClient.post('/snippets', input)).data
  },

  async remove(id: number): Promise<void> {
    await apiClient.delete(`/snippets/${id}`)
  }
}
