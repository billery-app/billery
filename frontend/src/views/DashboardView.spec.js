import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import DashboardView from './DashboardView.vue'
import invoiceAPI from '../services/api/invoiceService.js'

vi.mock('../services/api/invoiceService.js', () => ({
  default: {
    getStatistics: vi.fn(),
    getInvoicePage: vi.fn()
  }
}))

const STATS = {
  paidInvoiceCount: 6, unpaidInvoiceCount: 5,
  paidGross: 950.88, unpaidGross: 1742.29, totalGross: 1938.24,
  paidTaxAmount: 151.82, unpaidTaxAmount: 278.18,
  issuedGross: 2693.17, issuedTaxAmount: 430.00
}

function invoices(n) {
  return Array.from({ length: n }, (_, i) => ({ id: i + 1, invoiceNumber: `RE-2026-00${i + 1}`, customerName: 'Max Kunde', dueDate: '2099-01-01', grossAmount: 100, documentTypeId: 1, documentStatusId: 2 }))
}

beforeEach(() => {
  vi.clearAllMocks()
  invoiceAPI.getStatistics.mockResolvedValue({ data: STATS })
  // the overdue card (OverdueInvoices.spec.js) asks too; here nothing is overdue
  invoiceAPI.getInvoicePage.mockImplementation(async query => ({
    data: query.status === 'overdue'
      ? { items: [], page: 0, size: 5, total: 0, years: [] }
      : { items: invoices(5), page: 0, size: 5, total: 11, years: [] }
  }))
})

function iso(date) {
  const pad = n => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}
vi.mock('../services/api/customerService.js', () => ({
  default: {}
}))
vi.mock('../services/api/articleService.js', () => ({
  default: {
    getArticles: vi.fn(() => Promise.resolve({ data: [] })),
    getServices: vi.fn(() => Promise.resolve({ data: [] }))
  }
}))

async function mountDashboard() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', component: DashboardView }]
  })
  await router.push('/')
  await router.isReady()

  const wrapper = mount(DashboardView, {
    global: {
      plugins: [router],
      stubs: {
        ArticleServiceCreateModal: true,
        CustomerCreateModal: true,
        DocumentModal: true,
        DocumentViewModal: true
      }
    }
  })
  await flushPromises()
  return wrapper
}

describe('Dashboard revenue summary', () => {
  it('keeps revenue in period statistics without duplicating it as a top card', async () => {
    const wrapper = await mountDashboard()

    expect(wrapper.find('.stats-grid').text()).not.toContain('Gesamt Umsatz')
    expect(wrapper.findAll('.stats-grid .stat-card')).toHaveLength(3)
    expect(wrapper.find('.statistics-grid').text()).toContain('Gesamt Umsatz:')

    wrapper.unmount()
  })
})

describe('Dashboard loads figures from the server, not the full document list', () => {
  const lastPageQuery = () => invoiceAPI.getInvoicePage.mock.calls.map(call => call[0]).filter(q => q.status !== 'overdue').at(-1)

  it('asks for the statistics and the first five issued invoices of the current year, archive included', async () => {
    const wrapper = await mountDashboard()
    const now = new Date()

    expect(invoiceAPI.getInvoicePage.mock.calls.filter(([q]) => q.status === 'overdue')).toHaveLength(1)
    expect(invoiceAPI.getStatistics).toHaveBeenCalledWith(`${now.getFullYear()}-01-01`, iso(now))
    expect(lastPageQuery()).toMatchObject({
      page: 0, size: 5, types: [1, 4, 5], includeArchived: true,
      from: `${now.getFullYear()}-01-01`, to: iso(now), status: 'issued'
    })
    wrapper.unmount()
  })

  it('shows the counts and gross amounts of the backend; total is paid plus open', async () => {
    const wrapper = await mountDashboard()
    const cards = wrapper.findAll('.stats-grid .stat-value').map(c => c.text())

    expect(cards).toEqual(['11', '6', '5'])
    expect(wrapper.find('.statistics-grid').text()).toContain('2.693,17')
    expect(wrapper.find('.statistics-grid').text()).toContain('430,00')
    expect(wrapper.find('.summary-amount').text()).toContain('2.693,17')
    expect(wrapper.find('[data-testid="list-total"]').text()).toBe('11')
    expect(wrapper.findAll('tbody tr')).toHaveLength(5)
    expect(wrapper.find('.widget-footer').exists()).toBe(true)
    wrapper.unmount()
  })

  it('lists the open invoices (sent or partly paid) for the unpaid card and keeps the same scope on the next page', async () => {
    const wrapper = await mountDashboard()

    await wrapper.find('.stat-card.unpaid').trigger('click')
    await flushPromises()

    expect(lastPageQuery().status).toBe('open')
    expect(wrapper.find('.summary-amount').text()).toContain('1.742,29')
    const first = lastPageQuery()
    invoiceAPI.getInvoicePage.mockResolvedValueOnce({ data: { items: invoices(6).slice(5), page: 1, size: 5, total: 6 } })
    await wrapper.findAll('[data-testid="pager"] button')[1].trigger('click')
    await flushPromises()
    expect(lastPageQuery()).toEqual({ ...first, page: 1 })
    expect(wrapper.get('tbody').text()).toContain('RE-2026-006')
    expect(wrapper.get('tbody').text()).not.toContain('RE-2026-001')

    // Keep the pager mounted while going back, but discard that response on a card change.
    const back = Promise.withResolvers()
    invoiceAPI.getInvoicePage.mockReturnValueOnce(back.promise)
    await wrapper.get('[data-testid="pager"] button').trigger('click')
    expect(lastPageQuery()).toEqual(first)
    expect(wrapper.get('[data-testid="pager-info"]').text()).toContain('Seite 2')
    expect(wrapper.get('[data-testid="pager"] button').element.disabled).toBe(true)
    await wrapper.get('.stat-card.paid').trigger('click')
    await flushPromises()
    expect(lastPageQuery()).toMatchObject({ status: 'paid', page: 0 })
    back.resolve({ data: { items: [], total: 0, page: 0, size: 5 } })
    await flushPromises()
    expect(wrapper.findAll('tbody tr')).toHaveLength(5)
    expect(invoiceAPI.getStatistics).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('shows the totals the server summed and never adds money in the browser', async () => {
    // Deliberately inconsistent: only a browser-side addition would show 3,00 €.
    invoiceAPI.getStatistics.mockResolvedValue({ data: { ...STATS, paidGross: 1, unpaidGross: 2, issuedGross: 1000, paidTaxAmount: 1, unpaidTaxAmount: 2, issuedTaxAmount: 500 } })
    const wrapper = await mountDashboard()

    const text = wrapper.find('.statistics-grid').text()
    expect(text).toContain('1.000,00')
    expect(text).toContain('500,00')
    expect(text).not.toContain('3,00')
    wrapper.unmount()
  })

  it('reloads both for another period', async () => {
    const wrapper = await mountDashboard()
    const now = new Date()

    await wrapper.findAll('.period-buttons button').find(b => b.text() === 'Letztes Jahr').trigger('click')
    await flushPromises()

    const year = now.getFullYear() - 1
    expect(invoiceAPI.getStatistics).toHaveBeenLastCalledWith(`${year}-01-01`, `${year}-12-31`)
    expect(lastPageQuery()).toMatchObject({ from: `${year}-01-01`, to: `${year}-12-31` })
    wrapper.unmount()
  })

  it('uses twelve calendar months including the current month', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    try {
      vi.setSystemTime(new Date('2026-12-14T12:00:00'))
      const wrapper = await mountDashboard()
      await wrapper.findAll('.period-buttons button').find(b => b.text() === 'Letzte 12 Monate').trigger('click')
      expect(lastPageQuery()).toMatchObject({ from: '2026-01-01', to: '2026-12-14' })
      wrapper.unmount()
    } finally {
      vi.useRealTimers()
    }
  })

  it('passes custom dates unchanged and discards late results when the range becomes invalid', async () => {
    const wrapper = await mountDashboard()
    await wrapper.findAll('.period-buttons button').at(-1).trigger('click')
    const [start, end] = wrapper.findAll('.custom-date-inputs input')
    await start.setValue('2026-12-14')
    await end.setValue('2026-12-14')
    await flushPromises()
    expect(lastPageQuery()).toMatchObject({ from: '2026-12-14', to: '2026-12-14' })
    const pending = Promise.withResolvers()
    invoiceAPI.getInvoicePage.mockReturnValueOnce(pending.promise)
    await start.setValue('2026-12-13')
    invoiceAPI.getInvoicePage.mockClear()
    invoiceAPI.getStatistics.mockClear()
    await end.setValue('2026-12-12')
    pending.resolve({ data: { items: invoices(5), total: 5 } })
    await flushPromises()
    expect(invoiceAPI.getInvoicePage).not.toHaveBeenCalled()
    expect(invoiceAPI.getStatistics).not.toHaveBeenCalled()
    expect(wrapper.get('[data-testid="load-error"]').text()).toContain('Startdatum')
    expect(wrapper.text()).not.toContain('2.693,17')
    expect(wrapper.find('tbody tr').exists()).toBe(false)
    await end.setValue('2026-12-14')
    await flushPromises()
    expect(wrapper.find('[data-testid="load-error"]').exists()).toBe(false)
    expect(wrapper.findAll('tbody tr')).toHaveLength(5)
    wrapper.unmount()
  })

  it('clears stale totals and rows on failure and keeps the statistics error when changing cards', async () => {
    const wrapper = await mountDashboard()
    invoiceAPI.getStatistics.mockRejectedValueOnce(new Error('stats failed'))
    invoiceAPI.getInvoicePage.mockRejectedValueOnce(new Error('page failed'))
    await wrapper.findAll('.period-buttons button').find(b => b.text() === 'Letztes Jahr').trigger('click')
    await flushPromises()
    expect(wrapper.text()).not.toContain('2.693,17')
    expect(wrapper.find('tbody tr').exists()).toBe(false)
    expect(wrapper.text()).toContain('page failed')
    await wrapper.get('.stat-card.paid').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('stats failed')
    expect(wrapper.text()).not.toContain('page failed')
    wrapper.unmount()
  })

  it('shows a readable error instead of empty figures when the statistics fail', async () => {
    invoiceAPI.getStatistics.mockRejectedValue(new Error('Zeitraum zu lang'))
    const wrapper = await mountDashboard()

    expect(wrapper.find('[data-testid="load-error"]').text()).toContain('Zeitraum zu lang')
    wrapper.unmount()
  })
})

describe('Dashboard document form', () => {
  it.each(['created', 'updated'])('reloads the figures and leaves the form open on a "%s" that keeps it open', async event => {
    const wrapper = await mountDashboard()
    const form = wrapper.findComponent({ name: 'DocumentModal' })
    await form.vm.$emit('update:visible', true)
    invoiceAPI.getStatistics.mockClear()

    form.vm.$emit(event, { id: 99 }, false)
    await flushPromises()

    expect(invoiceAPI.getStatistics).toHaveBeenCalledTimes(1)
    expect(form.props('visible')).toBe(true)
    wrapper.unmount()
  })
})
