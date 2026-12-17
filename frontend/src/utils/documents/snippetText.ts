import type { InjectionKey } from 'vue'
import type { Customer, InvoiceDto, Owner } from '../../api/types.js'
import { deadlineKind } from '../../data/documentTypes.ts'
import { buildPreviewVariables } from '../template/invoiceVariables.ts'
import { formatVariables, ownerVariables } from '../template/previewData.ts'
import { VARIABLE_REGISTRY } from '../template/variableRegistry.ts'
import { chargesVat, SMALL_BUSINESS, SMALL_BUSINESS_NOTICE, type VatTotals } from './vat.ts'

/** DocumentModal supplies its live form to the notes and every nested row. */
export const SNIPPET_TEXT: InjectionKey<(text: string) => string> = Symbol('snippetText')

/**
 * Values at the moment of insertion. Only the canonical keys go into the resolver so aliases
 * use the same formatted dates and amounts. Missing fields (including dunning fields) stay empty.
 */
export function documentSnippetValues(form: InvoiceDto, customer: Customer | null, owner: Owner | null,
  vat: VatTotals): Record<string, unknown> {
  const treatment = owner?.smallBusiness ? SMALL_BUSINESS : form.taxTreatment
  const deadline = deadlineKind(form.documentTypeId)
  const { variables } = buildPreviewVariables({
    // When switching drafts the previous customer can still be present during the new lookup.
    customer: customer?.id === form.customerId ? customer : null,
    invoice: {
      // The printed draft number is German in every interface language (variables.md).
      invoiceNumber: form.invoiceNumber || 'ENTWURF',
      invoiceDate: form.invoiceDate,
      workStartDate: form.workStartDate,
      workEndDate: form.workEndDate,
      dueDate: deadline === 'dueDate' ? form.dueDate : undefined,
      offerValidUntil: deadline === 'validUntil' ? form.dueDate : undefined,
      notes: form.notes,
      netAmount: vat.net,
      grossAmount: vat.gross,
      taxAmount: vat.tax,
      taxRate: chargesVat(treatment) ? 19 : 0
    }
  })
  const values = formatVariables({
    ...ownerVariables(owner), ...variables, rabatt: 0,
    kleinunternehmer_hinweis: treatment === SMALL_BUSINESS ? SMALL_BUSINESS_NOTICE : ''
  })
  return Object.fromEntries(VARIABLE_REGISTRY.map(({ name }) => [name, values[name] ?? '']))
}

/** Replace the selected range and notify the field's existing Vue input listener. */
export function insertText(field: HTMLTextAreaElement, text: string): void {
  field.setRangeText(text, field.selectionStart, field.selectionEnd, 'end')
  field.dispatchEvent(new Event('input', { bubbles: true }))
  field.focus()
}
