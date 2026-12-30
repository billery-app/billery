import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import de from '../../locales/de.json'
import en from '../../locales/en.json'

vi.mock('../../services/api/customerService.js', () => ({
  default: {
    createCustomer: vi.fn(form => Promise.resolve({ data: { id: 7, ...form } })),
    updateCustomer: vi.fn((id, form) => Promise.resolve({ data: { id, ...form } }))
  }
}))
vi.mock('../../services/api/articleService.js', () => ({
  default: {
    getArticles: vi.fn(() => Promise.resolve({ data: [{ id: 1, name: 'Heizkörper', salesPrice: 180, unit: 'Stk' }] })),
    getServices: vi.fn(() => Promise.resolve({ data: [{ id: 10, name: 'Wartung', hourlyRate: 70, unit: 'Std' }] }))
  }
}))
vi.mock('../../services/api/templateService.js', () => ({
  default: {
    getTemplates: vi.fn(() => Promise.resolve({ data: [{ id: 12, name: 'Stammkunde', documentTypeId: 1 }, { id: 13, name: 'Angebot Stammkunde', documentTypeId: 2 }] })),
    getTemplatesByDocumentType: vi.fn(type => Promise.resolve({ data: [{ id: 12, name: 'Stammkunde', documentTypeId: 1 }, { id: 13, name: 'Angebot Stammkunde', documentTypeId: 2 }].filter(t => t.documentTypeId === Number(type)) }))
  }
}))

import customerAPI from '../../services/api/customerService.js'
import CustomerCreateModal from './CustomerCreateModal.vue'

/**
 * The customer presets of #142 in the customer form: payment term, Skonto, a different billing
 * address, the preferred template, and either customer prices per catalog item or a
 * customer-wide discount. The two pricing modes exclude each other while typing, in both
 * directions; the server refuses the combination as well (`customer.pricingModeConflict`).
 */
async function openForm(customer = null) {
  const wrapper = mount(CustomerCreateModal, { props: { visible: false, customer } })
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

/** The customer price rows, after asserting how many there are. */
function priceRows(wrapper, count) {
  const rows = wrapper.findAll('[data-testid="customer-price-row"]')
  expect(rows, '[data-testid="customer-price-row"]').toHaveLength(count)
  return rows
}

async function save(wrapper) {
  await present(wrapper, 'form').trigger('submit')
  await flushPromises()
}

/** The body of the one create call, after asserting that the form sent it. */
function created() {
  expect(customerAPI.createCustomer, 'createCustomer').toHaveBeenCalledTimes(1)
  return customerAPI.createCustomer.mock.calls[0][0]
}

/** Id and body of the one update call, after asserting that the form sent it. */
function updated() {
  expect(customerAPI.updateCustomer, 'updateCustomer').toHaveBeenCalledTimes(1)
  return customerAPI.updateCustomer.mock.calls[0]
}

const existing = {
  id: 7,
  customerType: 'PERSON',
  firstName: 'Max',
  lastName: 'Zimmer',
  paymentTermDays: 21,
  cashDiscountPercent: 2.5,
  cashDiscountDays: 10,
  discountPercent: null,
  billingStreet: 'Rechnungsweg',
  billingHouseNumber: 9,
  billingPostalCode: '54321',
  billingCity: 'Rechnungsstadt',
  preferredTemplateId: 12,
  itemPrices: [{ itemType: 'article', itemId: 1, unitPrice: 150 }]
}

beforeEach(() => vi.clearAllMocks())

describe('CustomerCreateModal — presets', () => {
  it('sends the payment term, Skonto, billing address and preferred template of a new customer', async () => {
    const wrapper = await openForm()
    await present(wrapper, '#customer-firstName').setValue('Max')
    await present(wrapper, '#customer-lastName').setValue('Zimmer')
    await present(wrapper, '#customer-paymentTermDays').setValue('21')
    // Skonto has three choices (company default / own / none); percent and days belong to "own"
    await present(wrapper, '#customer-cashDiscountMode-own').setValue(true)
    await present(wrapper, '#customer-cashDiscountPercent').setValue('2.5')
    await present(wrapper, '#customer-cashDiscountDays').setValue('10')
    await present(wrapper, '#customer-billingStreet').setValue('Rechnungsweg')
    await present(wrapper, '#customer-billingHouseNumber').setValue('9')
    await present(wrapper, '#customer-billingPostalCode').setValue('54321')
    await present(wrapper, '#customer-billingCity').setValue('Rechnungsstadt')
    await present(wrapper, '#customer-preferredTemplateId').setValue(12)

    await save(wrapper)

    const sent = created()
    expect(Number(sent.paymentTermDays)).toBe(21)
    expect(Number(sent.cashDiscountPercent)).toBe(2.5)
    expect(Number(sent.cashDiscountDays)).toBe(10)
    expect(sent.billingStreet).toBe('Rechnungsweg')
    expect(Number(sent.billingHouseNumber)).toBe(9)
    expect(sent.billingPostalCode).toBe('54321')
    expect(sent.billingCity).toBe('Rechnungsstadt')
    expect(Number(sent.preferredTemplateId)).toBe(12)
  })

  it('offers the templates of every document type as preferred template', async () => {
    const wrapper = await openForm()

    const options = present(wrapper, '#customer-preferredTemplateId').findAll('option').map(o => o.element.value)

    expect(options).toContain('12')
    expect(options).toContain('13')
  })

  it('sends presets left empty as null, so the company defaults apply', async () => {
    const wrapper = await openForm()
    await present(wrapper, '#customer-firstName').setValue('Max')
    await present(wrapper, '#customer-lastName').setValue('Zimmer')
    await present(wrapper, '#customer-paymentTermDays').setValue('')
    await present(wrapper, '#customer-cashDiscountMode-company').setValue(true)

    await save(wrapper)

    const sent = created()
    for (const field of ['paymentTermDays', 'cashDiscountPercent', 'cashDiscountDays', 'discountPercent', 'preferredTemplateId']) {
      expect(sent[field] ?? null, field).toBeNull()
    }
    expect(sent.itemPrices ?? []).toEqual([])
  })

  it('shows the presets of an existing customer and sends them back unchanged', async () => {
    const wrapper = await openForm(existing)

    expect(present(wrapper, '#customer-paymentTermDays').element.value).toBe('21')
    expect(present(wrapper, '#customer-cashDiscountMode-own').element.checked).toBe(true)
    expect(present(wrapper, '#customer-cashDiscountPercent').element.value).toBe('2.5')
    expect(present(wrapper, '#customer-cashDiscountDays').element.value).toBe('10')
    expect(present(wrapper, '#customer-billingStreet').element.value).toBe('Rechnungsweg')
    expect(present(wrapper, '#customer-preferredTemplateId').element.value).toBe('12')
    priceRows(wrapper, 1)

    await save(wrapper)

    const [id, sent] = updated()
    expect(id).toBe(7)
    expect(Number(sent.paymentTermDays)).toBe(21)
    expect(Number(sent.cashDiscountPercent)).toBe(2.5)
    expect(Number(sent.cashDiscountDays)).toBe(10)
    expect(sent.itemPrices).toEqual([{ itemType: 'article', itemId: 1, unitPrice: 150 }])
  })

  it('adds a customer price for a catalog item', async () => {
    const wrapper = await openForm()
    await present(wrapper, '#customer-firstName').setValue('Max')
    await present(wrapper, '#customer-lastName').setValue('Zimmer')

    await present(wrapper, '[data-testid="customer-price-add"]').trigger('click')
    const row = priceRows(wrapper, 1).at(0)
    await present(row, '[data-testid="customer-price-item"]').setValue('service:10')
    await present(row, '[data-testid="customer-price-input"]').setValue('60')
    await save(wrapper)

    const sent = created()
    expect(sent.itemPrices).toHaveLength(1)
    expect(sent.itemPrices[0]).toMatchObject({ itemType: 'service', itemId: 10 })
    expect(Number(sent.itemPrices[0].unitPrice)).toBe(60)
    expect(sent.discountPercent ?? null).toBeNull()
  })
})

describe('CustomerCreateModal — prices or discount, never both', () => {
  it('blocks customer prices while a discount is entered', async () => {
    const wrapper = await openForm()

    await present(wrapper, '#customer-discountPercent').setValue('10')

    expect(present(wrapper, '[data-testid="customer-price-add"]').attributes('disabled')).toBeDefined()
    priceRows(wrapper, 0)
  })

  it('allows customer prices again once the discount is cleared', async () => {
    const wrapper = await openForm()
    await present(wrapper, '#customer-discountPercent').setValue('10')

    await present(wrapper, '#customer-discountPercent').setValue('')

    expect(present(wrapper, '[data-testid="customer-price-add"]').attributes('disabled')).toBeUndefined()
  })

  it('blocks the discount while the customer has prices, until the last one is removed', async () => {
    const wrapper = await openForm(existing)

    expect(present(wrapper, '#customer-discountPercent').attributes('disabled')).toBeDefined()

    await present(wrapper, '[data-testid="customer-price-remove"]').trigger('click')

    priceRows(wrapper, 0)
    expect(present(wrapper, '#customer-discountPercent').attributes('disabled')).toBeUndefined()
  })

  it('sends a customer-wide discount without prices', async () => {
    const wrapper = await openForm({ ...existing, itemPrices: [] })

    await present(wrapper, '#customer-discountPercent').setValue('10')
    await save(wrapper)

    const sent = updated()[1]
    expect(Number(sent.discountPercent)).toBe(10)
    expect(sent.itemPrices ?? []).toEqual([])
  })

  it('names the server refusal of both modes in both languages', () => {
    expect(de.errors.customer.pricingModeConflict).toEqual(expect.any(String))
    expect(en.errors.customer.pricingModeConflict).toEqual(expect.any(String))
  })
})
