import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import {
  documentDraftKey,
  normalizeDocumentFormDraft,
  readDocumentDraft,
  removeDocumentDraft,
  writeDocumentDraft
} from './browserDocumentDraft.ts'

const key = 'billery.documentDraft.v1:test'
let storageDescriptor: PropertyDescriptor | undefined

beforeEach(() => {
  storageDescriptor = Object.getOwnPropertyDescriptor(window, 'localStorage')
  window.localStorage.clear()
})

afterEach(() => {
  if (storageDescriptor) Object.defineProperty(window, 'localStorage', storageDescriptor)
  else Reflect.deleteProperty(window, 'localStorage')
})

describe('browser document drafts', () => {
  it('uses a document id or new document type, isolated by SaaS user and tenant', () => {
    const document = { mode: 'selfhost', documentId: 21, documentTypeId: 2 }
    const fresh = { mode: 'selfhost', documentId: null, documentTypeId: 2 }
    const saas = { mode: 'saas', userId: 'user-1', tenantId: 4, documentId: 21, documentTypeId: 2 }

    expect(documentDraftKey(document)).toContain('document:21')
    expect(documentDraftKey(fresh)).toContain('new:2')
    expect(documentDraftKey({ ...saas, tenantId: 5 })).not.toBe(documentDraftKey(saas))
    expect(documentDraftKey({ ...saas, userId: 'user-2' })).not.toBe(documentDraftKey(saas))
    expect(documentDraftKey({ ...saas, tenantId: null })).toBeNull()
  })

  it('writes, reads, timestamps and removes an isolated form snapshot', () => {
    const snapshot = {
      customerId: 17,
      invoiceDate: '2026-12-17',
      dueDate: '',
      workStartDate: '',
      workEndDate: '',
      notes: 'Hinweis',
      items: [{ itemType: 'service', itemName: 'Beratung', unitPrice: 100, children: [] }],
      templateId: 3,
      taxTreatment: 'STANDARD',
      taxExemptionReason: '',
      showWorkEndDate: false
    }
    const time = new Date('2026-12-17T12:30:00.000Z')

    expect(writeDocumentDraft(key, snapshot, time)).toBe(true)
    expect(readDocumentDraft(key)).toEqual({ version: 1, savedAt: time.toISOString(), data: snapshot })
    expect(normalizeDocumentFormDraft(readDocumentDraft(key)?.data)).toMatchObject(snapshot)
    expect(removeDocumentDraft(key)).toBe(true)
    expect(readDocumentDraft(key)).toBeNull()
  })

  it('ignores and removes malformed entries', () => {
    window.localStorage.setItem(key, '{broken')
    expect(readDocumentDraft(key)).toBeNull()
    expect(window.localStorage.getItem(key)).toBeNull()
    expect(normalizeDocumentFormDraft({ items: [{ children: [null] }] })).toBeNull()
  })

  it('treats an unavailable localStorage getter or blocked methods as a non-fatal failure', () => {
    Object.defineProperty(window, 'localStorage', {
      configurable: true,
      get() { throw new DOMException('Blocked', 'SecurityError') }
    })
    expect(readDocumentDraft(key)).toBeNull()
    expect(writeDocumentDraft(key, {})).toBe(false)
    expect(removeDocumentDraft(key)).toBe(false)

    Object.defineProperty(window, 'localStorage', {
      configurable: true,
      value: {
        getItem() { throw new DOMException('Blocked', 'SecurityError') },
        setItem() { throw new DOMException('Blocked', 'SecurityError') },
        removeItem() { throw new DOMException('Blocked', 'SecurityError') }
      } as unknown as Storage
    })
    expect(readDocumentDraft(key)).toBeNull()
    expect(writeDocumentDraft(key, {})).toBe(false)
    expect(removeDocumentDraft(key)).toBe(false)
  })
})
