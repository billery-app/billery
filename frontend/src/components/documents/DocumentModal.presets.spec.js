import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import DocumentModal from './DocumentModal.vue'
import CustomerPicker from '../masterdata/CustomerPicker.vue'

/**
 * Customer presets in the document editor (#142): choosing a customer fills the due date from the
 * customer's payment term or the company default, applies the customer's prices or its
 * customer-wide discount to catalog lines (the price history of #139 stays visible beside them),
 * takes the preferred template only when its document type matches the new document (otherwise
 * the type default stays), keeps a due date typed in by hand when no payment term applies, shows a different billing address and the Skonto that applies.
 *
 * The customer comes from the picker (`update:customer`) and, with all its presets, from
 * `GET /api/customers/{id}`; the company defaults from `GET /api/owners/primary`.
 */
const state = vi.hoisted(() => ({
  owner: /** @type {Record<string, unknown>} */ ({}),
  customer: /** @type {Record<string, unknown>} */ ({}),
  lastPrices: /** @type {unknown[]} */ ([]),
  /** The templates of the company: 12 for invoices, 13 for offers. */
  templates: [
    { id: 12, name: 'Stammkunde', documentTypeId: 1 },
    { id: 13, name: 'Angebot Stammkunde', documentTypeId: 2 }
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
    getCustomer: vi.fn(() => Promise.resolve({ data: state.customer })),
    getLastPrices: vi.fn(() => Promise.resolve({ data: state.lastPrices })),
    getCustomerPage: vi.fn(() => Promise.resolve({ data: { items: [], page: 0, size: 20, total: 0 } }))
  }
}))
vi.mock('../../services/api/articleService.js', () => ({
  default: {
    getAll: vi.fn(() => Promise.resolve({ data: [] })),
    getCompanions: vi.fn(() => Promise.resolve({ data: [] })),
    createArticle: vi.fn(form => Promise.resolve({ data: { id: 31, ...form } })),
    createService: vi.fn(form => Promise.resolve({ data: { id: 32, ...form } }))
  }
}))
vi.mock('../../services/api/equipmentService.js', () => ({
  default: { getAll: vi.fn(() => Promise.resolve({ data: [] })) }
}))
vi.mock('../../services/api/ownerService.js', () => ({
  default: { getPrimaryOwner: vi.fn(() => Promise.resolve({ data: state.owner })) }
}))

const articles = [
  { id: 1, name: 'Heizkörper', description: '600x1000', salesPrice: 180, unit: 'Stk', taxRate: 19 },
  { id: 2, name: 'Ventil', description: 'Standard', salesPrice: 33.33, unit: 'Stk', taxRate: 19 }
]
const services = [
  { id: 10, name: 'Wartung', description: 'Inspektion', hourlyRate: 70, unit: 'Std', taxRate: 19, articleId: null }
]

/** A customer without presets, as the picker and the API send it. */
function customer(presets = {}) {
  return { id: 7, customerType: 'PERSON', firstName: 'Max', lastName: 'Zimmer', street: 'Lieferstraße', houseNumber: 5, postalCode: '10115', city: 'Berlin', itemPrices: [], ...presets }
}

async function open(documentType = 1, props = {}) {
  const wrapper = mount(DocumentModal, {
    props: { visible: false, articles, services, invoice: null, documentType, ...props }
  })
  await wrapper.setProps({ visible: true })
  await flushPromises()
  return wrapper
}

/**
 * The element behind a selector, after asserting that it is there: a missing field fails as an
 * assertion naming the selector, never as an error of the test itself.
 */
function present(wrapper, selector) {
  expect(wrapper.find(selector).exists(), selector).toBe(true)
  return wrapper.find(selector)
}

async function choose(wrapper, chosen) {
  state.customer = chosen
  const picker = wrapper.findComponent(CustomerPicker)
  expect(picker.exists(), 'CustomerPicker').toBe(true)
  picker.vm.$emit('update:modelValue', chosen.id)
  picker.vm.$emit('update:customer', chosen)
  await flushPromises()
}

async function addArticle(wrapper, id) {
  await present(wrapper, '[data-testid="article-select"]').setValue(id)
  await present(wrapper, '[data-testid="add-selected-article"]').trigger('click')
  await flushPromises()
}

async function addService(wrapper, id) {
  const tab = wrapper.findAll('.item-type-tabs .tab').find(b => b.text() === 'Leistungen')
  expect(tab?.exists(), '.item-type-tabs .tab Leistungen').toBe(true)
  await tab.trigger('click')
  await present(wrapper, '[data-testid="service-select"]').setValue(id)
  await present(wrapper, '[data-testid="add-selected-service"]').trigger('click')
  await flushPromises()
}

const deadline = wrapper => present(wrapper, '[data-testid="document-deadline"]').element.value

/** The unit prices of the document lines, after asserting how many lines there are. */
function unitPrices(wrapper, count) {
  expect(wrapper.vm.form.items, 'document lines').toHaveLength(count)
  return wrapper.vm.form.items.map(item => Number(item.unitPrice))
}

beforeEach(() => {
  state.owner = {}
  state.customer = {}
  state.lastPrices = []
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-03-01T10:00:00'))
})
afterEach(() => {
  vi.useRealTimers()
  vi.clearAllMocks()
})

describe('DocumentModal — payment term', () => {
  it('fills the due date from the customer payment term', async () => {
    state.owner = { id: 1, paymentTermDays: 30 }
    const wrapper = await open()

    await choose(wrapper, customer({ paymentTermDays: 10 }))

    expect(deadline(wrapper)).toBe('2026-03-11')
    wrapper.unmount()
  })

  it('falls back to the company default when the customer has no term', async () => {
    state.owner = { id: 1, paymentTermDays: 30 }
    const wrapper = await open()

    await choose(wrapper, customer())

    expect(deadline(wrapper)).toBe('2026-03-31')
    wrapper.unmount()
  })

  it('leaves the due date empty without any payment term', async () => {
    const wrapper = await open()

    await choose(wrapper, customer())

    expect(deadline(wrapper)).toBe('')
    wrapper.unmount()
  })

  it('keeps a due date entered before the customer when neither customer nor company has a term', async () => {
    const wrapper = await open()
    await present(wrapper, '[data-testid="document-deadline"]').setValue('2026-04-15')
    await flushPromises()

    await choose(wrapper, customer())

    expect(deadline(wrapper)).toBe('2026-04-15')
    wrapper.unmount()
  })

  it('does not take the payment term as the validity of an offer', async () => {
    state.owner = { id: 1, paymentTermDays: 30 }
    const wrapper = await open(2)

    await choose(wrapper, customer({ paymentTermDays: 10 }))

    expect(deadline(wrapper)).toBe('')
    wrapper.unmount()
  })
})

describe('DocumentModal — customer prices and discount', () => {
  it('takes the customer price of a catalog article instead of the catalog price', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ itemPrices: [{ itemType: 'article', itemId: 1, unitPrice: 150 }] }))

    await addArticle(wrapper, 1)
    await addArticle(wrapper, 2)

    expect(unitPrices(wrapper, 2)).toEqual([150, 33.33])
    wrapper.unmount()
  })

  it('takes the customer price of a service', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ itemPrices: [{ itemType: 'service', itemId: 10, unitPrice: 60 }] }))

    await addService(wrapper, 10)

    expect(unitPrices(wrapper, 1)).toEqual([60])
    wrapper.unmount()
  })

  it('applies the customer discount to an article', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ discountPercent: 10 }))

    await addArticle(wrapper, 1)

    expect(unitPrices(wrapper, 1)).toEqual([162])
    wrapper.unmount()
  })

  it('applies the customer discount to a service', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ discountPercent: 10 }))

    await addService(wrapper, 10)

    expect(unitPrices(wrapper, 1)).toEqual([63])
    wrapper.unmount()
  })

  it('rounds a discounted price to cents', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ discountPercent: 3 }))

    await addArticle(wrapper, 2)

    expect(unitPrices(wrapper, 1)).toEqual([32.33])
    wrapper.unmount()
  })

  it('keeps the catalog price for a customer without prices or discount', async () => {
    const wrapper = await open()
    await choose(wrapper, customer())

    await addArticle(wrapper, 1)
    await addService(wrapper, 10)

    expect(unitPrices(wrapper, 2)).toEqual([180, 70])
    wrapper.unmount()
  })

  it('shows a different earlier price as a hint next to the discounted price', async () => {
    state.lastPrices = [{ itemType: 'article', itemId: 1, unitPrice: 170, documentNumber: 'RE-2026-012', documentDate: '2026-02-03' }]
    const wrapper = await open()
    await choose(wrapper, customer({ discountPercent: 10 }))

    await addArticle(wrapper, 1)

    expect(unitPrices(wrapper, 1)).toEqual([162])
    const hint = present(wrapper, '[data-testid="last-price"]')
    expect(hint.isVisible(), 'the price history is visible').toBe(true)
    expect(hint.text().replace(/\s/g, ' ')).toContain('170,00 € (RE-2026-012, 03.02.2026)')
    expect(present(wrapper, '[data-testid="last-price-use"]').isVisible()).toBe(true)
    wrapper.unmount()
  })
  it('shows a different earlier price as a hint next to the customer price', async () => {
    state.lastPrices = [{ itemType: 'article', itemId: 1, unitPrice: 170, documentNumber: 'RE-2026-012', documentDate: '2026-02-03' }]
    const wrapper = await open()
    await choose(wrapper, customer({ itemPrices: [{ itemType: 'article', itemId: 1, unitPrice: 150 }] }))

    await addArticle(wrapper, 1)

    expect(unitPrices(wrapper, 1)).toEqual([150])
    const hint = present(wrapper, '[data-testid="last-price"]')
    expect(hint.isVisible(), 'the price history is visible').toBe(true)
    expect(hint.text().replace(/\s/g, ' ')).toContain('170,00 € (RE-2026-012, 03.02.2026)')
    wrapper.unmount()
  })

  it('shows the earlier price next to an unchanged catalog price', async () => {
    state.lastPrices = [{ itemType: 'service', itemId: 10, unitPrice: 65, documentNumber: 'RE-2026-012', documentDate: '2026-02-03' }]
    const wrapper = await open()
    await choose(wrapper, customer())

    await addService(wrapper, 10)

    expect(unitPrices(wrapper, 1)).toEqual([70])
    const hint = present(wrapper, '[data-testid="last-price"]')
    expect(hint.isVisible(), 'the price history is visible').toBe(true)
    expect(hint.text().replace(/\s/g, ' ')).toContain('65,00 € (RE-2026-012, 03.02.2026)')
    wrapper.unmount()
  })
})

describe('DocumentModal — preferred template, billing address and Skonto', () => {
  it('takes the preferred template of the customer', async () => {
    const wrapper = await open()

    await choose(wrapper, customer({ preferredTemplateId: 12 }))

    expect(wrapper.vm.form.templateId).toBe(12)
    wrapper.unmount()
  })

  it('keeps the type default when the preferred template belongs to another document type', async () => {
    const wrapper = await open()

    await choose(wrapper, customer({ preferredTemplateId: 13 }))

    expect(wrapper.vm.form.templateId).toBeNull()
    wrapper.unmount()
  })

  it('takes the preferred template for the document type it belongs to', async () => {
    const wrapper = await open(2)

    await choose(wrapper, customer({ preferredTemplateId: 13 }))

    expect(wrapper.vm.form.templateId).toBe(13)
    wrapper.unmount()
  })

  it('keeps the type default of an offer when the preferred template is for invoices', async () => {
    const wrapper = await open(2)

    await choose(wrapper, customer({ preferredTemplateId: 12 }))

    expect(wrapper.vm.form.templateId).toBeNull()
    wrapper.unmount()
  })

  it('keeps the type default for a customer without preferred template', async () => {
    const wrapper = await open()

    await choose(wrapper, customer())

    expect(wrapper.vm.form.templateId).toBeNull()
    wrapper.unmount()
  })

  it('shows the billing address the invoice goes to', async () => {
    const wrapper = await open()

    await choose(wrapper, customer({ billingStreet: 'Rechnungsweg', billingHouseNumber: 9, billingPostalCode: '54321', billingCity: 'Rechnungsstadt' }))

    const address = present(wrapper, '[data-testid="customer-billing-address"]').text()
    expect(address).toContain('Rechnungsweg 9')
    expect(address).toContain('54321 Rechnungsstadt')
    wrapper.unmount()
  })

  it('shows no billing address for a customer without one', async () => {
    const wrapper = await open()

    await choose(wrapper, customer())

    expect(wrapper.find('[data-testid="customer-billing-address"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows the company Skonto for a customer without own Skonto', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    const wrapper = await open()

    await choose(wrapper, customer())

    const info = present(wrapper, '[data-testid="cash-discount-info"]').text()
    expect(info).toMatch(/2(,0{1,2})?\s?%/)
    expect(info).toMatch(/\b10\b/)
    wrapper.unmount()
  })

  it('shows the Skonto of the customer instead of the company default', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    const wrapper = await open()

    await choose(wrapper, customer({ cashDiscountPercent: 3, cashDiscountDays: 14 }))

    const info = present(wrapper, '[data-testid="cash-discount-info"]').text()
    expect(info).toMatch(/3(,0{1,2})?\s?%/)
    expect(info).toMatch(/\b14\b/)
    expect(info).not.toMatch(/\b10\b/)
    wrapper.unmount()
  })

  it('shows no Skonto when neither customer nor company has one', async () => {
    const wrapper = await open()

    await choose(wrapper, customer())

    expect(wrapper.find('[data-testid="cash-discount-info"]').exists()).toBe(false)
    wrapper.unmount()
  })
})
