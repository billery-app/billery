import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import DocumentModal from './DocumentModal.vue'
import DocumentLayoutSection from './DocumentLayoutSection.vue'
import InvoiceItemPicker from './InvoiceItemPicker.vue'
import CustomerPicker from '../masterdata/CustomerPicker.vue'
import { SNIPPET_TEXT } from '../../utils/documents/snippetText.ts'

/**
 * Customer presets (#142) wherever the editor takes a catalog price: main lines, sub-items of the
 * picker, accepted suggestions and package lines all go through one price rule (customer price,
 * else customer discount, else catalog price; a package's own price keeps priority). Snippet texts
 * and the live preview of a draft use the Skonto the editor shows (customer, company default, or
 * none).
 */
const state = vi.hoisted(() => ({
  owner: /** @type {Record<string, unknown>} */ ({}),
  customer: /** @type {Record<string, unknown>} */ ({}),
  packages: /** @type {unknown[]} */ ([])
}))

vi.mock('../../services/api/invoiceService.js', () => ({
  default: {
    getInvoice: vi.fn(() => Promise.resolve({ data: {} })),
    getNextInvoiceNumber: vi.fn(() => Promise.resolve({ data: 'AN-2026-001' })),
    createInvoice: vi.fn(() => Promise.resolve({ data: { id: 99 } })),
    updateInvoice: vi.fn(() => Promise.resolve({ data: { id: 7 } })),
    reviseDocument: vi.fn(() => Promise.resolve({ data: { id: 8 } })),
    getGiroCode: vi.fn(() => Promise.resolve({ data: { image: null } }))
  }
}))
vi.mock('../../services/api/templateService.js', () => ({
  default: {
    getTemplates: vi.fn(() => Promise.resolve({ data: [] })),
    getTemplatesByDocumentType: vi.fn(() => Promise.resolve({ data: [] })),
    getDefaultTemplate: vi.fn(() => Promise.resolve({ data: { id: 5, name: 'Default', blocks: '[]' } })),
    cloneForDocument: vi.fn(() => Promise.resolve({ data: { id: 99, name: 'clone' } })),
    getTemplate: vi.fn(() => Promise.resolve({ data: {} })),
    updateTemplate: vi.fn(() => Promise.resolve({ data: {} }))
  }
}))
vi.mock('../../services/api/customerService.js', () => ({
  default: {
    getCustomer: vi.fn(() => Promise.resolve({ data: state.customer })),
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
vi.mock('../../services/api/packageService.ts', () => ({
  default: { list: vi.fn(() => Promise.resolve({ items: state.packages, hasNext: false })) }
}))

const articles = [
  { id: 1, name: 'Heizkörper', description: '600x1000', salesPrice: 180, unit: 'Stk', taxRate: 19 }
]
const services = [
  { id: 10, name: 'Wartung', description: 'Inspektion', hourlyRate: 70, unit: 'Std', taxRate: 19, articleId: null },
  { id: 11, name: 'Heizkörper-Montage', description: 'Inkl. Entlüften', hourlyRate: 85, unit: 'Std', taxRate: 19, articleId: 1 }
]

function customer(presets = {}) {
  return { id: 7, customerType: 'PERSON', firstName: 'Max', lastName: 'Zimmer', itemPrices: [], ...presets }
}

async function open(props = {}) {
  const wrapper = mount(DocumentModal, {
    props: { visible: false, articles, services, invoice: null, documentType: 1, ...props },
    global: { stubs: { TemplateEditor: true } }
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

/** The text of a snippet as the editor inserts it (the resolver DocumentModal provides). */
function snippet(wrapper, text) {
  const resolve = wrapper.vm.$.provides[SNIPPET_TEXT]
  expect(typeof resolve, 'the snippet resolver').toBe('function')
  return resolve(text)
}

beforeEach(() => {
  state.owner = {}
  state.customer = {}
  state.packages = []
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-03-01T10:00:00'))
})
afterEach(() => {
  vi.useRealTimers()
  vi.clearAllMocks()
})

describe('DocumentModal — one price rule for every catalog line', () => {
  it('prices a sub-item from the picker with the customer price', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ itemPrices: [{ itemType: 'service', itemId: 10, unitPrice: 60 }] }))
    await addArticle(wrapper, 1)

    const add = wrapper.findAll('.row-actions button').find(b => b.text().includes('Unterposition'))
    expect(add?.exists(), '+ Unterposition').toBe(true)
    await add.trigger('click')
    const picker = wrapper.findComponent(InvoiceItemPicker)
    const tab = picker.findAll('.child-picker-tabs .tab').find(b => b.text() === 'Leistungen')
    expect(tab?.exists(), 'Leistungen').toBe(true)
    await tab.trigger('click')
    await present(picker, '.child-selector select').setValue(10)
    await present(picker, '.child-selector .btn-primary').trigger('click')
    await flushPromises()

    expect(wrapper.vm.form.items[0].children).toHaveLength(1)
    expect(Number(wrapper.vm.form.items[0].children[0].unitPrice)).toBe(60)
    wrapper.unmount()
  })

  it('prices a suggestion accepted as a sub-item with the customer discount', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ discountPercent: 10 }))
    await addArticle(wrapper, 1)
    expect(Number(wrapper.vm.form.items[0].unitPrice)).toBe(162)

    await present(wrapper, '[data-testid="suggestion-add-sub"]').trigger('click')

    expect(wrapper.vm.form.items[0].children).toHaveLength(1)
    expect(Number(wrapper.vm.form.items[0].children[0].unitPrice)).toBe(76.5)
    wrapper.unmount()
  })

  it('prices a suggestion accepted as a line with the customer price', async () => {
    const wrapper = await open()
    await choose(wrapper, customer({ itemPrices: [{ itemType: 'service', itemId: 11, unitPrice: 80 }] }))
    await addArticle(wrapper, 1)

    await present(wrapper, '[data-testid="suggestion-add"]').trigger('click')

    expect(wrapper.vm.form.items).toHaveLength(2)
    expect(wrapper.vm.form.items[1]).toMatchObject({ itemType: 'service', itemId: 11 })
    expect(Number(wrapper.vm.form.items[1].unitPrice)).toBe(80)
    wrapper.unmount()
  })

  it('prices package lines for the customer, but a package price of its own wins', async () => {
    state.packages = [{
      id: 4,
      name: 'Heizung tauschen',
      lines: [
        { itemType: 'service', itemId: 10, quantity: 2, itemName: 'Wartung', unit: 'Std', catalogPrice: 70, unitPrice: null, taxRate: 19, children: [] },
        { itemType: 'article', itemId: 1, quantity: 1, itemName: 'Heizkörper', unit: 'Stk', catalogPrice: 180, unitPrice: 175, taxRate: 19, children: [] }
      ]
    }]
    const wrapper = await open()
    await choose(wrapper, customer({ itemPrices: [
      { itemType: 'service', itemId: 10, unitPrice: 60 },
      { itemType: 'article', itemId: 1, unitPrice: 150 }
    ] }))

    await present(wrapper, '[data-testid="package-open"]').trigger('click')
    await flushPromises()
    await present(wrapper, '[data-testid="package-take"]').trigger('click')
    await flushPromises()

    expect(wrapper.vm.form.items.map(item => Number(item.unitPrice))).toEqual([60, 175])
    wrapper.unmount()
  })
})

describe('DocumentModal — snippets and live preview use the Skonto the editor shows', () => {
  it('resolves the Skonto variables of a snippet from the company default', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    const wrapper = await open()
    await choose(wrapper, customer())

    expect(snippet(wrapper, '{{skonto_prozent}}|{{skonto_tage}}|{{skonto_frist}}')).toMatch(/^2(,0{1,2})?\|10\|11\.03\.2026$/)
    wrapper.unmount()
  })

  it('resolves no Skonto in a snippet for a customer with "none"', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    const wrapper = await open()
    await choose(wrapper, customer({ cashDiscountPercent: 3, cashDiscountDays: 14 }))
    expect(snippet(wrapper, '{{skonto_tage}}')).toBe('14')

    await choose(wrapper, customer({ cashDiscountPercent: 0, cashDiscountDays: null }))

    expect(snippet(wrapper, '{{skonto_prozent}}|{{skonto_tage}}|{{skonto_frist}}')).toBe('||')
    wrapper.unmount()
  })

  it('resolves the Skonto notice of a snippet as a sentence from the company default', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    const wrapper = await open()
    await choose(wrapper, customer())

    expect(snippet(wrapper, '{{skonto_hinweis}}')).toBe('Bei Zahlung bis 11.03.2026 gewähren wir 2 % Skonto.')
    wrapper.unmount()
  })

  it('resolves an empty Skonto notice in a snippet for a customer with "none"', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    const wrapper = await open()
    await choose(wrapper, customer({ cashDiscountPercent: 3, cashDiscountDays: 14 }))
    expect(snippet(wrapper, '{{skonto_hinweis}}')).toBe('Bei Zahlung bis 15.03.2026 gewähren wir 3 % Skonto.')

    await choose(wrapper, customer({ cashDiscountPercent: 0, cashDiscountDays: null }))

    expect(snippet(wrapper, '[{{skonto_hinweis}}]')).toBe('[]')
    wrapper.unmount()
  })

  it('previews a stored draft with the effective Skonto of customer and company', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    state.customer = customer()
    const draft = { id: 7, customerId: 7, documentTypeId: 1, documentStatusId: 1, invoiceDate: '2026-03-01', templateId: null, items: [] }
    const wrapper = await open({ invoice: draft })
    const layout = wrapper.findComponent(DocumentLayoutSection)
    expect(layout.exists(), 'DocumentLayoutSection').toBe(true)

    await layout.vm.openCustomize()
    await flushPromises()

    // the editor data is internal state of the section, not part of its exposed API
    const variables = layout.vm.$.setupState.editingLiveData?.variables ?? {}
    expect(String(variables.skonto_prozent ?? '')).toMatch(/^2(,0{1,2})?$/)
    expect(String(variables.skonto_tage ?? '')).toBe('10')
    expect(variables.skonto_frist).toBe('11.03.2026')
    wrapper.unmount()
  })

  it('previews a stored draft without Skonto for a customer with "none"', async () => {
    state.owner = { id: 1, cashDiscountPercent: 2, cashDiscountDays: 10 }
    state.customer = customer({ cashDiscountPercent: 0, cashDiscountDays: null })
    const draft = { id: 7, customerId: 7, documentTypeId: 1, documentStatusId: 1, invoiceDate: '2026-03-01', templateId: null, items: [] }
    const wrapper = await open({ invoice: draft })
    const layout = wrapper.findComponent(DocumentLayoutSection)
    expect(layout.exists(), 'DocumentLayoutSection').toBe(true)

    await layout.vm.openCustomize()
    await flushPromises()

    // the editor data is internal state of the section, not part of its exposed API
    const variables = layout.vm.$.setupState.editingLiveData?.variables ?? {}
    expect(variables, 'the preview knows the Skonto variables').toHaveProperty('skonto_prozent')
    expect(variables.skonto_prozent).toBe('')
    expect(variables.skonto_tage).toBe('')
    wrapper.unmount()
  })
})
