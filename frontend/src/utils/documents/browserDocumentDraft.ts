import type { ApiItem } from './formItems.ts'

const DRAFT_VERSION = 1
const DRAFT_PREFIX = 'billery.documentDraft.v1'

/** The identity boundary and document slot used for a browser-local form draft. */
export interface DocumentDraftScope {
  mode: string
  userId?: string | number | null
  tenantId?: string | number | null
  documentId?: number | null
  documentTypeId: number
}

/** Only editable form values are stored; server-owned number and lifecycle fields are excluded. */
export interface DocumentFormDraft {
  customerId: string | number
  invoiceDate: string
  dueDate: string
  workStartDate: string
  workEndDate: string
  notes: string
  items: ApiItem[]
  templateId: number | null
  taxTreatment: string
  taxExemptionReason: string
  showWorkEndDate: boolean
}

/** A versioned form snapshot together with the time it was last written. */
export interface StoredDocumentDraft<T = unknown> {
  version: 1
  savedAt: string
  data: T
}

/**
 * A slot per saved document, or per new document type. SaaS slots are isolated by both user and
 * tenant so switching companies or accounts cannot offer another context's local form.
 */
export function documentDraftKey(scope: DocumentDraftScope): string | null {
  const account = scope.mode === 'saas'
    ? scope.userId == null || scope.tenantId == null
      ? null
      : `saas:${encodeURIComponent(String(scope.userId))}:${encodeURIComponent(String(scope.tenantId))}`
    : 'local'
  if (!account || !Number.isFinite(scope.documentTypeId)) return null

  const target = scope.documentId == null
    ? `new:${scope.documentTypeId}`
    : `document:${encodeURIComponent(String(scope.documentId))}`
  return `${DRAFT_PREFIX}:${account}:${target}:type:${scope.documentTypeId}`
}

/** Reads a draft without letting blocked or malformed browser storage affect the form. */
export function readDocumentDraft<T = unknown>(key: string): StoredDocumentDraft<T> | null {
  const raw = accessStorage(storage => storage.getItem(key), null)
  if (raw === null) return null

  try {
    const value: unknown = JSON.parse(raw)
    if (!isRecord(value)
      || value.version !== DRAFT_VERSION
      || typeof value.savedAt !== 'string'
      || !Number.isFinite(Date.parse(value.savedAt))
      || value.data === null
      || typeof value.data !== 'object') {
      removeDocumentDraft(key)
      return null
    }
    return value as unknown as StoredDocumentDraft<T>
  } catch {
    removeDocumentDraft(key)
    return null
  }
}

/** Writes a detached JSON snapshot; quota and privacy-mode failures are intentionally non-fatal. */
export function writeDocumentDraft<T>(key: string, data: T, now = new Date()): boolean {
  try {
    const value = JSON.stringify({ version: DRAFT_VERSION, savedAt: now.toISOString(), data })
    if (value === undefined) return false
    return accessStorage(storage => {
      storage.setItem(key, value)
      return true
    }, false)
  } catch {
    return false
  }
}

/** Removes a local form snapshot; a missing or inaccessible store is harmless. */
export function removeDocumentDraft(key: string): boolean {
  return accessStorage(storage => {
    storage.removeItem(key)
    return true
  }, false)
}

/** Validates and limits stored form values before they are applied to Vue's editor state. */
export function normalizeDocumentFormDraft(value: unknown): DocumentFormDraft | null {
  if (!isRecord(value) || !Array.isArray(value.items)) return null
  const items = value.items.map(normalizeItem)
  if (items.some(item => item === null)) return null
  const customerId = value.customerId
  const templateId = finiteNumberOrNull(value.templateId)

  return {
    customerId: typeof customerId === 'number' && Number.isFinite(customerId)
      ? customerId
      : typeof customerId === 'string' ? customerId : '',
    invoiceDate: text(value.invoiceDate),
    dueDate: text(value.dueDate),
    workStartDate: text(value.workStartDate),
    workEndDate: text(value.workEndDate),
    notes: text(value.notes),
    items: items as ApiItem[],
    templateId,
    taxTreatment: text(value.taxTreatment) || 'STANDARD',
    taxExemptionReason: text(value.taxExemptionReason),
    showWorkEndDate: value.showWorkEndDate === true
  }
}

function accessStorage<T>(action: (storage: Storage) => T, fallback: T): T {
  try {
    if (typeof window === 'undefined') return fallback
    return action(window.localStorage)
  } catch {
    return fallback
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

function text(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

function finiteNumberOrNull(value: unknown): number | null {
  if (value === null || value === undefined || value === '') return null
  const number = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(number) ? number : null
}

function numberOrText(value: unknown, fallback: number): number | string {
  if (typeof value === 'number' && Number.isFinite(value)) return value
  return typeof value === 'string' && value.length <= 100 ? value : fallback
}

function normalizeItem(value: unknown): ApiItem | null {
  if (!isRecord(value) || typeof value.itemType !== 'string') return null
  const rawChildren = value.children
  if (rawChildren !== undefined && rawChildren !== null && !Array.isArray(rawChildren)) return null
  const children = (Array.isArray(rawChildren) ? rawChildren : []).map(normalizeItem)
  if (children.some(item => item === null)) return null

  return {
    id: finiteNumberOrNull(value.id),
    itemType: value.itemType,
    itemId: finiteNumberOrNull(value.itemId) ?? 0,
    itemName: text(value.itemName),
    itemDescription: text(value.itemDescription),
    quantity: numberOrText(value.quantity, 0),
    unitPrice: numberOrText(value.unitPrice, 0),
    unit: text(value.unit),
    taxRate: numberOrText(value.taxRate, 19),
    parentItemId: finiteNumberOrNull(value.parentItemId),
    unbilledItemId: finiteNumberOrNull(value.unbilledItemId),
    children: children as ApiItem[]
  }
}
