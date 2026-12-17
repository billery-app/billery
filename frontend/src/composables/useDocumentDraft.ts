import { onBeforeUnmount, watch } from 'vue'
import { askConfirmChoice } from './useConfirm.ts'
import { formatDateTime } from '../utils/format.ts'
import { ACCEPTED, REJECTED, SENT, isDraft } from '../utils/documents/documentStatus.ts'
import { isBookkeepingRecord } from '../data/documentTypes.ts'
import { itemFromApi, itemToApi } from '../utils/documents/formItems.ts'
import type { TreeItem } from '../utils/documents/itemTree.ts'
import {
  documentDraftKey,
  normalizeDocumentFormDraft,
  readDocumentDraft,
  removeDocumentDraft,
  writeDocumentDraft,
  type DocumentDraftScope,
  type DocumentFormDraft
} from '../utils/documents/browserDocumentDraft.ts'

/** Persist a changed form after typing settles for this many milliseconds. */
export const DOCUMENT_DRAFT_DEBOUNCE_MS = 700

/** Debounced, best-effort persistence for one currently open document form. */
export interface DocumentDraftController {
  /** Offer any saved snapshot for the current form and then start watching its storage slot. */
  offerRecovery: (isCurrent?: () => boolean) => Promise<void>
  /** Schedule a write when the current allowlisted form snapshot differs from the baseline. */
  schedule: () => void
  /** Persist a pending change before a form is hidden or unmounted. */
  flush: () => void
  /** Remove a draft after a successful save or an explicit discard. */
  forget: (key?: string | null) => void
  /** Flush pending work and stop using the current slot. */
  pause: () => void
}

/** Document fields that control whether an existing editor may write a local recovery draft. */
export interface DraftSourceDocument {
  id?: number | null
  documentStatusId?: number | null
  documentTypeId?: number | null
}

/** Inputs from the editor needed to recover only user-editable form values. */
export interface DocumentDraftOptions {
  getForm: () => Record<string, unknown>
  setForm: (form: Record<string, unknown>) => void
  getShowWorkEndDate: () => boolean
  setShowWorkEndDate: (show: boolean) => void
  getInvoice: () => DraftSourceDocument | null
  getScope: () => DocumentDraftScope
  translate: (key: string, values: Record<string, string>) => string
}

/**
 * Offers safe browser-local recovery, debounces writes, and flushes a pending change when the editor
 * goes away. Storage failures never block normal editing or saving.
 */
export function useDocumentDraft(options: DocumentDraftOptions): DocumentDraftController {
  let activeKey: string | null = null
  let baselineJson: string | null = null
  let timer: ReturnType<typeof setTimeout> | null = null
  let disposed = false

  function snapshot(): DocumentFormDraft {
    const form = options.getForm()
    return {
      customerId: typeof form.customerId === 'number' || typeof form.customerId === 'string'
        ? form.customerId
        : '',
      invoiceDate: text(form.invoiceDate),
      dueDate: text(form.dueDate),
      workStartDate: text(form.workStartDate),
      workEndDate: text(form.workEndDate),
      notes: text(form.notes),
      items: Array.isArray(form.items) ? (form.items as TreeItem[]).map(itemToApi) : [],
      templateId: numberOrNull(form.templateId),
      taxTreatment: text(form.taxTreatment) || 'STANDARD',
      taxExemptionReason: text(form.taxExemptionReason),
      showWorkEndDate: options.getShowWorkEndDate()
    }
  }

  function jsonSnapshot(): string | null {
    try {
      return JSON.stringify(snapshot()) ?? null
    } catch {
      return null
    }
  }

  function clearTimer(): void {
    if (timer !== null) clearTimeout(timer)
    timer = null
  }

  function save(key: string, json: string): void {
    try {
      const data: unknown = JSON.parse(json)
      if (writeDocumentDraft(key, data)) baselineJson = json
    } catch {
      // A non-serializable form value is not recoverable; normal form submission still works.
    }
  }

  function start(key: string | null): void {
    pause()
    activeKey = key
    baselineJson = key === null ? null : jsonSnapshot()
  }

  function currentKey(): string | null {
    const invoice = options.getInvoice()
    if (invoice && !isDraft(invoice.documentStatusId)) {
      const canRevise = !isBookkeepingRecord(invoice.documentTypeId)
        && [SENT, ACCEPTED, REJECTED].includes(invoice.documentStatusId ?? -1)
      if (!canRevise) return null
    }
    return documentDraftKey(options.getScope())
  }

  function apply(saved: DocumentFormDraft): void {
    const { showWorkEndDate, items, ...formFields } = saved
    options.setForm({
      ...options.getForm(),
      ...formFields,
      items: items.map(itemFromApi)
    })
    options.setShowWorkEndDate(showWorkEndDate)
  }

  async function offerRecovery(isCurrent: () => boolean = () => true): Promise<void> {
    const key = currentKey()
    const stored = key ? readDocumentDraft(key) : null
    const saved = stored ? normalizeDocumentFormDraft(stored.data) : null
    if (stored && !saved && key) removeDocumentDraft(key)

    if (stored && saved && key) {
      const choice = await askConfirmChoice({
        message: options.translate('docForm.localDraftAvailable', { when: formatDateTime(stored.savedAt) }),
        confirmLabel: options.translate('docForm.restoreLocalDraft', {}),
        cancelLabel: options.translate('docForm.discardLocalDraft', {}),
        cancelDanger: true
      })
      if (disposed || !isCurrent()) return
      if (choice === 'confirm') apply(saved)
      else if (choice === 'cancel') removeDocumentDraft(key)
    }
    if (!disposed && isCurrent()) start(key)
  }

  function schedule(): void {
    if (activeKey === null) return
    const currentJson = jsonSnapshot()
    if (currentJson === null || currentJson === baselineJson) return

    clearTimer()
    const key = activeKey
    timer = setTimeout(() => {
      timer = null
      if (activeKey !== key) return
      const latestJson = jsonSnapshot()
      if (latestJson !== null && latestJson !== baselineJson) save(key, latestJson)
    }, DOCUMENT_DRAFT_DEBOUNCE_MS)
  }

  function flush(): void {
    const key = activeKey
    const currentJson = jsonSnapshot()
    clearTimer()
    if (key !== null && currentJson !== null && currentJson !== baselineJson) save(key, currentJson)
  }

  function forget(key = activeKey): void {
    clearTimer()
    if (key !== null) removeDocumentDraft(key)
    if (key === activeKey) {
      activeKey = null
      baselineJson = null
    }
  }

  function pause(): void {
    flush()
    activeKey = null
    baselineJson = null
  }

  watch(
    () => [options.getForm(), options.getShowWorkEndDate()],
    schedule,
    { deep: true }
  )
  onBeforeUnmount(() => {
    disposed = true
    pause()
  })
  return { offerRecovery, schedule, flush, forget, pause }
}

function text(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

function numberOrNull(value: unknown): number | null {
  if (value === null || value === undefined || value === '') return null
  const number = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(number) ? number : null
}
