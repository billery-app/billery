import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import OverdueInvoices from './OverdueInvoices.vue'
import invoiceAPI from '../../services/api/invoiceService.js'
import { SENT } from '../../utils/documents/documentStatus.ts'
import { notifyPaymentChanged } from '../../utils/documents/paymentEvents.ts'

vi.mock('../../services/api/invoiceService.js', () => ({
  default: { getInvoicePage: vi.fn(), recordFullPayment: vi.fn(), reversePayment: vi.fn() }
}))

function row(id, paid = 0) {
  return { id, invoiceNumber: `RE-2026-00${id}`, customerName: 'Kunde', dueDate: '2026-01-05', documentTypeId: 1, documentStatusId: SENT, grossAmount: 100, paidAmount: paid }
}

async function mountCard(items, total) {
  invoiceAPI.getInvoicePage.mockResolvedValue({ data: { items, total, page: 0, size: 5, years: [] } })
  const wrapper = mount(OverdueInvoices, { global: { stubs: { RouterLink: RouterLinkStub } } })
  await flushPromises()
  return wrapper
}

afterEach(() => vi.clearAllMocks())

describe('OverdueInvoices', () => {
  it('asks the paged list for overdue invoices only', async () => {
    await mountCard([], 0)
    expect(invoiceAPI.getInvoicePage).toHaveBeenCalledWith(expect.objectContaining({ status: 'overdue', size: 5, archived: false, types: [1, 4, 5] }))
  })

  it('is hidden while nothing is overdue', async () => {
    const wrapper = await mountCard([], 0)
    expect(wrapper.find('[data-testid="overdue-invoices"]').exists()).toBe(false)
  })

  it('lists the overdue invoices with their open amount and "Bezahlt", and links all of them', async () => {
    const wrapper = await mountCard([row(1), row(2, 40)], 7)
    expect(wrapper.find('h2').text()).toBe('Überfällig (7)')
    const rows = wrapper.findAll('tbody tr')
    expect(rows).toHaveLength(2)
    expect(rows[1].text()).toContain('60,00')
    expect(wrapper.findAll('[data-testid="quick-pay"]')).toHaveLength(2)
    expect(wrapper.findAllComponents(RouterLinkStub).map(link => link.props('to'))).toEqual([
      { path: '/invoices', query: { type: 'invoice', year: 'all', filter: 'dunningDue' } },
      { path: '/invoices', query: { type: 'invoice', year: 'all', filter: 'overdue' } }
    ])
  })

  it('opens a document on a row click', async () => {
    const wrapper = await mountCard([row(3)], 1)
    await wrapper.find('tbody tr').trigger('click')
    expect(wrapper.emitted('open')).toEqual([[3]])
  })
  it('reports a payment or its undo of any button to the dashboard', async () => {
    const wrapper = await mountCard([row(1)], 1)
    notifyPaymentChanged()
    await flushPromises()
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })
})
