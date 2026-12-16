import { apiClient } from '../platform/baseService.js'
import type { UnbilledItemDto, UnbilledItemPageDto } from '../../api/types.js'

/** Which work a list shows: ready to bill, timers still running, or already on an invoice. */
export type UnbilledState = 'open' | 'running' | 'billed'

/**
 * Work noted for a customer and not billed yet (offene Posten, `/api/unbilled`), and the time
 * tracking that notes it: a timer is a row with a start time, stopping it fills in the hours. A line
 * of an invoice bills a row by its `unbilledItemId`; billed rows are no longer changed.
 */
export default {
  /** One page of a customer's work in the given state, newest first. */
  async list(customerId: number, state: UnbilledState, page = 0, size = 20): Promise<UnbilledItemPageDto> {
    return (await apiClient.get('/unbilled', { params: { customerId, state, page, size } })).data
  },

  /** Notes work. */
  async create(item: UnbilledItemDto): Promise<UnbilledItemDto> {
    return (await apiClient.post('/unbilled', item)).data
  },

  /** Changes open work. */
  async update(id: number, item: UnbilledItemDto): Promise<UnbilledItemDto> {
    return (await apiClient.put(`/unbilled/${id}`, item)).data
  },

  /** Removes open work. */
  async remove(id: number): Promise<void> {
    await apiClient.delete(`/unbilled/${id}`)
  },

  /** Starts a timer for a catalog service, or for a free name without one. */
  async startTimer(customerId: number, serviceId: number | null, name: string | null): Promise<UnbilledItemDto> {
    return (await apiClient.post('/unbilled/timer', { customerId, serviceId, name })).data
  },

  /** Stops a timer; the time is billed in quarter hours, rounded up. */
  async stopTimer(id: number): Promise<UnbilledItemDto> {
    return (await apiClient.post(`/unbilled/${id}/stop`)).data
  }
}
