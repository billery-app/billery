import { apiClient } from '../platform/baseService.js'
import type { DunningDto, DunningRequest, DunningStageSettings } from '../../api/types.js'

/**
 * Payment reminders and dunning letters (#70): the dunnings of an invoice, creating one (issued and
 * frozen at once, never sent by itself) and the defaults per stage. A dunning's PDF, mail and
 * history are those of its own document id (`invoiceService`, `mailService`).
 */
export default {
  /** The dunnings of an invoice, lowest stage first. */
  async list(invoiceId: number): Promise<DunningDto[]> {
    return (await apiClient.get(`/invoices/${invoiceId}/dunnings`)).data
  },

  /** Creates a dunning for an overdue invoice. */
  async create(invoiceId: number, request: DunningRequest): Promise<DunningDto> {
    return (await apiClient.post(`/invoices/${invoiceId}/dunnings`, request)).data
  },

  /** The defaults of every stage, lowest first. */
  async settings(): Promise<DunningStageSettings[]> {
    return (await apiClient.get('/settings/dunning')).data
  },

  /** Stores the defaults of the given stages; answers every stage afterwards. */
  async saveSettings(stages: DunningStageSettings[]): Promise<DunningStageSettings[]> {
    return (await apiClient.put('/settings/dunning', stages)).data
  }
}
