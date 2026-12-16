import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { reactive } from 'vue'
import CustomerDetailView from './CustomerDetailView.vue'
import customerAPI from '../services/api/customerService.js'
import { convertDocument } from '../utils/documents/documentConversion.ts'

vi.mock('../services/api/customerService.js', () => ({
  default: { getCustomer: vi.fn(), getSummary: vi.fn(), getDocuments: vi.fn() }
}))
vi.mock('../utils/documents/documentConversion.ts', () => ({ convertDocument: vi.fn() }))

const router = { push: vi.fn() }
const CUSTOMER = {
  id: 5, firstName: 'Anna', lastName: 'Müller', street: 'Weg', houseNumber: 3, postalCode: '12345', city: 'Stadt',
  phone: '', email: 'anna@example.de', taxId: '', buyerReference: '04011000-12345-67', note: ''
}

// type 1 invoice, 2 offer, 3 cost calculation; status 1 draft, 2 sent, 3 accepted, 6 paid, 8 cancelled, 9 partly paid
const doc = (id, documentTypeId, documentStatusId, more = {}) => ({
  id, documentTypeId, documentStatusId, invoiceNumber: `N-${id}`, invoiceDate: '2026-11-01', dueDate: '2026-11-15',
  netAmount: 100, grossAmount: 119, paidAmount: 0, ...more
})
// What the server sends per tab (CustomerDocumentsController picks issued invoices and the
// offers / cost calculations still in play; CustomerDocumentsTest covers the choice)
const DOCUMENTS = [
  doc(1, 1, 6, { paidAmount: 119 }), // paid
  doc(2, 1, 2), // sent: 119 open
  doc(3, 1, 9, { paidAmount: 50 }), // partly paid: 69 open
  doc(6, 2, 3), // accepted offer
  doc(7, 2, 1), // draft offer
  doc(8, 3, 3), // accepted cost calculation
  doc(9, 2, 2) // sent offer
]
const TAB_TYPES = { invoices: 1, offers: 2, calculations: 3 }
const SUMMARY = { received: 169, open: 188, invoices: 3, offers: 3, calculations: 1 }

/** The server's page of a tab, out of the given documents. */
function serve(documents) {
  return (id, tab, page, size) => {
    const items = documents.filter(d => d.documentTypeId === TAB_TYPES[tab])
    return Promise.resolve({ data: { items: items.slice(page * size, (page + 1) * size), page, size, total: items.length } })
  }
}

function mountDetail() {
  return mount(CustomerDetailView, {
    global: {
      mocks: { $router: router, $route: { params: { id: '5' } } },
      stubs: { CustomerCreateModal: true, DocumentViewModal: true, ConvertModal: true, UnbilledWorkPanel: true }
    }
  })
}

// Intl separates amount and currency with a non-breaking space
const stat = (wrapper, index) => wrapper.findAll('.stat-card .stat-value')[index].text().replace(/\u00a0/g, ' ')

beforeEach(() => {
  vi.clearAllMocks()
  customerAPI.getCustomer.mockResolvedValue({ data: CUSTOMER })
  customerAPI.getSummary.mockResolvedValue({ data: SUMMARY })
  customerAPI.getDocuments.mockImplementation(serve(DOCUMENTS))
  convertDocument.mockResolvedValue({})
})

describe('CustomerDetailView', () => {
  it('loads the customer of the address and their documents', async () => {
    const wrapper = mountDetail()
    await flushPromises()
    expect(customerAPI.getCustomer).toHaveBeenCalledWith(5)
    expect(customerAPI.getSummary).toHaveBeenCalledWith(5)
    // one page of the open tab, never every document (Prüfbericht F7)
    expect(customerAPI.getDocuments).toHaveBeenCalledWith(5, 'invoices', 0, 20)
    expect(wrapper.get('.info-card h2').text()).toBe('Anna Müller')
    expect(wrapper.text()).toContain('04011000-12345-67')
  })

  it('shows the figures the server summed: received money and the open rest', async () => {
    const wrapper = mountDetail()
    await flushPromises()
    expect(stat(wrapper, 0)).toBe('169,00 €') // 119 paid + 50 of the partly paid one
    expect(stat(wrapper, 1)).toBe('188,00 €') // 119 sent + 69 still open
    expect(stat(wrapper, 2)).toBe('3')
    expect(stat(wrapper, 3)).toBe('3') // open (draft, sent) and accepted offers
    expect(stat(wrapper, 4)).toBe('1')
    expect(wrapper.findAll('.tab-content tbody tr').map(row => row.find('td').text())).toEqual(['N-1', 'N-2', 'N-3'])
  })

  it('switches between invoices, offers and cost calculations, loading a tab when it is opened', async () => {
    const wrapper = mountDetail()
    await flushPromises()
    const tabs = wrapper.findAll('.tab-btn')
    expect(tabs.map(tab => tab.text())).toEqual(['Rechnungen (3)', 'Angebote (3)', 'Kostenvoranschläge (1)'])
    await tabs[1].trigger('click')
    await flushPromises()
    expect(customerAPI.getDocuments).toHaveBeenCalledWith(5, 'offers', 0, 20)
    expect(wrapper.findAll('.tab-content tbody tr').map(row => row.find('td').text())).toEqual(['N-6', 'N-7', 'N-9'])
    await tabs[2].trigger('click')
    await flushPromises()
    expect(wrapper.findAll('.tab-content tbody tr').map(row => row.find('td').text())).toEqual(['N-8'])
    await tabs[1].trigger('click')
    expect(customerAPI.getDocuments.mock.calls.filter(call => call[1] === 'offers')).toHaveLength(1)
  })

  it('loads the next page of a long tab on "Weitere laden" (Prüfbericht F7)', async () => {
    const many = Array.from({ length: 45 }, (_, i) => doc(100 + i, 1, 2))
    customerAPI.getDocuments.mockImplementation(serve(many))
    const wrapper = mountDetail()
    await flushPromises()
    expect(wrapper.findAll('.tab-content tbody tr')).toHaveLength(20)

    await wrapper.get('.load-more').trigger('click')
    await flushPromises()
    expect(customerAPI.getDocuments).toHaveBeenLastCalledWith(5, 'invoices', 1, 20)
    expect(wrapper.findAll('.tab-content tbody tr')).toHaveLength(40)
    await wrapper.get('.load-more').trigger('click')
    await flushPromises()
    expect(wrapper.findAll('.tab-content tbody tr')).toHaveLength(45)
    expect(wrapper.find('.load-more').exists()).toBe(false)
  })

  it('says when a customer has no invoices yet', async () => {
    customerAPI.getDocuments.mockImplementation(serve([]))
    customerAPI.getSummary.mockResolvedValue({ data: { received: 0, open: 0, invoices: 0, offers: 0, calculations: 0 } })
    const wrapper = mountDetail()
    await flushPromises()
    expect(wrapper.get('.empty-state').text()).toBe('Keine Rechnungen vorhanden')
    expect(stat(wrapper, 1)).toBe('0,00 €')
  })

  it('starts a new document for this customer', async () => {
    const wrapper = mountDetail()
    await flushPromises()
    const buttons = wrapper.findAll('.actions .btn')
    await buttons[1].trigger('click')
    await buttons[2].trigger('click')
    await buttons[3].trigger('click')
    expect(router.push.mock.calls.map(call => call[0])).toEqual([
      { path: '/invoices', query: { create: 'true', customerId: 5 } },
      { path: '/invoices', query: { create: 'true', customerId: 5, type: 'offer' } },
      { path: '/invoices', query: { create: 'true', customerId: 5, type: 'cost-calculation' } }
    ])
  })

  it('opens a document in the view and offers the conversion of an accepted offer', async () => {
    const wrapper = mountDetail()
    await flushPromises()
    await wrapper.findAll('.tab-btn')[1].trigger('click')
    await flushPromises()
    await wrapper.get('.tab-content tbody tr').trigger('keydown', { key: 'Enter' })
    const view = wrapper.findComponent({ name: 'DocumentViewModal' })
    expect(view.props('visible')).toBe(true)
    expect(view.props('invoiceId')).toBe(6)
    expect(view.props('listActions')).toEqual({ convertToInvoice: true, convertToOffer: false })
  })

  it('converts through the dialog and reloads', async () => {
    const wrapper = mountDetail()
    await flushPromises()
    wrapper.findComponent({ name: 'DocumentViewModal' }).vm.$emit('convert-to-invoice', DOCUMENTS[3])
    await flushPromises()
    const convert = wrapper.findComponent({ name: 'ConvertModal' })
    expect(convert.props('visible')).toBe(true)
    expect(convert.props('targetType')).toBe(1)
    convert.vm.$emit('convert', { invoiceDate: '2026-12-05', dueDate: '2026-12-19' })
    await flushPromises()
    expect(convertDocument).toHaveBeenCalledWith(DOCUMENTS[3], { invoiceDate: '2026-12-05', dueDate: '2026-12-19' })
    expect(customerAPI.getSummary).toHaveBeenCalledTimes(2)

    wrapper.findComponent({ name: 'DocumentViewModal' }).vm.$emit('convert-to-offer', DOCUMENTS[5])
    await flushPromises()
    expect(wrapper.findComponent({ name: 'ConvertModal' }).props('targetType')).toBe(2)
  })

  it('reports a failed load and a failed conversion', async () => {
    customerAPI.getCustomer.mockRejectedValueOnce(new Error('Netzwerkfehler'))
    const failed = mountDetail()
    await flushPromises()
    expect(failed.get('.error').text()).toBe('Fehler beim Laden der Daten: Netzwerkfehler')

    convertDocument.mockRejectedValueOnce(new Error('409'))
    const wrapper = mountDetail()
    await flushPromises()
    wrapper.findComponent({ name: 'DocumentViewModal' }).vm.$emit('convert-to-invoice', DOCUMENTS[3])
    wrapper.findComponent({ name: 'ConvertModal' }).vm.$emit('convert', { invoiceDate: '2026-12-05', dueDate: '' })
    await flushPromises()
    expect(wrapper.get('.error').text()).toContain('409')
  })

  it('goes back to the customer list and edits the customer', async () => {
    const wrapper = mountDetail()
    await flushPromises()
    await wrapper.get('.header .btn').trigger('click')
    expect(router.push).toHaveBeenCalledWith('/customers')
    await wrapper.findAll('.actions .btn')[0].trigger('click')
    expect(wrapper.findComponent({ name: 'CustomerCreateModal' }).props('visible')).toBe(true)
  })
})

describe('CustomerDetailView — another customer from the same card (Prüfbericht F3)', () => {
  const BERTA = { ...CUSTOMER, id: 6, firstName: 'Berta', lastName: 'Test' }

  function mountAt(route) {
    return mount(CustomerDetailView, {
      global: {
        mocks: { $router: router, $route: route },
        stubs: { CustomerCreateModal: true, DocumentViewModal: true, ConvertModal: true, UnbilledWorkPanel: true }
      }
    })
  }

  it('loads the new customer, shows nothing of the old one and creates documents for the one shown', async () => {
    customerAPI.getCustomer.mockImplementation(id => Promise.resolve({ data: id === 6 ? BERTA : CUSTOMER }))
    const route = reactive({ params: { id: '5' } })
    const wrapper = mountAt(route)
    await flushPromises()
    expect(wrapper.get('.info-card h2').text()).toBe('Anna Müller')

    route.params = { id: '6' }
    await flushPromises()

    expect(customerAPI.getCustomer).toHaveBeenLastCalledWith(6)
    expect(customerAPI.getSummary).toHaveBeenLastCalledWith(6)
    expect(customerAPI.getDocuments).toHaveBeenLastCalledWith(6, 'invoices', 0, 20)
    expect(wrapper.get('.info-card h2').text()).toBe('Berta Test')
    await wrapper.findAll('.btn-success')[0].trigger('click')
    expect(router.push).toHaveBeenCalledWith({ path: '/invoices', query: { create: 'true', customerId: 6 } })
  })

  it('ignores the late answer for the customer that was left', async () => {
    let answerAnna
    customerAPI.getCustomer.mockImplementation(id => id === 5
      ? new Promise(resolve => { answerAnna = () => resolve({ data: CUSTOMER }) })
      : Promise.resolve({ data: BERTA }))
    const route = reactive({ params: { id: '5' } })
    const wrapper = mountAt(route)

    route.params = { id: '6' }
    await flushPromises()
    answerAnna()
    await flushPromises()

    expect(wrapper.get('.info-card h2').text()).toBe('Berta Test')
  })
})
