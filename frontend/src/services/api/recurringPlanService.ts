import { apiClient } from '../platform/baseService.js'
import type { components } from '../../api/schema'

/** A recurring invoice as the API sends it (#71). */
export type RecurringPlan = components['schemas']['RecurringPlanDto']
/** What the SPA sends to set up or change one. */
export type RecurringPlanRequest = components['schemas']['RecurringPlanRequest']

/** The intervals a plan may have, in months: monthly, quarterly, yearly. */
export const INTERVALS = [1, 3, 12] as const

/**
 * Recurring invoices (#71): a plan copies an invoice into a new draft on every due date (the
 * background job of the server); the user issues and sends each draft. `/api/recurring-plans`.
 */
export default {
  /** @returns the company's plans, active ones first, by next date */
  async list(): Promise<RecurringPlan[]> {
    return (await apiClient.get('/recurring-plans')).data
  },

  /**
   * Sets up a plan for an invoice.
   * @param request - source, interval, first date and optional end
   * @returns the plan
   */
  async create(request: RecurringPlanRequest): Promise<RecurringPlan> {
    return (await apiClient.post('/recurring-plans', request)).data
  },

  /**
   * Changes interval, end or pause.
   * @param id - the plan
   * @param request - interval, end and `active`
   * @returns the plan
   */
  async update(id: number, request: RecurringPlanRequest): Promise<RecurringPlan> {
    return (await apiClient.put(`/recurring-plans/${id}`, request)).data
  },

  /**
   * Deletes a plan; its drafts stay.
   * @param id - the plan
   */
  async remove(id: number): Promise<void> {
    await apiClient.delete(`/recurring-plans/${id}`)
  },

  /** Dismisses the notice about drafts the plans created. */
  async markSeen(): Promise<void> {
    await apiClient.post('/recurring-plans/seen')
  }
}
