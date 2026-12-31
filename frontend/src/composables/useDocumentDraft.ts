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

/**
 * What a finished save means for the form: `saved` as submitted, `edited` since then and still open,
 * or `left` because the form was closed or shows another document.
 */
export type SaveOutcome = 'saved' | 'edited' | 'left'

/** Debounced, best-effort persistence for one currently open document form. */
export interface DocumentDraftController {
  /** Offer any saved snapshot for the current form and then start watching its storage slot. */
  offerRecovery: (isCurrent?: () => boolean) => Promise<void>
  /** Schedule a write when the current allowlisted form snapshot differs from the baseline. */
  schedule: () => void
  /** Persist a pending change before a form is hidden or unmounted. */
  flush: () => void
  /** Capture cleanup for a save so a late response cannot clear a newer editor's slot. */
  captureSave: (generation: number, getGeneration: () => number, isVisible: () => boolean) => () => SaveOutcome
  /** Move the open form's unsaved edits to the slot of the document it now edits. */
  moveToCurrentSlot: () => void
  /** Apply automatic preset updates without treating them as user input. */
  applyAutomatic: (applyChanges: () => void) => void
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
  let ownedSnapshotJson: string | null = null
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

  function matchesStoredSnapshot(key: string, expectedJson: string): boolean {
    const stored = readDocumentDraft(key)
    if (!stored) return false

    try {
      const expected = normalizeDocumentFormDraft(JSON.parse(expectedJson) as unknown)
      const current = normalizeDocumentFormDraft(stored.data)
      return expected !== null && current !== null && JSON.stringify(current) === JSON.stringify(expected)
    } catch {
      return false
    }
  }

  function clearTimer(): void {
    if (timer !== null) clearTimeout(timer)
    timer = null
  }

  function save(key: string, json: string): void {
    try {
      const data: unknown = JSON.parse(json)
      if (writeDocumentDraft(key, data)) {
        baselineJson = json
        ownedSnapshotJson = json
      }
    } catch {
      // A non-serializable form value is not recoverable; normal form submission still works.
    }
  }

  function start(key: string | null, restoredJson: string | null = null): void {
    pause()
    activeKey = key
    baselineJson = key === null ? null : jsonSnapshot()
    ownedSnapshotJson = key === null ? null : restoredJson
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

  /** Return the slot for the active form or one whose recovery prompt is still pending. */
  function getKey(): string | null {
    return activeKey ?? currentKey()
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

    let restoredJson: string | null = null
    if (stored && saved && key) {
      const choice = await askConfirmChoice({
        message: options.translate('docForm.localDraftAvailable', { when: formatDateTime(stored.savedAt) }),
        confirmLabel: options.translate('docForm.restoreLocalDraft', {}),
        cancelLabel: options.translate('docForm.discardLocalDraft', {}),
        cancelDanger: true
      })
      if (disposed || !isCurrent()) return
      if (choice !== 'dismiss' && !sameStoredDraft(stored, readDocumentDraft(key))) {
        // A save or another editor replaced this snapshot while the prompt was open. The answer
        // was about the old one: never apply or discard it, but ask again about a newer draft, so
        // that typing into the still empty form cannot silently overwrite it.
        return offerRecovery(isCurrent)
      }
      if (choice === 'confirm') {
        apply(saved)
        restoredJson = jsonSnapshot()
      } else if (choice === 'cancel') removeDocumentDraft(key)
    }
    if (!disposed && isCurrent()) start(key, restoredJson)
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

  /** Removes the active slot's draft if this form owns it; another window's draft stays. */
  function removeOwnSnapshot(): void {
    if (activeKey !== null && ownedSnapshotJson !== null && matchesStoredSnapshot(activeKey, ownedSnapshotJson)) {
      removeDocumentDraft(activeKey)
    }
  }

  function applyAutomatic(applyChanges: () => void): void {
    const clean = activeKey !== null && baselineJson !== null && jsonSnapshot() === baselineJson
    applyChanges()
    if (clean) baselineJson = jsonSnapshot()
  }

  function captureSave(generation: number, getGeneration: () => number, isVisible: () => boolean): () => SaveOutcome {
    const key = getKey()
    const priorOwnedJson = ownedSnapshotJson
    flush()
    const savedJson = jsonSnapshot()
    const submittedOwnedJson = ownedSnapshotJson ?? priorOwnedJson
    return () => {
      const sameSlotIsOpen = !disposed && isVisible() && getKey() === key
      const sameFormIsOpen = savedJson === null || jsonSnapshot() === savedJson
      const outcome = generation !== getGeneration() || !sameSlotIsOpen ? 'left' : sameFormIsOpen ? 'saved' : 'edited'

      // The response belongs to this submitted snapshot (or the restored draft it completed), not
      // merely to the slot. A later editor may have written a newer draft while this request ran.
      if (key !== null && (
        (savedJson !== null && matchesStoredSnapshot(key, savedJson)) ||
        (submittedOwnedJson !== null && matchesStoredSnapshot(key, submittedOwnedJson))
      )) {
        removeDocumentDraft(key)
      }
      if (outcome === 'saved' && key !== null && key === activeKey) {
        clearTimer()
        // an edit typed during the save, written to the slot and then taken back
        removeOwnSnapshot()
        activeKey = null
        baselineJson = null
        ownedSnapshotJson = null
      }
      return outcome
    }
  }

  function moveToCurrentSlot(): void {
    clearTimer()
    const key = currentKey()
    if (activeKey !== key) removeOwnSnapshot()
    activeKey = key
    baselineJson = null
    ownedSnapshotJson = null
    flush()
  }

  function pause(): void {
    flush()
    activeKey = null
    baselineJson = null
    ownedSnapshotJson = null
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
  return { offerRecovery, schedule, flush, captureSave, moveToCurrentSlot, applyAutomatic, pause }
}

function sameStoredDraft(
  original: { savedAt: string; data: unknown },
  current: { savedAt: string; data: unknown } | null
): boolean {
  if (!current || current.savedAt !== original.savedAt) return false
  try {
    return JSON.stringify(current.data) === JSON.stringify(original.data)
  } catch {
    return false
  }
}

function text(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

function numberOrNull(value: unknown): number | null {
  if (value === null || value === undefined || value === '') return null
  const number = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(number) ? number : null
}
