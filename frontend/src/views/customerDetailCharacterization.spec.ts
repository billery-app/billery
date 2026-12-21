/**
 * Behaviour of the customer card that typing and splitting `CustomerDetailView` must keep (#39):
 * figures, tabs, late answers after a change of the address, and the document dialogs. The basic
 * flows are in `CustomerDetailView.spec.js`.
 */
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { reactive } from 'vue'
import type { InvoiceDto } from '@/api/types.js'
import CustomerDetailView from './CustomerDetailView.vue'

const { api, convertDocument, push } = vi.hoisted(() => ({
  api: { getCustomer: vi.fn(), getSummary: vi.fn(), getDocuments: vi.fn() },
  convertDocument: vi.fn(),
  push: vi.fn()
}))

vi.mock('../services/api/customerService.js', () => ({ default: api }))
vi.mock('../utils/documents/documentConversion.ts', () => ({ convertDocument }))

/** A document row: type 1 invoice, 2 offer, 3 cost calculation; status 1 draft, 2 sent, 3 accepted. */
function doc(id: number, documentTypeId: number, documentStatusId: number): InvoiceDto {
  return {
    id, documentTypeId, documentStatusId, invoiceNumber: `N-${id}`, invoiceDate: '2026-11-01',
    dueDate: '2026-11-15', netAmount: 100, grossAmount: 119, paidAmount: 0
  } as InvoiceDto
}

const INVOICE = doc(1, 1, 2)
const DRAFT_OFFER = doc(7, 2, 1)
const CALCULATION = doc(8, 3, 3)
const SUMMARY = { received: 169, open: 188, invoices: 1, offers: 1, calculations: 1 }

/** The rows the server holds per tab. */
let rows: Record<string, InvoiceDto[]>

function pageOf(items: InvoiceDto[], page = 0, total = items.length) {
  return { data: { items, page, size: 20, total } }
}

/** An answer that arrives when the test says so. */
function later<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: Error) => void
  const promise = new Promise<T>((done, fail) => {
    resolve = done
    reject = fail
  })
  return { promise, resolve, reject }
}

async function mountCard() {
  const route = reactive({ params: { id: '5' } })
  const wrapper = mount(CustomerDetailView, {
    global: {
      mocks: { $router: { push }, $route: route },
      stubs: { CustomerCreateModal: true, DocumentViewModal: true, ConvertModal: true, UnbilledWorkPanel: true }
    }
  })
  await flushPromises()
  return { wrapper, route }
}

const child = (wrapper: VueWrapper, name: string) => wrapper.findComponent({ name }) as VueWrapper
const prop = (wrapper: VueWrapper, name: string, key: string) =>
  (child(wrapper, name).props() as Record<string, unknown>)[key]
const numbers = (wrapper: VueWrapper) =>
  wrapper.findAll('.tab-content tbody tr').map(row => row.get('td').text())

async function openTab(wrapper: VueWrapper, index: number) {
  await wrapper.findAll('.tab-btn')[index].trigger('click')
  await flushPromises()
}

async function emitFrom(wrapper: VueWrapper, name: string, event: string, ...args: unknown[]) {
  child(wrapper, name).vm.$emit(event, ...args)
  await flushPromises()
}

beforeEach(() => {
  vi.resetAllMocks()
  rows = { invoices: [INVOICE], offers: [DRAFT_OFFER], calculations: [CALCULATION] }
  api.getCustomer.mockImplementation((id: number) => Promise.resolve({
    data: { id, firstName: id === 5 ? 'Anna' : 'Berta', lastName: 'Test' }
  }))
  api.getSummary.mockResolvedValue({ data: SUMMARY })
  api.getDocuments.mockImplementation((_id: number, tab: string) => Promise.resolve(pageOf(rows[tab])))
  convertDocument.mockResolvedValue({})
})

describe('CustomerDetailView: figures', () => {
  it('labels the figures in order and marks only an open amount above zero', async () => {
    const { wrapper } = await mountCard()
    expect(wrapper.findAll('.stat-card h3').map(title => title.text())).toEqual([
      'Gesamtumsatz', 'Offener Betrag', 'Anzahl Rechnungen', 'Anzahl Angebote', 'Anzahl Kostenvoranschläge'
    ])
    const marked = () => wrapper.findAll('.stat-value').map(value => value.classes('negative'))
    expect(marked()).toEqual([false, true, false, false, false])

    api.getSummary.mockResolvedValue({ data: { ...SUMMARY, open: 0 } })
    await emitFrom(wrapper, 'DocumentViewModal', 'status-updated')
    expect(marked()).toEqual([false, false, false, false, false])
  })

  it('shows zero for figures the server leaves out', async () => {
    api.getSummary.mockResolvedValue({ data: {} })
    const { wrapper } = await mountCard()
    expect(wrapper.findAll('.stat-value').map(value => value.text().replace(/\u00a0/g, ' ')))
      .toEqual(['0,00 €', '0,00 €', '0', '0', '0'])
    expect(wrapper.findAll('.tab-btn').map(tab => tab.text()))
      .toEqual(['Rechnungen (0)', 'Angebote (0)', 'Kostenvoranschläge (0)'])
  })
})

describe('CustomerDetailView: tabs', () => {
  it('names the deadline per tab and shows none for cost calculations', async () => {
    const { wrapper } = await mountCard()
    const headers = () => wrapper.findAll('.tab-content th').map(header => header.text())
    expect(headers()).toHaveLength(6)
    expect(headers()[2]).toBe('Fällig')
    await openTab(wrapper, 1)
    expect(headers()[0]).toBe('Angebots-Nr')
    expect(headers()[2]).toBe('Gültig bis')
    await openTab(wrapper, 2)
    expect(headers()[0]).toBe('KV-Nummer')
    expect(headers()).toHaveLength(5)
    expect(wrapper.findAll('.tab-btn').map(tab => tab.classes('active'))).toEqual([false, false, true])
  })

  it('keeps the loaded rows and the button when the next page fails', async () => {
    api.getDocuments.mockResolvedValueOnce(pageOf([INVOICE], 0, 2))
    const { wrapper } = await mountCard()
    api.getDocuments.mockRejectedValueOnce(new Error('offline'))
    await wrapper.get('.load-more').trigger('click')
    await flushPromises()
    expect(wrapper.get('.error').text()).toBe('Fehler beim Laden der Daten: offline')
    expect(numbers(wrapper)).toEqual(['N-1'])
    expect(wrapper.find('.load-more').exists()).toBe(true)
  })

  it('reloads the open tab after a change and the others when they are opened again', async () => {
    const { wrapper } = await mountCard()
    await openTab(wrapper, 1)
    api.getDocuments.mockClear()
    await emitFrom(wrapper, 'DocumentViewModal', 'cloned')
    expect(api.getDocuments.mock.calls).toEqual([[5, 'offers', 0, 20]])
    await openTab(wrapper, 0)
    expect(api.getDocuments).toHaveBeenLastCalledWith(5, 'invoices', 0, 20)
    expect(numbers(wrapper)).toEqual(['N-1'])
  })
})

describe('CustomerDetailView: another customer', () => {
  it('hides the old card while loading, closes every dialog and keeps the open tab', async () => {
    const { wrapper, route } = await mountCard()
    await openTab(wrapper, 1)
    await wrapper.get('.tab-content tbody tr').trigger('click')
    await wrapper.findAll('.actions .btn')[0].trigger('click')
    await emitFrom(wrapper, 'DocumentViewModal', 'convert-to-invoice', DRAFT_OFFER)
    await wrapper.get('.tab-content tbody tr').trigger('click')
    const dialogs = ['CustomerCreateModal', 'DocumentViewModal', 'ConvertModal']
    expect(dialogs.map(name => prop(wrapper, name, 'visible'))).toEqual([true, true, true])

    const answer = later<unknown>()
    api.getCustomer.mockReturnValueOnce(answer.promise)
    route.params = { id: '6' }
    await flushPromises()
    expect(wrapper.get('.loading').text()).toBe('Lade Kundendaten...')
    expect(wrapper.find('.content').exists()).toBe(false)
    expect(dialogs.map(name => prop(wrapper, name, 'visible'))).toEqual([false, false, false])
    expect(prop(wrapper, 'DocumentViewModal', 'invoiceId')).toBeNull()
    expect(prop(wrapper, 'ConvertModal', 'source')).toBeNull()

    answer.resolve({ data: { id: 6, firstName: 'Berta', lastName: 'Test' } })
    await flushPromises()
    expect(wrapper.find('.loading').exists()).toBe(false)
    expect(api.getDocuments).toHaveBeenLastCalledWith(6, 'offers', 0, 20)
    expect(prop(wrapper, 'UnbilledWorkPanel', 'customerId')).toBe(6)
  })

  it('ignores a late failure of the customer that was left', async () => {
    const answer = later<unknown>()
    api.getCustomer.mockReturnValueOnce(answer.promise)
    const { wrapper, route } = await mountCard()
    route.params = { id: '6' }
    await flushPromises()
    answer.reject(new Error('too late'))
    await flushPromises()
    expect(wrapper.find('.error').exists()).toBe(false)
    expect(wrapper.get('.info-card h2').text()).toBe('Berta Test')
  })

  it('ignores a late page of the customer that was left', async () => {
    const { wrapper, route } = await mountCard()
    const answer = later<unknown>()
    api.getDocuments.mockReturnValueOnce(answer.promise)
    await openTab(wrapper, 1)
    route.params = { id: '6' }
    await flushPromises()
    answer.resolve(pageOf([doc(99, 2, 2)]))
    await flushPromises()
    expect(numbers(wrapper)).toEqual(['N-7'])
  })
})

describe('CustomerDetailView: document and customer dialogs', () => {
  it('refreshes the actions of the open document after its status changed', async () => {
    const { wrapper } = await mountCard()
    await openTab(wrapper, 1)
    await wrapper.get('.tab-content tbody tr').trigger('click')
    expect(prop(wrapper, 'DocumentViewModal', 'listActions')).toEqual({ convertToInvoice: false, convertToOffer: false })
    rows.offers = [doc(7, 2, 3)]
    await emitFrom(wrapper, 'DocumentViewModal', 'status-updated')
    expect(prop(wrapper, 'DocumentViewModal', 'visible')).toBe(true)
    expect(prop(wrapper, 'DocumentViewModal', 'listActions')).toEqual({ convertToInvoice: true, convertToOffer: false })
  })

  it('offers an accepted cost calculation as an offer and closes the view for the conversion', async () => {
    const { wrapper } = await mountCard()
    await openTab(wrapper, 2)
    await wrapper.get('.tab-content tbody tr').trigger('click')
    expect(prop(wrapper, 'DocumentViewModal', 'listActions')).toEqual({ convertToInvoice: false, convertToOffer: true })
    await emitFrom(wrapper, 'DocumentViewModal', 'convert-to-offer', CALCULATION)
    expect(prop(wrapper, 'DocumentViewModal', 'visible')).toBe(false)
    expect(prop(wrapper, 'ConvertModal', 'visible')).toBe(true)
    expect(prop(wrapper, 'ConvertModal', 'source')).toEqual(CALCULATION)
  })

  it('closes and clears the conversion on success, but keeps it without a reload on failure', async () => {
    const { wrapper } = await mountCard()
    const dates = { invoiceDate: '2026-12-05', dueDate: '' }
    await emitFrom(wrapper, 'DocumentViewModal', 'convert-to-offer', CALCULATION)
    convertDocument.mockRejectedValueOnce(new Error('409'))
    await emitFrom(wrapper, 'ConvertModal', 'convert', dates)
    expect(prop(wrapper, 'ConvertModal', 'visible')).toBe(true)
    expect(prop(wrapper, 'ConvertModal', 'source')).toEqual(CALCULATION)
    expect(api.getSummary).toHaveBeenCalledTimes(1)

    await emitFrom(wrapper, 'ConvertModal', 'convert', dates)
    expect(prop(wrapper, 'ConvertModal', 'visible')).toBe(false)
    expect(prop(wrapper, 'ConvertModal', 'source')).toBeNull()
    expect(api.getSummary).toHaveBeenCalledTimes(2)
  })

  it('closes the edit dialog and reloads the customer after saving', async () => {
    const { wrapper } = await mountCard()
    await wrapper.findAll('.actions .btn')[0].trigger('click')
    expect(prop(wrapper, 'CustomerCreateModal', 'customer')).toMatchObject({ id: 5, firstName: 'Anna' })
    api.getCustomer.mockResolvedValueOnce({ data: { id: 5, firstName: 'Anna', lastName: 'Neu' } })
    await emitFrom(wrapper, 'CustomerCreateModal', 'updated', {})
    expect(prop(wrapper, 'CustomerCreateModal', 'visible')).toBe(false)
    expect(wrapper.get('.info-card h2').text()).toBe('Anna Neu')
  })
})
