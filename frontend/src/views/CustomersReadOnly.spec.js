import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../services/platform/session.js'
import customerAPI from '../services/api/customerService.js'
import unbilledAPI from '../services/api/unbilledService.ts'
import CustomersView from './CustomersView.vue'
import CustomerDetailView from './CustomerDetailView.vue'
import UnbilledWorkPanel from '../components/masterdata/UnbilledWorkPanel.vue'

vi.mock('../services/api/customerService.js', () => ({
  default: {
    getCustomerPage: vi.fn(), getCustomer: vi.fn(), getSummary: vi.fn(), getDocuments: vi.fn(),
    deleteCustomer: vi.fn(), createCustomer: vi.fn(), updateCustomer: vi.fn()
  }
}))
vi.mock('../services/api/unbilledService.ts', () => ({
  default: { list: vi.fn(), create: vi.fn(), update: vi.fn(), remove: vi.fn(), startTimer: vi.fn(), stopTimer: vi.fn() }
}))
vi.mock('../services/api/articleService.js', () => ({
  default: {
    getArticles: vi.fn(() => Promise.resolve({ data: [] })),
    getServices: vi.fn(() => Promise.resolve({ data: [{ id: 7, name: 'Arbeitsstunde', hourlyRate: 65, unit: 'Std', taxRate: 19 }] }))
  }
}))

/** ACTIVE first (the positive control), then every role in a closed or suspended company. */
const CASES = [
  ['ACTIVE', 'OWNER', true],
  ...['CLOSED', 'SUSPENDED'].flatMap(status => ['OWNER', 'ACCOUNTANT', 'READER'].map(role => [status, role, false]))
]

function enter(status, role) {
  session.mode = 'saas'
  session.status = 'ready'
  session.activeTenantId = 1
  session.memberships = [{ tenantId: 1, tenantName: 'Firma', role, status }]
}

/** Usable: present, visible, not disabled itself and not inside a disabled fieldset. */
function usable(wrapper, selector) {
  const found = wrapper.find(selector)
  if (!found.exists() || !found.isVisible()) return false
  const element = found.element
  return !element.matches(':disabled') && !element.closest('fieldset[disabled]')
}

const CUSTOMER = {
  id: 5, firstName: 'Anna', lastName: 'Müller', street: 'Weg', houseNumber: 3, postalCode: '12345', city: 'Stadt',
  phone: '', email: 'anna@example.de', taxId: '', buyerReference: '', note: ''
}

beforeEach(() => {
  vi.clearAllMocks()
  customerAPI.getCustomerPage.mockResolvedValue({ data: { items: [CUSTOMER], page: 0, size: 50, total: 1 } })
  customerAPI.getCustomer.mockResolvedValue({ data: CUSTOMER })
  customerAPI.getSummary.mockResolvedValue({ data: { received: 0, open: 0, invoices: 0, offers: 0, calculations: 0 } })
  customerAPI.getDocuments.mockResolvedValue({ data: { items: [], page: 0, size: 20, total: 0 } })
  unbilledAPI.list.mockImplementation((customerId, state) => Promise.resolve(state === 'running'
    ? { items: [{ id: 9, itemName: 'Arbeitsstunde', timerStartedAt: '2026-12-16T09:00:00' }], page: 0, size: 50, total: 1 }
    : { items: [{ id: 4, itemName: 'Silikon', quantity: 3, unit: 'Kartusche', unitPrice: 8.9, workDate: '2026-12-10' }], page: 0, size: 20, total: 1 }))
})

afterEach(() => {
  session.mode = 'selfhost'
  session.status = 'loading'
  session.activeTenantId = null
  session.memberships = []
  document.body.innerHTML = ''
})

async function checkCustomers(writable, label) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/customers', component: CustomersView }, { path: '/customers/:id', component: CustomersView }] })
  await router.push('/customers')
  await router.isReady()
  const wrapper = mount(CustomersView, { attachTo: document.body, global: { plugins: [router] } })
  await flushPromises()
  expect(usable(wrapper, '[data-tour="customer-new"]'), `${label}: new customer`).toBe(writable)
  expect(wrapper.find('tbody tr').exists(), label).toBe(true)
  // reading a customer stays possible: the row opens the form with its values
  await wrapper.find('tbody tr').trigger('click')
  await flushPromises()
  expect(wrapper.find('.modal-panel').exists(), `${label}: form opens`).toBe(true)
  expect(wrapper.find('.modal-panel').isVisible(), label).toBe(true)
  expect(wrapper.find('#customer-lastName').exists(), label).toBe(true)
  expect(wrapper.find('#customer-lastName').element.value, label).toBe('Müller')
  for (const field of ['#customer-firstName', '#customer-lastName', '#customer-street', '#customer-email', '#customer-note']) {
    expect(usable(wrapper, field), `${label}: ${field}`).toBe(writable)
  }
  expect(usable(wrapper, '[data-testid="customer-type-COMPANY"]'), `${label}: customer type`).toBe(writable)
  expect(usable(wrapper, '[data-tour="customer-form-save"]'), `${label}: save`).toBe(writable)
  expect(usable(wrapper, '.form-actions .btn-danger'), `${label}: delete`).toBe(writable)
  wrapper.unmount()
}

async function checkDetail(writable, label) {
  const wrapper = mount(CustomerDetailView, {
    attachTo: document.body,
    global: {
      mocks: { $router: { push: vi.fn() }, $route: { params: { id: '5' } } },
      stubs: { CustomerCreateModal: true, DocumentViewModal: true, ConvertModal: true, UnbilledWorkPanel: true }
    }
  })
  await flushPromises()
  expect(wrapper.find('.info-card').exists(), label).toBe(true)
  expect(wrapper.find('.info-card').text(), label).toContain('Anna Müller')
  const actions = wrapper.findAll('.actions button')
  for (const text of ['Bearbeiten', 'Neue Rechnung', 'Neues Angebot', 'Neuer Kostenvoranschlag']) {
    const button = actions.find(b => b.text().includes(text))
    const isUsable = Boolean(button) && button.isVisible() && !button.element.matches(':disabled') && !button.element.closest('fieldset[disabled]')
    expect(isUsable, `${label}: ${text}`).toBe(writable)
  }
  wrapper.unmount()
}

async function checkUnbilled(writable, label) {
  const wrapper = mount(UnbilledWorkPanel, { attachTo: document.body, props: { customerId: 5 } })
  await flushPromises()
  expect(wrapper.find('[data-testid="unbilled-row"]').exists(), `${label}: open work is listed`).toBe(true)
  expect(wrapper.find('[data-testid="timer-running"]').exists(), `${label}: running timer is listed`).toBe(true)
  expect(usable(wrapper, '[data-testid="unbilled-add"]'), `${label}: add`).toBe(writable)
  expect(usable(wrapper, '[data-testid="timer-service"]'), `${label}: timer service`).toBe(writable)
  expect(usable(wrapper, '[data-testid="timer-name"]'), `${label}: timer name`).toBe(writable)
  expect(usable(wrapper, '[data-testid="timer-stop"]'), `${label}: timer stop`).toBe(writable)
  expect(usable(wrapper, '[data-testid="unbilled-delete"]'), `${label}: delete`).toBe(writable)
  expect(usable(wrapper, '.row-actions .btn-secondary'), `${label}: edit`).toBe(writable)
  if (writable) {
    // a catalog service with an empty free name, then a free name without service
    await wrapper.find('[data-testid="timer-service"]').setValue(7)
    expect(usable(wrapper, '[data-testid="timer-start"]'), `${label}: start with service`).toBe(true)
    await wrapper.findAll('[data-testid="timer-service"] option')[0].setSelected()
    expect(wrapper.find('[data-testid="timer-name"]').exists(), label).toBe(true)
    await wrapper.find('[data-testid="timer-name"]').setValue('Beratung')
    expect(usable(wrapper, '[data-testid="timer-start"]'), `${label}: start with free name`).toBe(true)
  } else {
    const service = wrapper.find('[data-testid="timer-service"]')
    if (service.exists()) await service.setValue(7)
    expect(usable(wrapper, '[data-testid="timer-start"]'), `${label}: start with service`).toBe(false)
    if (service.exists()) await service.findAll('option')[0].setSelected()
    const name = wrapper.find('[data-testid="timer-name"]')
    if (name.exists()) await name.setValue('Beratung')
    expect(usable(wrapper, '[data-testid="timer-service"]'), `${label}: timer service`).toBe(false)
    expect(usable(wrapper, '[data-testid="timer-name"]'), `${label}: timer name`).toBe(false)
    expect(usable(wrapper, '[data-testid="timer-start"]'), `${label}: start with free name`).toBe(false)
  }
  wrapper.unmount()
}

describe('customers in a closed or suspended company (#174)', () => {
  it('offers no write action in the list, the form, the customer card or its unbilled work', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      const label = `${status} ${role}`
      await checkCustomers(writable, label)
      await checkDetail(writable, label)
      await checkUnbilled(writable, label)
    }
  })
})
