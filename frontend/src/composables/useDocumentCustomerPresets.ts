import { watch, type ComputedRef, type Ref } from 'vue'
import customerAPI from '../services/api/customerService.js'
import templateAPI from '../services/api/templateService.js'
import { localToday } from '../utils/dates.ts'
import {
  addDaysIso,
  effectivePaymentTermDays,
  optionalNumber,
  resolveCatalogUnitPrice,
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
 * calculates the due date for new invoices from customer/company payment term (keeping any manual
 * due date when no term applies), adopts the preferred template only when its document type
 * matches the new document, and resolves customer-specific prices or discounts on catalog lines.
 */
export function useDocumentCustomerPresets(options: {
  form: Ref<DocumentFormLike>
  selectedCustomer: Ref<(CustomerPresetLike & { id?: number }) | null>
  owner: Ref<OwnerPresetLike | null>
  isEditMode: ComputedRef<boolean>
  targetTypeId: ComputedRef<number>
  isInvoiceDocument: ComputedRef<boolean>
}) {
  const { form, selectedCustomer, owner, isEditMode, targetTypeId, isInvoiceDocument } = options
  let requestGen = 0

  async function applyForCustomer(id: number): Promise<void> {
    const gen = ++requestGen
    let customer =
      selectedCustomer.value && Number(selectedCustomer.value.id) === id
        ? selectedCustomer.value
        : null
    try {
      const response = await customerAPI.getCustomer(id)
      if (gen !== requestGen) return
      if (response?.data && Number(response.data.id) === id) {
        customer = response.data as CustomerPresetLike & { id?: number }
        selectedCustomer.value = customer
      }
    } catch {
      // keep the picker's customer if the lookup fails
    }
    if (gen !== requestGen || !customer || isEditMode.value) return

    if (isInvoiceDocument.value) {
      const termDays = effectivePaymentTermDays(customer, owner.value)
      if (termDays !== null) {
        form.value.dueDate = addDaysIso(form.value.invoiceDate || localToday(), termDays)
      }
    }

    const preferredId = optionalNumber(customer.preferredTemplateId)
    if (preferredId === null) {
      form.value.templateId = null
      return
    }
    try {
      const tplResponse = await templateAPI.getTemplate(preferredId)
      if (gen !== requestGen || Number(form.value.customerId) !== id) return
      const tpl = tplResponse?.data
      form.value.templateId =
        tpl && Number(tpl.documentTypeId) === Number(targetTypeId.value) ? preferredId : null
    } catch {
      if (gen === requestGen) form.value.templateId = null
    }
  }

  watch(
    () => Number(form.value.customerId) || 0,
    id => {
      if (id > 0) void applyForCustomer(id)
    }
  )

  function catalogPrice(
    kind: 'article' | 'service',
    entry: { id?: number, salesPrice?: number, hourlyRate?: number }
  ): number {
    const base = kind === 'article' ? entry.salesPrice : entry.hourlyRate
    return resolveCatalogUnitPrice(kind, entry.id, base, selectedCustomer.value)
  }

  return { catalogPrice }
}
