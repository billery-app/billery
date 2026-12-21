/**
 * Columns, row markers, keyboard access and tour markers of the document list that typing and splitting
 * `InvoicesView` must keep (#39, #84), always through the mounted view. The toolbar
 * is in `invoicesViewToolbar.spec.ts`; paging, stale answers and links are in `InvoicesView.spec.js`.
 */
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { InvoiceDto } from '@/api/types.js'
import { formatCurrency } from '../utils/format.ts'
import { guidedTourState } from '../utils/tour/guidedTour.ts'
import InvoicesView from './InvoicesView.vue'

const { api } = vi.hoisted(() => ({
  api: { getInvoicePage: vi.fn(), getInvoice: vi.fn(), recordFullPayment: vi.fn() }
}))
vi.mock('../services/api/invoiceService.js', () => ({ default: api }))
vi.mock('../services/api/articleService.js', () => ({
  default: {
    getArticles: vi.fn(() => Promise.resolve({ data: [] })),
    getServices: vi.fn(() => Promise.resolve({ data: [] }))
  }
}))

const PAST = '2020-01-15'
const FUTURE = '2999-01-15'

/** A sent invoice of a customer; each test sets what it is about. */
function doc(id: number, values: Partial<InvoiceDto> = {}): InvoiceDto {
  return {
    id, invoiceNumber: `N-${id}`, customerName: 'Muster GmbH', documentTypeId: 1, documentStatusId: 2,
    invoiceDate: '2026-04-01', netAmount: 1000, grossAmount: 1190, ...values
  }
}

/** The rows the backend answers with. */
let rows: InvoiceDto[] = []
let mounted: VueWrapper | null = null

async function mountView(url = '/invoices') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/invoices', component: InvoicesView }]
  })
  await router.push(url)
  await router.isReady()
  const wrapper = mount(InvoicesView, {
    global: {
      plugins: [router],
      stubs: { DocumentModal: true, DocumentViewModal: true, ConvertModal: true }
    }
  })
  mounted = wrapper
  await flushPromises()
  return wrapper
}

/** The nth match of a selector; fails with the selector when it is missing. */
function nth(wrapper: VueWrapper, selector: string, index: number) {
  const found = wrapper.findAll(selector)[index]
  if (!found) throw new Error(`No element ${index} for "${selector}"`)
  return found
}

const texts = (wrapper: VueWrapper, selector: string) =>
  wrapper.findAll(selector).map(element => element.text())

function modalProps(wrapper: VueWrapper, name: string): Record<string, unknown> {
  const modal = wrapper.findComponent({ name })
  if (!modal.exists()) throw new Error(`${name} is not rendered`)
  return modal.props()
}

beforeEach(() => {
  vi.clearAllMocks()
  rows = []
  api.getInvoicePage.mockImplementation(() => Promise.resolve({
    data: { items: rows, page: 0, size: 50, total: rows.length, years: [2024] }
  }))
})

afterEach(() => {
  mounted?.unmount()
  mounted = null
  guidedTourState.active = false
  guidedTourState.createdOffer = null
  guidedTourState.convertedInvoice = null
})

describe('document table', () => {
  const amounts = [formatCurrency(1000), formatCurrency(1190)]

  it.each([
    ['invoice', { dueDate: FUTURE }, ['Rechnungs-Nr', 'Kunde', 'Datum', 'Fällig', 'Netto', 'Brutto', 'Status'], ['15.01.2999']],
    ['offer', { documentTypeId: 2, offerValidUntil: FUTURE }, ['Nummer', 'Kunde', 'Datum', 'Gültig bis', 'Netto', 'Brutto', 'Status'], ['15.01.2999']],
    ['costCalculation', { documentTypeId: 3, offerValidUntil: FUTURE }, ['Nummer', 'Kunde', 'Datum', 'Netto', 'Brutto', 'Status'], []]
  ])('shows the columns of the %s tab', async (tab, values, columns, deadline) => {
    rows = [doc(1, values)]
    const wrapper = await mountView(`/invoices?type=${tab}`)

    expect(texts(wrapper, 'thead th')).toEqual(columns)
    const cells = texts(wrapper, 'tbody td')
    expect(cells).toHaveLength(columns.length)
    expect(cells.slice(0, -1)).toEqual(['N-1', 'Muster GmbH', '01.04.2026', ...deadline, ...amounts])
    expect(cells.at(-1)).toContain('Gesendet')
    const region = wrapper.get('.table-scroll')
    expect(region.attributes()).toMatchObject({ role: 'region', tabindex: '0', 'aria-label': 'Dokumententabelle' })
  })

  it('names the billing stage under the number, but not on its cancellation', async () => {
    rows = [
      doc(1, { billingKind: 'ADVANCE' }),
      doc(2, { billingKind: 'ADVANCE', documentTypeId: 6, cancelsInvoiceId: 1 }),
      doc(3)
    ]
    const wrapper = await mountView()
    expect(wrapper.findAll('tbody tr').map(row => row.find('.stage-type').exists())).toEqual([true, false, false])
    expect(wrapper.get('.stage-type').text()).toBe('Abschlagsrechnung')
  })

  it('marks overdue invoices, but no paid, cancelling, undated or later due ones', async () => {
    rows = [
      doc(1, { dueDate: PAST }),
      doc(2, { dueDate: FUTURE }),
      doc(3, { dueDate: PAST, documentStatusId: 6, paidDate: PAST }),
      doc(4, { dueDate: PAST, documentTypeId: 6, cancelsInvoiceId: 1 }),
      doc(5)
    ]
    const wrapper = await mountView()
    const list = wrapper.findAll('tbody tr')
    expect(list.map(row => row.classes('overdue-row'))).toEqual([true, false, false, false, false])
    expect(list.every(row => row.classes('clickable-row'))).toBe(true)
  })

  it('never marks an offer as overdue', async () => {
    rows = [doc(1, { documentTypeId: 2, dueDate: PAST, offerValidUntil: PAST })]
    const wrapper = await mountView('/invoices?type=offer')
    expect(wrapper.get('tbody tr').classes()).toEqual(['clickable-row'])
  })

  it('marks archived rows', async () => {
    rows = [doc(1, { archived: true }), doc(2, { archived: false })]
    const wrapper = await mountView()
    await nth(wrapper, '.tabs .tab-btn', 1).trigger('click')
    await flushPromises()
    expect(wrapper.findAll('tbody tr').map(row => row.classes('archived'))).toEqual([true, false])
  })

  it('replaces the table by the message of the tab when there is no document', async () => {
    const wrapper = await mountView()
    expect(wrapper.find('table').exists()).toBe(false)
    const active = wrapper.get('.no-data').text()
    await nth(wrapper, '.tabs .tab-btn', 1).trigger('click')
    await flushPromises()
    expect(active).not.toBe('')
    expect(wrapper.get('.no-data').text()).not.toBe(active)
  })
})

describe('opening a document from its row', () => {
  it.each([
    ['a click', 'click', {}],
    ['Enter', 'keydown', { key: 'Enter' }],
    ['the space bar', 'keydown', { key: ' ' }]
  ])('opens the document of the row with %s', async (_name, type, init) => {
    rows = [doc(1), doc(2, { invoiceNumber: undefined, documentStatusId: 1 })]
    const wrapper = await mountView()
    const row = nth(wrapper, 'tbody tr', 1)
    expect(row.attributes('tabindex')).toBe('0')
    expect(row.attributes('aria-label')).toBe('Entwurf ansehen und Aktionen öffnen')
    expect(nth(wrapper, 'tbody tr', 0).attributes('aria-label')).toBe('N-1 ansehen und Aktionen öffnen')

    const event = type === 'click'
      ? new MouseEvent(type, { bubbles: true, cancelable: true })
      : new KeyboardEvent(type, { ...init, bubbles: true, cancelable: true })
    row.element.dispatchEvent(event)
    await flushPromises()

    // a key must not scroll the page as well
    expect(event.defaultPrevented).toBe(type === 'keydown')
    expect(modalProps(wrapper, 'DocumentViewModal')).toMatchObject({
      visible: true,
      invoiceId: 2,
      listActions: { edit: true, delete: true, archive: false, restore: false }
    })
  })

  it('ignores other keys and the keys and clicks of the payment button in the row', async () => {
    api.recordFullPayment.mockReturnValue(new Promise(() => {}))
    rows = [doc(1)]
    const wrapper = await mountView()
    await wrapper.get('tbody tr').trigger('keydown', { key: 'a' })
    const pay = wrapper.get('tbody [data-testid="quick-pay"]')
    await pay.trigger('keydown', { key: 'Enter' })
    await pay.trigger('keydown', { key: ' ' })
    await pay.trigger('click')
    expect(modalProps(wrapper, 'DocumentViewModal')).toMatchObject({ visible: false, invoiceId: null })
  })
})

describe('guided tour markers', () => {
  const markers = (wrapper: VueWrapper) =>
    wrapper.findAll('tbody tr').map(row => row.attributes('data-tour'))

  it('marks the documents of the tour only while it runs', async () => {
    rows = [doc(1), doc(2), doc(3)]
    guidedTourState.createdOffer = { id: 1, invoiceNumber: 'N-1' }
    guidedTourState.convertedInvoice = { id: 3, invoiceNumber: 'N-3' }
    const wrapper = await mountView()
    expect(markers(wrapper)).toEqual([undefined, undefined, undefined])

    guidedTourState.active = true
    await flushPromises()
    expect(markers(wrapper)).toEqual(['guided-offer-row', undefined, 'guided-invoice-row'])

    guidedTourState.active = false
    await flushPromises()
    expect(markers(wrapper)).toEqual([undefined, undefined, undefined])
  })
})
