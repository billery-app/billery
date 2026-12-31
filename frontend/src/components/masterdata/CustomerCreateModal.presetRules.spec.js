import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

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
    getTemplates: vi.fn(() => Promise.resolve({ data: [{ id: 12, name: 'Stammkunde', documentTypeId: 1 }] })),
    getTemplatesByDocumentType: vi.fn(() => Promise.resolve({ data: [{ id: 12, name: 'Stammkunde', documentTypeId: 1 }] }))
  }
}))
vi.mock('../../composables/useToast.ts', async importOriginal => ({
  ...(await importOriginal()),
  showToast: vi.fn()
}))

import customerAPI from '../../services/api/customerService.js'
import { showToast } from '../../composables/useToast.ts'
import CustomerCreateModal from './CustomerCreateModal.vue'

/**
 * Rules of the customer presets (#142) in the customer form: the three Skonto choices (company
 * default / own / none, sent as percent and days null / both > 0 / percent 0 and days null), a
 * billing address that needs postal code and city once one of its fields is filled, and customer
 * price rows that are incomplete block saving with a visible message instead of being dropped.
 */
async function openForm(customer = null) {
  const wrapper = mount(CustomerCreateModal, { props: { visible: false, customer } })
  await wrapper.setProps({ visible: true })
  await flushPromises()
  return wrapper
}

/** The element behind a selector, after asserting that it is there. */
function present(wrapper, selector) {
  expect(wrapper.find(selector).exists(), selector).toBe(true)
  return wrapper.find(selector)
}

async function named(wrapper) {
  await present(wrapper, '#customer-firstName').setValue('Max')
  await present(wrapper, '#customer-lastName').setValue('Zimmer')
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

/** Saving was refused and the user was told so: a toast or an alert in the form. */
function refusedVisibly(wrapper) {
  expect(customerAPI.createCustomer, 'nothing is sent').not.toHaveBeenCalled()
  const toast = showToast.mock.calls.length > 0
  const alert = wrapper.find('[role="alert"]').exists()
  expect(toast || alert, 'a visible message').toBe(true)
}

const base = { id: 7, customerType: 'PERSON', firstName: 'Max', lastName: 'Zimmer', itemPrices: [] }

beforeEach(() => vi.clearAllMocks())

describe('CustomerCreateModal — Skonto: company default, own or none', () => {
  it('starts a new customer on the company default and sends percent and days as null', async () => {
    const wrapper = await openForm()
    await named(wrapper)

    expect(present(wrapper, '#customer-cashDiscountMode-company').element.checked).toBe(true)
    await save(wrapper)

    const sent = created()
    expect(sent.cashDiscountPercent ?? null).toBeNull()
    expect(sent.cashDiscountDays ?? null).toBeNull()
  })

  it('sends "none" as 0 percent without days', async () => {
    const wrapper = await openForm()
    await named(wrapper)

    await present(wrapper, '#customer-cashDiscountMode-none').setValue(true)
    await save(wrapper)

    const sent = created()
    expect(sent.cashDiscountPercent).toBe(0)
    expect(sent.cashDiscountDays).toBeNull()
  })

  it('drops own values when the choice switches from a filled "own" to "none"', async () => {
    const wrapper = await openForm()
    await named(wrapper)
    await present(wrapper, '#customer-cashDiscountMode-own').setValue(true)
    await present(wrapper, '#customer-cashDiscountPercent').setValue('3')
    await present(wrapper, '#customer-cashDiscountDays').setValue('14')

    await present(wrapper, '#customer-cashDiscountMode-none').setValue(true)
    await save(wrapper)

    const sent = created()
    expect(sent.cashDiscountPercent).toBe(0)
    expect(sent.cashDiscountDays).toBeNull()
  })

  it('drops own values when the choice goes back to the company default', async () => {
    const wrapper = await openForm()
    await named(wrapper)
    await present(wrapper, '#customer-cashDiscountMode-own').setValue(true)
    await present(wrapper, '#customer-cashDiscountPercent').setValue('3')
    await present(wrapper, '#customer-cashDiscountDays').setValue('14')

    await present(wrapper, '#customer-cashDiscountMode-company').setValue(true)
    await save(wrapper)

    const sent = created()
    expect(sent.cashDiscountPercent ?? null).toBeNull()
    expect(sent.cashDiscountDays ?? null).toBeNull()
  })

  it('shows the stored choice of an existing customer', async () => {
    const none = await openForm({ ...base, cashDiscountPercent: 0, cashDiscountDays: null })
    expect(present(none, '#customer-cashDiscountMode-none').element.checked).toBe(true)

    const company = await openForm({ ...base, cashDiscountPercent: null, cashDiscountDays: null })
    expect(present(company, '#customer-cashDiscountMode-company').element.checked).toBe(true)

    const own = await openForm({ ...base, cashDiscountPercent: 2, cashDiscountDays: 10 })
    expect(present(own, '#customer-cashDiscountMode-own').element.checked).toBe(true)
  })
})

describe('CustomerCreateModal — wording of the Skonto choice', () => {
  it('labels the own Skonto "Eigenes Skonto" in German', async () => {
    const wrapper = await openForm()
    present(wrapper, '#customer-cashDiscountMode-own')

    const label = present(wrapper, 'label[for="customer-cashDiscountMode-own"]')

    expect(label.text()).toBe('Eigenes Skonto')
    wrapper.unmount()
  })
})

describe('CustomerCreateModal — billing address', () => {
  it('requires postal code and city once a billing field is filled', async () => {
    const wrapper = await openForm()
    await named(wrapper)

    await present(wrapper, '#customer-billingStreet').setValue('Rechnungsweg')

    expect(present(wrapper, '#customer-billingPostalCode').attributes('required')).toBeDefined()
    expect(present(wrapper, '#customer-billingCity').attributes('required')).toBeDefined()
    await save(wrapper)
    refusedVisibly(wrapper)
  })

  it('requires nothing while the billing address is empty', async () => {
    const wrapper = await openForm()
    await named(wrapper)

    expect(present(wrapper, '#customer-billingPostalCode').attributes('required')).toBeUndefined()
    await save(wrapper)

    created()
  })
})

describe('CustomerCreateModal — incomplete customer prices', () => {
  it('blocks saving a price row without price, with a visible message', async () => {
    const wrapper = await openForm()
    await named(wrapper)

    await present(wrapper, '[data-testid="customer-price-add"]').trigger('click')
    const rows = wrapper.findAll('[data-testid="customer-price-row"]')
    expect(rows).toHaveLength(1)
    await present(rows[0], '[data-testid="customer-price-item"]').setValue('service:10')
    await save(wrapper)

    refusedVisibly(wrapper)
  })

  it('blocks saving a price row without catalog item, with a visible message', async () => {
    const wrapper = await openForm()
    await named(wrapper)

    await present(wrapper, '[data-testid="customer-price-add"]').trigger('click')
    const rows = wrapper.findAll('[data-testid="customer-price-row"]')
    expect(rows).toHaveLength(1)
    await present(rows[0], '[data-testid="customer-price-input"]').setValue('60')
    await save(wrapper)

    refusedVisibly(wrapper)
  })

  it('blocks saving an entirely empty price row, with a visible message', async () => {
    const wrapper = await openForm()
    await named(wrapper)

    await present(wrapper, '[data-testid="customer-price-add"]').trigger('click')
    expect(wrapper.findAll('[data-testid="customer-price-row"]')).toHaveLength(1)
    await save(wrapper)

    refusedVisibly(wrapper)
  })
})
