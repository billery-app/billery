import { watch, type ComputedRef, type Ref } from 'vue'
import customerAPI from '../services/api/customerService.js'
import templateAPI from '../services/api/templateService.js'
import { localToday } from '../utils/dates.ts'
import {
  addDaysIso,
  effectivePaymentTermDays,
  optionalNumber,
  resolveCatalogUnitPrice,
  type CatalogPriceResolver,
  type CustomerPresetLike,
  type OwnerPresetLike
} from '../utils/documents/customerPresets.ts'

interface DocumentFormLike {
  customerId?: number | string | null
  invoiceDate?: string | null
  dueDate?: string | null
  templateId?: number | null
}

/**
 * Applies customer presets (#142) inside DocumentModal: loads the full customer when selected,
 * calculates the due date for new invoices only when the field is empty or still holds an
 * automatic value (following customer and invoice-date changes, never replacing manual or
 * restored-draft input), adopts or resets the preferred template under the same rule, and
 * provides one shared price resolver for every catalog line source.
 */
export function useDocumentCustomerPresets(options: {
  form: Ref<DocumentFormLike>
  selectedCustomer: Ref<(CustomerPresetLike & { id?: number }) | null>
  owner: Ref<OwnerPresetLike | null>
  isEditMode: ComputedRef<boolean>
  targetTypeId: ComputedRef<number>
  isInvoiceDocument: ComputedRef<boolean>
  applyAutomatic?: (applyChanges: () => void) => void
}) {
  const { form, selectedCustomer, owner, isEditMode, targetTypeId, isInvoiceDocument } = options
  const applyAuto = options.applyAutomatic ?? ((fn: () => void) => fn())
  let requestGen = 0
  let active = true
  let autoDueDate: string | null = null
  let autoTemplateId: number | null = null

  function canOverwriteDueDate(): boolean {
    const current = form.value.dueDate ?? ''
    return current === '' || (autoDueDate !== null && current === autoDueDate)
  }

  function canOverwriteTemplate(): boolean {
    const current = form.value.templateId ?? null
    return current === null || (autoTemplateId !== null && current === autoTemplateId)
  }

  /** Resets preset tracking while the modal prepares its form or offers local-draft recovery. */
  function pause(): void {
    active = false
    requestGen++
    autoDueDate = null
    autoTemplateId = null
  }

  /** Resumes preset handling and applies presets for an already-selected (or preselected) customer. */
  function activate(): void {
    active = true
    const id = Number(form.value.customerId) || 0
    if (id > 0) void applyForCustomer(id)
  }

  async function applyForCustomer(id: number): Promise<void> {
    const gen = ++requestGen
    let customer =
      selectedCustomer.value && Number(selectedCustomer.value.id) === id
        ? selectedCustomer.value
        : null
    try {
      const response = await customerAPI.getCustomer(id)
      if (gen !== requestGen || !active) return
      if (response?.data && Number(response.data.id) === id) {
        customer = response.data as CustomerPresetLike & { id?: number }
        selectedCustomer.value = customer
      }
    } catch {
      // keep the picker's customer if the lookup fails
    }
    if (gen !== requestGen || !active || !customer || isEditMode.value) return

    if (isInvoiceDocument.value && canOverwriteDueDate()) {
      const termDays = effectivePaymentTermDays(customer, owner.value)
      applyAuto(() => {
        if (termDays !== null) {
          const next = addDaysIso(form.value.invoiceDate || localToday(), termDays)
          form.value.dueDate = next
          autoDueDate = next
        } else {
          form.value.dueDate = ''
          autoDueDate = null
        }
      })
    }

    if (!canOverwriteTemplate()) return
    const preferredId = optionalNumber(customer.preferredTemplateId)
    if (preferredId === null) {
      applyAuto(() => {
        form.value.templateId = null
        autoTemplateId = null
      })
      return
    }
    try {
      const tplResponse = await templateAPI.getTemplate(preferredId)
      if (gen !== requestGen || !active || Number(form.value.customerId) !== id) return
      if (!canOverwriteTemplate()) return
      const tpl = tplResponse?.data
      const matched = tpl && Number(tpl.documentTypeId) === Number(targetTypeId.value) ? preferredId : null
      applyAuto(() => {
        form.value.templateId = matched
        autoTemplateId = matched
      })
    } catch {
      if (gen === requestGen && active && canOverwriteTemplate()) {
        applyAuto(() => {
          form.value.templateId = null
          autoTemplateId = null
        })
      }
    }
  }

  watch(
    () => Number(form.value.customerId) || 0,
    id => {
      if (active && id > 0) void applyForCustomer(id)
    }
  )

  watch(
    () => form.value.invoiceDate,
    () => {
      if (!active || isEditMode.value || !isInvoiceDocument.value) return
      if (autoDueDate === null || form.value.dueDate !== autoDueDate || !selectedCustomer.value) return
      const termDays = effectivePaymentTermDays(selectedCustomer.value, owner.value)
      if (termDays !== null) {
        const next = addDaysIso(form.value.invoiceDate || localToday(), termDays)
        applyAuto(() => {
          form.value.dueDate = next
          autoDueDate = next
        })
      }
    }
  )

  const resolvePrice: CatalogPriceResolver = (kind, itemId, catalogPrice) =>
    resolveCatalogUnitPrice(kind, itemId, catalogPrice, selectedCustomer.value)

  function catalogPrice(
    kind: 'article' | 'service',
    entry: { id?: number, salesPrice?: number, hourlyRate?: number }
  ): number {
    return resolvePrice(kind, entry.id, kind === 'article' ? entry.salesPrice : entry.hourlyRate)
  }

  return { catalogPrice, resolvePrice, pause, activate }
}
