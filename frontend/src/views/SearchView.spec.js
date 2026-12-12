import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { routerKey } from 'vue-router'
import SearchView from './SearchView.vue'
import searchService from '../services/api/searchService.js'

vi.mock('../services/api/searchService.js', () => ({ default: { search: vi.fn() } }))

const router = { push: vi.fn() }
const mountSearch = () => mount(SearchView, { global: { provide: { [routerKey]: router } } })

const RESULT = {
  customers: [{ id: 7, displayName: 'Anna Müller', firstName: 'Anna', lastName: 'Müller', street: 'Weg', houseNumber: 1, postalCode: '12345', city: 'Stadt', phone: '', email: 'anna@example.de' }],
  articles: [{ id: 3, name: 'Kabel', salesValue: 12.5, purchaseValue: 8, unit: 'm', description: '' }],
  services: [{ id: 4, name: 'Montage', price: 80, unit: 'Std', description: '' }],
  invoices: [{ id: 11, documentNumber: 'RE-2026-007', customerName: 'Anna Müller', invoiceDate: '2026-12-01', dueDate: '2026-12-15', totalPrice: 1234.5, documentStatusId: 2, documentStatusName: 'Gesendet' }],
  offers: [{ id: 12, documentNumber: null, customerName: 'Anna Müller', invoiceDate: '2026-12-01', dueDate: '2026-12-31', totalPrice: 50, documentStatusId: 1, documentStatusName: 'Entwurf' }],
  calculations: [{ id: 13, documentNumber: 'KV-2026-001', customerName: 'Anna Müller', invoiceDate: '2026-12-01', totalPrice: 10, documentStatusId: 1, documentStatusName: 'Entwurf' }]
}

/** Types into the search field and lets the debounce run out. */
async function type(wrapper, text) {
  await wrapper.get('.search-input').setValue(text)
  vi.advanceTimersByTime(300)
  await flushPromises()
}

beforeEach(() => {
  vi.useFakeTimers()
  vi.clearAllMocks()
  searchService.search.mockResolvedValue({ data: RESULT })
})

afterEach(() => {
  vi.useRealTimers()
})

describe('SearchView', () => {
  it('explains itself before the first search', () => {
    expect(mountSearch().get('.initial-state').text()).toContain('Suchbegriff')
  })

  it('searches once the typing pauses, with the trimmed term', async () => {
    const wrapper = mountSearch()
    await wrapper.get('.search-input').setValue('An')
    vi.advanceTimersByTime(200)
    await wrapper.get('.search-input').setValue('  Anna ')
    vi.advanceTimersByTime(299)
    expect(searchService.search).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    await flushPromises()
    expect(searchService.search).toHaveBeenCalledTimes(1)
    expect(searchService.search).toHaveBeenCalledWith('Anna')
  })

  it('shows every kind of result with its count', async () => {
    const wrapper = mountSearch()
    await type(wrapper, 'Anna')
    const headings = wrapper.findAll('.result-section h2').map(heading => heading.text())
    expect(headings).toEqual(['Kunden (1)', 'Artikel (1)', 'Dienstleistungen (1)', 'Rechnungen (1)', 'Angebote (1)', 'Kostenvoranschläge (1)'])
    expect(wrapper.text()).toContain('RE-2026-007')
    expect(wrapper.text()).toContain('AN-12') // a draft offer without a number shows its id
    expect(wrapper.text()).toContain('1.234,50 €')
  })

  it('uses the API due date as the validity date for offers, with no deadline column for estimates', async () => {
    const wrapper = mountSearch()
    await type(wrapper, 'Anna')
    const sections = wrapper.findAll('.result-section')
    expect(sections[3].findAll('td')[3].text()).toBe('15.12.2026')
    expect(sections[4].findAll('td')[3].text()).toBe('31.12.2026')
    expect(sections[5].findAll('td')).toHaveLength(5)
  })

  it('keeps the newest results when an earlier request finishes late', async () => {
    const first = Promise.withResolvers()
    searchService.search.mockReturnValueOnce(first.promise)
    const wrapper = mountSearch()
    await type(wrapper, 'A')
    expect(wrapper.find('.loading').exists()).toBe(true)
    await type(wrapper, 'Anna')
    first.resolve({ data: {} })
    await flushPromises()
    expect(wrapper.findAll('.result-section')).toHaveLength(6)
    expect(wrapper.find('.no-results').exists()).toBe(false)
  })

  it('opens what was found: customer, catalog entry, document', async () => {
    const wrapper = mountSearch()
    await type(wrapper, 'Anna')
    const rows = wrapper.findAll('.clickable-row')
    await rows[0].trigger('click')
    await rows[1].trigger('keydown', { key: 'Enter' })
    await rows[2].trigger('click')
    await rows[3].trigger('keydown', { key: ' ' })
    await rows[4].trigger('click')
    await rows[5].trigger('click')
    expect(router.push.mock.calls.map(call => call[0])).toEqual([
      '/customers/7',
      { path: '/articles-services', query: { article: 3 } },
      { path: '/articles-services', query: { service: 4 } },
      { path: '/invoices', query: { view: 11, type: 'invoice' } },
      { path: '/invoices', query: { view: 12, type: 'offer' } },
      { path: '/invoices', query: { view: 13, type: 'costCalculation' } }
    ])
  })

  it('says when nothing was found', async () => {
    searchService.search.mockResolvedValue({ data: {} })
    const wrapper = mountSearch()
    await type(wrapper, 'xyz')
    expect(wrapper.get('.no-results').text()).toBe('Keine Ergebnisse für „xyz“')
  })

  it('clears the results when the field is emptied, without asking the server', async () => {
    const wrapper = mountSearch()
    await type(wrapper, 'Anna')
    await type(wrapper, '   ')
    expect(searchService.search).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.results').exists()).toBe(false)
    expect(wrapper.find('.initial-state').exists()).toBe(true)
  })

  it('reports a failed search', async () => {
    searchService.search.mockRejectedValue(new Error('Netzwerkfehler'))
    const wrapper = mountSearch()
    await type(wrapper, 'Anna')
    expect(wrapper.get('.error').text()).toBe('Suche fehlgeschlagen: Netzwerkfehler')
    expect(wrapper.find('.loading').exists()).toBe(false)
  })

  it('drops a pending search when it is left', async () => {
    const wrapper = mountSearch()
    await wrapper.get('.search-input').setValue('Anna')
    wrapper.unmount()
    vi.advanceTimersByTime(300)
    expect(searchService.search).not.toHaveBeenCalled()
  })
})
