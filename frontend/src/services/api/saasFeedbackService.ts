import { apiClient } from '../platform/baseService.js'
import { currentLanguage } from '../../i18n/index.js'

/** Only these fields come from the form. The server supplies account and company details. */
export interface FeedbackInput {
  message: string
  category: '' | 'idea' | 'problem' | 'question'
  reply: boolean
}

/** SaaS endpoints use the signed-in account and active tenant from the shared client. */
export default {
  async state(): Promise<{ enabled: boolean, maxLength: number }> {
    return (await apiClient.get('/feedback')).data
  },

  /** Never forward a route, query string or arbitrary fields from component state. */
  async send({ message, category, reply }: FeedbackInput): Promise<void> {
    await apiClient.post('/feedback', { message, category, reply, language: currentLanguage() })
  }
}
