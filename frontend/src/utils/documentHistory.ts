import { t } from '../i18n/index.js'

/**
 * The actions of the document history (`document_history.action`); their names are in the message
 * files (`view.historyActions`). An action this version does not know is shown as "other", never
 * with its key.
 */
export const HISTORY_ACTIONS: readonly string[] = [
  'CREATED',
  'UPDATED',
  'ISSUED',
  'STATUS_CHANGED',
  'PAYMENT_RECORDED',
  'PAYMENT_REVERSED',
  'CANCELLED',
  'MAIL_SENT',
  'DUNNING_CREATED',
  'DUNNING_SENT'
]

/** The name of a history action in the interface language. */
export function historyLabel(action: string): string {
  return HISTORY_ACTIONS.includes(action) ? t(`view.historyActions.${action}`) : t('team.audit.other')
}

/**
 * The details of a history entry. Entries are never rewritten (GoBD), so older status changes still
 * hold only the id of the new status (`Status 3`); those are shown with the status name.
 * @param notes - the entry's notes
 * @param statusName - names a status id of the document's type
 */
export function historyDetails(notes: string | null | undefined, statusName: (statusId: number) => string): string {
  const legacyStatus = /^Status (\d+)$/.exec(notes || '')
  return legacyStatus ? statusName(Number(legacyStatus[1])) : notes || ''
}
