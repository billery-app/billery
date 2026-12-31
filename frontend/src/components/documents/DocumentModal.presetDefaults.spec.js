import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import DocumentModal from './DocumentModal.vue'
import CustomerPicker from '../masterdata/CustomerPicker.vue'
import ConfirmHost from '../ui/ConfirmHost.vue'
import { session } from '../../services/platform/session.js'
import { documentDraftKey, readDocumentDraft, writeDocumentDraft } from '../../utils/documents/browserDocumentDraft.ts'

/**
 * Customer presets (#142) fill only what is empty or was filled by a preset before: a due date
 * or template the user chose, or one restored from a local draft, stays. An automatic due date
 * follows a change of customer (and is cleared when the new one has no term and the company no
 * default) and of the invoice date. Reopening a new document for the same preselected customer
 * applies the presets again. Skonto "none" of a customer (0 %) wins over the company default.
 */
const state = vi.hoisted(() => ({
  owner: /** @type {Record<string, unknown>} */ ({}),
  customers: /** @type {Record<number, Record<string, unknown>>} */ ({}),
  templates: [
    { id: 12, name: 'Stammkunde', documentTypeId: 1 },
    { id: 14, name: 'Eigene Wahl', documentTypeId: 1 },
    { id: 15, name: 'Zweitkunde', documentTypeId: 1 }
  ]
}))

vi.mock('../../services/api/invoiceService.js', () => ({
  default: {
    getInvoice: vi.fn(() => Promise.resolve({ data: {} })),
    getNextInvoiceNumber: vi.fn(() => Promise.resolve({ data: 'AN-2026-001' })),
    createInvoice: vi.fn(() => Promise.resolve({ data: { id: 99 } })),
    updateInvoice: vi.fn(() => Promise.resolve({ data: { id: 7 } })),
    reviseDocument: vi.fn(() => Promise.resolve({ data: { id: 8 } }))
  }
}))
vi.mock('../../services/api/templateService.js', () => ({
  default: {
    getTemplates: vi.fn(() => Promise.resolve({ data: state.templates })),
    getTemplatesByDocumentType: vi.fn(type => Promise.resolve({ data: state.templates.filter(t => t.documentTypeId === Number(type)) })),
    getDefaultTemplate: vi.fn(() => Promise.resolve({ data: { id: 5, name: 'Default' } })),
    cloneForDocument: vi.fn(() => Promise.resolve({ data: { id: 99, name: 'clone' } })),
    getTemplate: vi.fn(id => Promise.resolve({ data: state.templates.find(t => t.id === Number(id)) ?? {} })),
    updateTemplate: vi.fn(() => Promise.resolve({ data: {} }))
  }
}))
vi.mock('../../services/api/customerService.js', () => ({
  default: {
    getCustomer: vi.fn(id => Promise.resolve({ data: state.customers[Number(id)] ?? {} })),
    getLastPrices: vi.fn(() => Promise.resolve({ data: [] })),
    getCustomerPage: vi.fn(() => Promise.resolve({ data: { items: [], page: 0, size: 20, total: 0 } }))
  }
}))
vi.mock('../../services/api/articleService.js', () => ({
  default: {
    getAll: vi.fn(() => Promise.resolve({ data: [] })),
    getCompanions: vi.fn(() => Promise.resolve({ data: [] }))
  }
}))
vi.mock('../../services/api/equipmentService.js', () => ({
  default: { getAll: vi.fn(() => Promise.resolve({ data: [] })) }
}))
vi.mock('../../services/api/ownerService.js', () => ({
  default: { getPrimaryOwner: vi.fn(() => Promise.resolve({ data: state.owner })) }
}))

/** Registers a customer for the picker and `GET /api/customers/{id}`. */
function customer(id, presets = {}) {
  const entry = { id, customerType: 'PERSON', firstName: 'Max', lastName: `Kunde ${id}`, itemPrices: [], ...presets }
  state.customers[id] = entry
  return entry
}

async function open(props = {}) {
  const wrapper = mount(DocumentModal, {
    props: { visible: false, articles: [], services: [], invoice: null, documentType: 1, ...props }
  })
  await wrapper.setProps({ visible: true })
  await flushPromises()
  return wrapper
}

function present(wrapper, selector) {
  expect(wrapper.find(selector).exists(), selector).toBe(true)
  return wrapper.find(selector)
}

async function choose(wrapper, chosen) {
  const picker = wrapper.findComponent(CustomerPicker)
  expect(picker.exists(), 'CustomerPicker').toBe(true)
  picker.vm.$emit('update:modelValue', chosen.id)
  picker.vm.$emit('update:customer', chosen)
  await flushPromises()
}

const deadline = wrapper => present(wrapper, '[data-testid="document-deadline"]').element.value

async function typeDeadline(wrapper, value) {
  await present(wrapper, '[data-testid="document-deadline"]').setValue(value)
  await flushPromises()
}

beforeEach(() => {
  state.owner = {}
  state.customers = {}
  window.localStorage.clear()
  session.mode = 'selfhost'
  session.user = null
  session.activeTenantId = null
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-03-01T10:00:00'))
})
afterEach(() => {
  vi.useRealTimers()
  vi.clearAllMocks()
  window.localStorage.clear()
})

describe('DocumentModal — an automatic due date follows customer and invoice date', () => {
  it('follows a change of customer and is cleared for one without any term', async () => {
    const wrapper = await open()

    await choose(wrapper, customer(1, { paymentTermDays: 10 }))
    expect(deadline(wrapper)).toBe('2026-03-11')
    await choose(wrapper, customer(2, { paymentTermDays: 20 }))
    expect(deadline(wrapper)).toBe('2026-03-21')
    await choose(wrapper, customer(3))
    expect(deadline(wrapper)).toBe('')
    wrapper.unmount()
  })

  it('follows a change of the invoice date', async () => {
    const wrapper = await open()
    await choose(wrapper, customer(1, { paymentTermDays: 10 }))
    expect(deadline(wrapper)).toBe('2026-03-11')

    await present(wrapper, 'input[type="date"][required]').setValue('2026-03-05')
    await flushPromises()

    expect(deadline(wrapper)).toBe('2026-03-15')
    wrapper.unmount()
  })
})

describe('DocumentModal — values the user set stay', () => {
  it('keeps a due date typed by hand across a change of customer and invoice date', async () => {
    const wrapper = await open()
    await choose(wrapper, customer(1, { paymentTermDays: 10 }))
    expect(deadline(wrapper)).toBe('2026-03-11')

    await typeDeadline(wrapper, '2026-04-15')
    await choose(wrapper, customer(2, { paymentTermDays: 20 }))
    expect(deadline(wrapper)).toBe('2026-04-15')
    await present(wrapper, 'input[type="date"][required]').setValue('2026-03-05')
    await flushPromises()

    expect(deadline(wrapper)).toBe('2026-04-15')
    wrapper.unmount()
  })

  it('keeps a template chosen by hand for a customer without preferred template', async () => {
    const wrapper = await open()
    await choose(wrapper, customer(1, { preferredTemplateId: 12 }))
    expect(wrapper.vm.form.templateId).toBe(12)

    wrapper.vm.form.templateId = 14
    await flushPromises()
    await choose(wrapper, customer(2))

    expect(wrapper.vm.form.templateId).toBe(14)
    wrapper.unmount()
  })

  it('replaces a preferred template it set itself when the customer changes', async () => {
    const wrapper = await open()
    await choose(wrapper, customer(1, { preferredTemplateId: 12 }))
    expect(wrapper.vm.form.templateId).toBe(12)

    await choose(wrapper, customer(2, { preferredTemplateId: 15 }))

    expect(wrapper.vm.form.templateId).toBe(15)
    wrapper.unmount()
  })

  it('keeps a due date typed before the first customer was chosen', async () => {
    const wrapper = await open()
    await typeDeadline(wrapper, '2026-04-15')

    await choose(wrapper, customer(1, { paymentTermDays: 10 }))

    expect(deadline(wrapper)).toBe('2026-04-15')
    wrapper.unmount()
  })

  it('keeps a template chosen by hand for a customer with another preferred template', async () => {
    const wrapper = await open()
    await choose(wrapper, customer(1, { preferredTemplateId: 12 }))
    expect(wrapper.vm.form.templateId).toBe(12)

    wrapper.vm.form.templateId = 14
    await flushPromises()
    await choose(wrapper, customer(2, { preferredTemplateId: 15 }))

    expect(wrapper.vm.form.templateId).toBe(14)
    wrapper.unmount()
  })

  it('resets a preferred template it set itself to the type default for a customer without one', async () => {
    const wrapper = await open()
    await choose(wrapper, customer(1, { preferredTemplateId: 12 }))
    expect(wrapper.vm.form.templateId).toBe(12)

    await choose(wrapper, customer(2))

    expect(wrapper.vm.form.templateId).toBeNull()
    wrapper.unmount()
  })

  it('keeps due date and template of a restored local draft', async () => {
    customer(17, { paymentTermDays: 10, preferredTemplateId: 12 })
    const key = documentDraftKey({ mode: 'selfhost', documentId: null, documentTypeId: 1 })
    writeDocumentDraft(key, {
      customerId: 17, invoiceDate: '2026-02-20', dueDate: '2026-05-01', workStartDate: '', workEndDate: '',
      notes: 'Entwurf', items: [], templateId: 14, taxTreatment: 'STANDARD', taxExemptionReason: '',
      showWorkEndDate: false
    }, new Date('2026-02-28T10:00:00.000Z'))
    const host = mount(ConfirmHost, { attachTo: document.body })
    const wrapper = await open()
    expect(host.find('[data-testid="confirm-ok"]').exists(), 'the recovery prompt').toBe(true)

    await host.find('[data-testid="confirm-ok"]').trigger('click')
    await flushPromises()

    expect(wrapper.vm.form.customerId).toBe(17)
    expect(wrapper.vm.form.dueDate).toBe('2026-05-01')
    expect(wrapper.vm.form.templateId).toBe(14)
    wrapper.unmount()
    host.unmount()
  })
})

describe('DocumentModal — a preselected customer', () => {
  it('applies the presets on every opening of a new document for the same customer', async () => {
    customer(7, { paymentTermDays: 10, preferredTemplateId: 12 })
    const wrapper = await open({ initialCustomerId: 7 })
    expect(deadline(wrapper)).toBe('2026-03-11')
    expect(wrapper.vm.form.templateId).toBe(12)

    await wrapper.setProps({ visible: false })
    await flushPromises()
    window.localStorage.clear()
    await wrapper.setProps({ visible: true })
    await flushPromises()

    expect(deadline(wrapper)).toBe('2026-03-11')
    expect(wrapper.vm.form.templateId).toBe(12)
    wrapper.unmount()
  })
})

describe('DocumentModal — Skonto "none" of a customer', () => {
  it('shows no Skonto for a customer with "none", even with a company default', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    const wrapper = await open()
    await choose(wrapper, customer(1))
    expect(wrapper.find('[data-testid="cash-discount-info"]').exists(), 'the company default').toBe(true)

    await choose(wrapper, customer(2, { cashDiscountPercent: 0, cashDiscountDays: null }))

    expect(wrapper.find('[data-testid="cash-discount-info"]').exists()).toBe(false)
    wrapper.unmount()
  })
})

/**
 * Values the presets fill in are no user input for the local draft (useDocumentDraft): opening a
 * new document for a preselected customer and closing it untouched stores nothing, so the next
 * opening asks nothing. A real edit, including choosing a customer in the picker, is stored
 * together with the automatic values, and saving a restored draft that the presets completed
 * still removes it from its slot.
 */
describe('DocumentModal — automatic values and the local draft', () => {
  const key = () => documentDraftKey({ mode: 'selfhost', documentId: null, documentTypeId: 1 })

  async function close(wrapper) {
    await wrapper.setProps({ visible: false })
    await flushPromises()
  }

  async function reopen(wrapper) {
    await wrapper.setProps({ visible: true })
    await flushPromises()
  }

  it('stores no draft for a preselected customer that was only opened and closed', async () => {
    customer(7, { paymentTermDays: 10, preferredTemplateId: 12 })
    const host = mount(ConfirmHost, { attachTo: document.body })
    const wrapper = await open({ initialCustomerId: 7 })
    expect(deadline(wrapper)).toBe('2026-03-11')

    await close(wrapper)
    expect(readDocumentDraft(key()), 'a stored draft').toBeNull()
    await reopen(wrapper)

    expect(host.find('[data-testid="confirm-ok"]').exists(), 'the recovery prompt').toBe(false)
    expect(deadline(wrapper)).toBe('2026-03-11')
    wrapper.unmount()
    host.unmount()
  })

  it('stores an edit of the notes after such an opening, with the automatic values', async () => {
    customer(7, { paymentTermDays: 10, preferredTemplateId: 12 })
    const wrapper = await open({ initialCustomerId: 7 })
    expect(deadline(wrapper)).toBe('2026-03-11')

    await present(wrapper, '.document-notes-input').setValue('Nachtrag')
    await close(wrapper)

    expect(readDocumentDraft(key())?.data.notes).toBe('Nachtrag')
    expect(readDocumentDraft(key())?.data.dueDate).toBe('2026-03-11')
    wrapper.unmount()
  })

  it('stores a customer chosen in the picker, with the automatic due date', async () => {
    const wrapper = await open()
    await choose(wrapper, customer(1, { paymentTermDays: 10 }))
    expect(deadline(wrapper)).toBe('2026-03-11')

    await close(wrapper)

    expect(readDocumentDraft(key())?.data.customerId).toBe(1)
    expect(readDocumentDraft(key())?.data.dueDate).toBe('2026-03-11')
    wrapper.unmount()
  })

  it('removes a restored draft that the presets completed once the document is saved', async () => {
    customer(17, { paymentTermDays: 10, preferredTemplateId: 12 })
    writeDocumentDraft(key(), {
      customerId: 17, invoiceDate: '2026-03-01', dueDate: '', workStartDate: '', workEndDate: '',
      notes: 'Entwurf', items: [], templateId: null, taxTreatment: 'STANDARD', taxExemptionReason: '',
      showWorkEndDate: false
    }, new Date('2026-02-28T10:00:00.000Z'))
    const host = mount(ConfirmHost, { attachTo: document.body })
    const wrapper = await open()
    expect(host.find('[data-testid="confirm-ok"]').exists(), 'the recovery prompt').toBe(true)
    await host.find('[data-testid="confirm-ok"]').trigger('click')
    await flushPromises()
    expect(wrapper.vm.form.dueDate).toBe('2026-03-11')
    expect(wrapper.vm.form.templateId).toBe(12)

    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    await wrapper.vm.submit()
    await flushPromises()

    expect(invoiceAPI.createInvoice).toHaveBeenCalledTimes(1)
    expect(readDocumentDraft(key()), 'the draft slot').toBeNull()
    wrapper.unmount()
    host.unmount()
  })
})
