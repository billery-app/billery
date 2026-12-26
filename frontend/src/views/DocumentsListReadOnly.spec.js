import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../services/platform/session.js'
import invoiceAPI from '../services/api/invoiceService.js'
import InvoicesView from './InvoicesView.vue'
import DashboardView from './DashboardView.vue'
import QuickPayButton from '../components/documents/QuickPayButton.vue'

vi.mock('../services/api/invoiceService.js', () => ({
  default: { getInvoicePage: vi.fn(), getInvoice: vi.fn(), getStatistics: vi.fn(), recordFullPayment: vi.fn(), reversePayment: vi.fn() }
}))
vi.mock('../services/api/customerService.js', () => ({ default: {} }))
vi.mock('../services/api/articleService.js', () => ({
  default: { getArticles: vi.fn(() => Promise.resolve({ data: [] })), getServices: vi.fn(() => Promise.resolve({ data: [] })) }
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
function usableElement(found) {
  if (!found.exists() || !found.isVisible()) return false
  return !found.element.matches(':disabled') && !found.element.closest('fieldset[disabled]')
}
const usable = (wrapper, selector) => usableElement(wrapper.find(selector))

/** An issued, unpaid and overdue invoice: the same document in every case. */
const OPEN = {
  id: 7, invoiceNumber: 'RE-2026-007', customerName: 'Max Kunde', invoiceDate: '2026-01-01', dueDate: '2026-01-15',
  documentTypeId: 1, documentStatusId: 2, grossAmount: 119, netAmount: 100, paidAmount: 0
}
const STATS = {
  paidInvoiceCount: 0, unpaidInvoiceCount: 1, paidGross: 0, unpaidGross: 119, totalGross: 119,
  paidTaxAmount: 0, unpaidTaxAmount: 19, issuedGross: 119, issuedTaxAmount: 19
}

beforeEach(() => {
  vi.clearAllMocks()
  invoiceAPI.getStatistics.mockResolvedValue({ data: STATS })
  invoiceAPI.getInvoicePage.mockImplementation(async () => ({ data: { items: [OPEN], page: 0, size: 50, total: 1, years: [2026] } }))
})

afterEach(() => {
  session.mode = 'selfhost'
  session.status = 'loading'
  session.activeTenantId = null
  session.memberships = []
  document.body.innerHTML = ''
})

async function mountRouted(component, path) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path, component }] })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(component, {
    attachTo: document.body,
    global: {
      plugins: [router],
      stubs: { DocumentModal: true, DocumentViewModal: true, ConvertModal: true, ArticleServiceCreateModal: true, CustomerCreateModal: true }
    }
  })
  await flushPromises()
  return wrapper
}

async function checkInvoices(writable, label) {
  const wrapper = await mountRouted(InvoicesView, '/invoices')
  for (const tab of ['invoice', 'offer', 'costCalculation']) {
    expect(wrapper.find(`[data-tour="doc-tab-${tab}"]`).exists(), label).toBe(true)
    await wrapper.find(`[data-tour="doc-tab-${tab}"]`).trigger('click')
    await flushPromises()
    expect(usable(wrapper, '[data-tour="document-new"]'), `${label}: new ${tab}`).toBe(writable)
  }
  await wrapper.find('[data-tour="doc-tab-invoice"]').trigger('click')
  await flushPromises()
  expect(wrapper.text(), `${label}: the invoice is listed`).toContain('RE-2026-007')
  expect(usable(wrapper, '[data-testid="quick-pay"]'), `${label}: quick pay in the list`).toBe(writable)
  wrapper.unmount()
}

async function checkQuickPay(writable, label) {
  const wrapper = mount(QuickPayButton, { attachTo: document.body, props: { invoice: OPEN } })
  expect(usable(wrapper, '[data-testid="quick-pay"]'), `${label}: quick pay`).toBe(writable)
  wrapper.unmount()
}

async function checkDashboard(writable, label) {
  const wrapper = await mountRouted(DashboardView, '/')
  expect(wrapper.find('[data-testid="overdue-invoices"]').exists(), `${label}: overdue card`).toBe(true)
  expect(wrapper.find('[data-testid="overdue-invoices"]').text(), label).toContain('RE-2026-007')
  expect(usable(wrapper, '[data-testid="overdue-invoices"] [data-testid="quick-pay"]'), `${label}: overdue quick pay`).toBe(writable)
  const quick = wrapper.findAll('.quick-actions .action-btn')
  if (writable) expect(quick.length, label).toBe(5)
  for (const [index, action] of quick.entries()) {
    expect(usableElement(action), `${label}: quick action ${index}`).toBe(writable)
  }
  wrapper.unmount()
}

describe('documents and dashboard in a closed or suspended company (#174)', () => {
  it('offers no new document, quick payment or quick action', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      const label = `${status} ${role}`
      await checkInvoices(writable, label)
      await checkQuickPay(writable, label)
      await checkDashboard(writable, label)
    }
  })
})
