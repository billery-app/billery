import { deadlineKind } from '../../data/documentTypes.ts'
import { chargesVat } from './vat.ts'

/** The fields of an editable document that make up its customer-visible content. */
export interface DocumentContentSource {
  /** Server-owned fields are present on API responses but deliberately ignored by the comparison. */
  invoiceNumber?: unknown
  documentStatusId?: unknown
  paidDate?: unknown
  customerId?: unknown
  documentTypeId?: unknown
  invoiceDate?: unknown
  dueDate?: unknown
  offerValidUntil?: unknown
  workStartDate?: unknown
  workEndDate?: unknown
  notes?: unknown
  taxTreatment?: unknown
  taxRate?: unknown
  taxExemptionReason?: unknown
  templateId?: unknown
  items?: unknown
}

/**
 * Compares editable content, not server-owned numbering, payment data or lifecycle status. Item ids
 * and UI keys are ignored; all customer-visible line values and nested rows are compared.
 */
export function documentContentChanged(
  original: DocumentContentSource | null | undefined,
  edited: DocumentContentSource
): boolean {
  if (!original) return true
  return JSON.stringify(contentOf(original)) !== JSON.stringify(contentOf(edited))
}

function contentOf(document: DocumentContentSource): unknown {
  const taxTreatment = text(document.taxTreatment) || 'STANDARD'
  const kind = deadlineKind(numberOrNull(document.documentTypeId))
  const deadline = kind === 'validUntil'
    ? textOrNull(document.offerValidUntil) ?? textOrNull(document.dueDate)
    : kind === 'dueDate'
      ? textOrNull(document.dueDate) ?? textOrNull(document.offerValidUntil)
      : null
  return {
    customerId: numberOrNull(document.customerId),
    documentTypeId: numberOrNull(document.documentTypeId),
    invoiceDate: textOrNull(document.invoiceDate),
    deadline,
    workStartDate: textOrNull(document.workStartDate),
    workEndDate: textOrNull(document.workEndDate),
    notes: text(document.notes),
    taxTreatment,
    // The stored document rate is zero whenever the treatment does not charge VAT; the field sent
    // by an editor is only meaningful under STANDARD taxation.
    taxRate: chargesVat(taxTreatment) ? numberValue(document.taxRate, 19) : 0,
    taxExemptionReason: text(document.taxExemptionReason),
    templateId: numberOrNull(document.templateId),
    items: Array.isArray(document.items) ? document.items.map(contentOfItem) : []
  }
}

function contentOfItem(value: unknown): unknown {
  const item = asRecord(value)
  if (!item) return null
  return {
    itemType: text(item.itemType).toLowerCase(),
    itemId: numberOrNull(item.itemId),
    itemName: text(item.itemName),
    itemDescription: text(item.itemDescription),
    quantity: numberValue(item.quantity, 0),
    unitPrice: numberValue(item.unitPrice, 0),
    unit: text(item.unit),
    taxRate: numberValue(item.taxRate, 19),
    unbilledItemId: numberOrNull(item.unbilledItemId),
    children: Array.isArray(item.children) ? item.children.map(contentOfItem) : []
  }
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? value as Record<string, unknown>
    : null
}

function text(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

function textOrNull(value: unknown): string | null {
  const result = text(value)
  return result === '' ? null : result
}

function numberOrNull(value: unknown): number | null {
  if (value === null || value === undefined || value === '') return null
  const number = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(number) ? number : null
}

function numberValue(value: unknown, fallback: number): number {
  const number = value === null || value === undefined || value === ''
    ? fallback
    : typeof value === 'number' ? value : Number(value)
  return Number.isFinite(number) ? number : fallback
}
