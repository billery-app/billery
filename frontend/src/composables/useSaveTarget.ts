import { computed, onBeforeUnmount, shallowRef, type ComputedRef } from 'vue'
import type { InvoiceDto } from '../api/types.js'
import invoiceAPI from '../services/api/invoiceService.js'
import { documentContentChanged } from '../utils/documents/documentContent.ts'
import { isDraft } from '../utils/documents/documentStatus.ts'

/** What the document form submits; cleared service dates are sent as null. */
export type DocumentSubmission = Parameters<typeof invoiceAPI.createInvoice>[0]

/** A stored document and the event that tells the list about it. */
export interface StoredDocument {
  event: 'created' | 'updated'
  document: InvoiceDto
}

/** Which document an open form saves to, and the saves themselves. */
export interface SaveTarget {
  /** The document the form edits; null while it creates one. */
  target: ComputedRef<InvoiceDto | null>
  /** Whether the open form has moved on to a document it saved itself. */
  hasAdopted: () => boolean
  /** Continue the open form on the document a save just returned. */
  adopt: (document: InvoiceDto) => void
  /** Back to the document the parent opened (the form opened or closed). */
  reset: () => void
  /** Create, update or revise the target; null when there is nothing to save. */
  store: (data: DocumentSubmission) => Promise<StoredDocument | null>
  /**
   * Run the open form's saves one after another; `save` answers whether it closed the form. A save
   * still waiting when its form closes, shows another document or unmounts is dropped.
   */
  inTurn: (getForm: () => number, save: (form: number) => Promise<boolean>) => Promise<void>
}

/**
 * The parent names the document a form opens with. When a save succeeds while the user has typed
 * on, the form stays open and its next save must go to the draft that save returned: creating again
 * would make a duplicate, and a revised offer is cancelled by then. The parent's prop stays as it
 * is, so adopting a document never looks like opening another one.
 */
export function useSaveTarget(getOpened: () => InvoiceDto | null): SaveTarget {
  const adopted = shallowRef<InvoiceDto | null>(null)
  const target = computed(() => adopted.value ?? getOpened())
  let running: { form: number; closed: Promise<boolean> } | null = null
  let disposed = false

  async function store(data: DocumentSubmission): Promise<StoredDocument | null> {
    const current = target.value
    if (!current) {
      return { event: 'created', document: (await invoiceAPI.createInvoice(data)).data }
    }
    const id = current.id as number
    if (isDraft(current.documentStatusId)) {
      return { event: 'updated', document: (await invoiceAPI.updateInvoice(id, data as InvoiceDto)).data }
    }
    if (!documentContentChanged(current, data)) return null
    // An eligible offer or cost calculation: the change becomes its next version ("/2") and the
    // edited one is cancelled, in one server step. Two requests (cancel, then create) left a
    // cancelled offer without a new version when the second one failed.
    return { event: 'created', document: (await invoiceAPI.reviseDocument(id, data)).data }
  }

  async function inTurn(getForm: () => number, save: (form: number) => Promise<boolean>): Promise<void> {
    const form = getForm()
    // A second "Speichern" during a save waits for it: only then is the document to update known.
    while (running?.form === form) {
      if (await running.closed) return
    }
    // Before taking the turn, which by now may belong to a save of the form opened since.
    if (disposed || form !== getForm()) return
    const turn = { form, closed: save(form) }
    running = turn
    try {
      await turn.closed
    } finally {
      if (running === turn) running = null
    }
  }

  onBeforeUnmount(() => { disposed = true })

  return {
    target,
    hasAdopted: () => adopted.value !== null,
    adopt: document => { adopted.value = document },
    reset: () => { adopted.value = null },
    store,
    inTurn
  }
}
