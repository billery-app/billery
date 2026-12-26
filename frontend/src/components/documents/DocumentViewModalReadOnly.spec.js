import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../../services/platform/baseService.js'
import invoiceAPI from '../../services/api/invoiceService.js'
import { session } from '../../services/platform/session.js'
import DocumentViewModal from './DocumentViewModal.vue'

vi.mock('../../services/platform/baseService.js', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))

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
  if (!found || !found.exists() || !found.isVisible()) return false
  return !found.element.matches(':disabled') && !found.element.closest('fieldset[disabled]')
}
const usable = (wrapper, selector) => usableElement(wrapper.find(selector))
const byText = (wrapper, selector, text) => wrapper.findAll(selector).find(b => b.text().trim() === text)

const BASE = {
  id: 1, customerId: 1, customerName: 'Max Kunde', invoiceDate: '2026-01-01', items: [], vatGroups: [],
  netAmount: 100, taxAmount: 19, grossAmount: 119, paidAmount: 50
}
/** An issued, partly paid and overdue invoice. */
const INVOICE = { ...BASE, invoiceNumber: 'RE-2026-001', documentTypeId: 1, documentStatusId: 9, dueDate: '2026-01-15' }
/** An accepted offer. */
const OFFER = { ...BASE, invoiceNumber: 'AN-2026-001', documentTypeId: 2, documentStatusId: 3, offerValidUntil: '2026-02-01', paidAmount: 0 }
/** An advance invoice of an offer's billing, still open. */
const ADVANCE = { ...BASE, invoiceNumber: 'AR-2026-001', documentTypeId: 4, documentStatusId: 2, dueDate: '2099-01-15', paidAmount: 0, billingKind: 'ADVANCE', billingOfferId: 8 }
const PAYMENT = { id: 41, paymentDate: '2026-01-10', amount: 50, paymentMethod: 'Überweisung', reference: '', notes: '' }
const DUNNING = { id: 9, invoiceId: 1, stage: 0, dunningDate: '2026-02-01', dueDate: '2026-02-08', openAmount: 69, fee: 0, previousFees: 0, totalAmount: 69, lastSentAt: null }

function summary(total) {
  return {
    revision: 'r1', available: [1], agreedNet: 100, paidGross: 0, remainingNet: 100, closed: false, total,
    stages: total ? [{ id: 14, kind: 'ADVANCE', number: 'AR-2026-001', status: 2, paid: 0, gross: 59.5 }] : []
  }
}

async function open(document, { listActions = {}, billing = summary(0) } = {}) {
  vi.spyOn(invoiceAPI, 'getInvoice').mockResolvedValue({ data: document })
  vi.spyOn(invoiceAPI, 'getHistory').mockResolvedValue({ data: [] })
  vi.spyOn(invoiceAPI, 'getPayments').mockResolvedValue({ data: document.paidAmount ? [PAYMENT] : [] })
  vi.mocked(apiClient.get).mockImplementation(async url => {
    if (String(url).endsWith('/billing')) return { data: billing }
    if (String(url).endsWith('/dunnings')) return { data: [DUNNING] }
    return { data: null }
  })
  const wrapper = mount(DocumentViewModal, {
    props: { visible: false, invoiceId: document.id, listActions },
    global: { stubs: { teleport: true, SendMailModal: true, RecurringPlanModal: true, PostCalculationPanel: true } },
    attachTo: window.document.body
  })
  await wrapper.setProps({ visible: true })
  await flushPromises()
  expect(wrapper.find('.invoice-content').exists(), 'the document is shown').toBe(true)
  return wrapper
}

/** Opens the "Mehr" menu (still usable for the downloads) and returns its entries. */
async function openMenu(wrapper, label) {
  expect(usable(wrapper, '.action-menu > button'), `${label}: menu opener`).toBe(true)
  await wrapper.find('.action-menu > button').trigger('click')
  return wrapper
}

async function checkInvoice(writable, label) {
  const wrapper = await open(INVOICE, { listActions: { archive: true, billing: true } })
  expect(wrapper.text(), label).toContain('RE-2026-001')
  expect(usable(wrapper, '[data-tour="doc-action-payment"]'), `${label}: record payment`).toBe(writable)
  expect(wrapper.find('[data-testid="document-payments"]').exists(), `${label}: payments listed`).toBe(true)
  expect(usableElement(byText(wrapper, '[data-testid="document-payments"] button', 'Stornieren')), `${label}: reverse payment`).toBe(writable)
  expect(usable(wrapper, '[data-testid="send-mail-button"]'), `${label}: mail`).toBe(writable)
  expect(usableElement(byText(wrapper, '.action-group-document button', 'Duplizieren')), `${label}: duplicate`).toBe(writable)
  expect(usable(wrapper, '[data-testid="pdf-download"]'), `${label}: PDF`).toBe(true)
  expect(usable(wrapper, '[data-testid="xrechnung-download"]'), `${label}: e-invoice`).toBe(true)
  // the dunning section, mounted for real: its letters stay readable
  expect(wrapper.find('[data-testid="dunning-row-0"]').exists(), `${label}: dunning listed`).toBe(true)
  expect(usableElement(byText(wrapper, '[data-testid="dunning-row-0"] button', 'PDF')), `${label}: dunning PDF`).toBe(true)
  expect(usable(wrapper, '[data-testid="dunning-open-create"]'), `${label}: new dunning`).toBe(writable)
  expect(usable(wrapper, '[data-testid="dunning-mail-0"]'), `${label}: dunning mail`).toBe(writable)
  await openMenu(wrapper, label)
  const item = text => byText(wrapper, '.action-menu-list [role="menuitem"]', text)
  expect(usableElement(item('Als Word-Datei (DOCX)')), `${label}: DOCX`).toBe(true)
  expect(usableElement(item('Als LibreOffice-Datei (ODT)')), `${label}: ODT`).toBe(true)
  expect(usableElement(item('Stornieren')), `${label}: cancel invoice`).toBe(writable)
  expect(usableElement(item('Als Serie einrichten')), `${label}: recurring`).toBe(writable)
  expect(usableElement(item('Archivieren')), `${label}: archive`).toBe(writable)
  wrapper.unmount()
}

async function checkOffer(writable, label) {
  // no billing yet: the lifecycle and starting the billing
  const fresh = await open(OFFER, { listActions: { billing: true, convertToInvoice: true }, billing: summary(0) })
  const steps = fresh.findAll('.action-group-lifecycle button')
  if (writable) expect(steps.length, `${label}: lifecycle steps`).toBeGreaterThan(0)
  for (const step of steps) expect(usableElement(step), `${label}: step ${step.text()}`).toBe(writable)
  expect(usableElement(byText(fresh, '.billing button', 'In Etappen abrechnen')), `${label}: start billing`).toBe(writable)
  await openMenu(fresh, label)
  expect(usableElement(byText(fresh, '.action-menu-list [role="menuitem"]', 'Stornieren')), `${label}: cancel offer`).toBe(writable)
  fresh.unmount()

  // a billing in progress stays readable
  const billed = await open(OFFER, { listActions: { billing: true }, billing: summary(1) })
  expect(billed.find('.billing').exists(), `${label}: billing shown`).toBe(true)
  expect(billed.find('.billing').isVisible(), label).toBe(true)
  expect(usable(billed, '.billing .stage'), `${label}: open a stage`).toBe(true)
  expect(usableElement(byText(billed, '.billing button', 'In Etappen abrechnen')), `${label}: next stage`).toBe(writable)
  billed.unmount()
}

async function checkAdvance(writable, label) {
  const wrapper = await open(ADVANCE, { listActions: { billing: true } })
  expect(usableElement(byText(wrapper, 'button', 'Zur Abrechnung im Angebot')), `${label}: back to the offer`).toBe(true)
  expect(usable(wrapper, '[data-tour="doc-action-payment"]'), `${label}: record payment`).toBe(writable)
  wrapper.unmount()
}

describe('document view in a closed or suspended company (#174)', () => {
  beforeEach(() => vi.clearAllMocks())
  afterEach(() => {
    vi.restoreAllMocks()
    session.mode = 'selfhost'
    session.status = 'loading'
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it('keeps reading, downloads and navigation but offers no write action', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      const label = `${status} ${role}`
      await checkInvoice(writable, label)
      await checkOffer(writable, label)
      await checkAdvance(writable, label)
    }
  })
})
