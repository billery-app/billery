/**
 * Type selection, archive tabs and filter toolbar of the document list that typing and splitting
 * `InvoicesView` must keep (#39, #84), always through the mounted view. The table
 * is in `invoicesViewTable.spec.ts`; paging, stale answers and links are in `InvoicesView.spec.js`.
 */
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import InvoicesView from './InvoicesView.vue'

const { api } = vi.hoisted(() => ({
  api: { getInvoicePage: vi.fn(), getInvoice: vi.fn() }
}))
vi.mock('../services/api/invoiceService.js', () => ({ default: api }))
vi.mock('../services/api/articleService.js', () => ({
  default: {
    getArticles: vi.fn(() => Promise.resolve({ data: [] })),
    getServices: vi.fn(() => Promise.resolve({ data: [] }))
  }
}))

const YEAR = new Date().getFullYear()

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

/** The filters of the last list request; fails when none was sent. */
function lastQuery(): Record<string, unknown> {
  const call = api.getInvoicePage.mock.calls.at(-1)
  if (!call) throw new Error('The view sent no list request')
  return call[0]
}

const requestCount = () => api.getInvoicePage.mock.calls.length

/** The nth match of a selector; fails with the selector when it is missing. */
function nth(wrapper: VueWrapper, selector: string, index: number) {
  const found = wrapper.findAll(selector)[index]
  if (!found) throw new Error(`No element ${index} for "${selector}"`)
  return found
}

const texts = (wrapper: VueWrapper, selector: string) =>
  wrapper.findAll(selector).map(element => element.text())

const optionValues = (wrapper: VueWrapper, selector: string) =>
  wrapper.findAll<HTMLOptionElement>(`${selector} option`).map(option => option.element.value)

function modalProps(wrapper: VueWrapper, name: string): Record<string, unknown> {
  const modal = wrapper.findComponent({ name })
  if (!modal.exists()) throw new Error(`${name} is not rendered`)
  return modal.props()
}

beforeEach(() => {
  vi.clearAllMocks()
  api.getInvoicePage.mockImplementation(() => Promise.resolve({
    data: { items: [], page: 0, size: 50, total: 0, years: [2024] }
  }))
})

afterEach(() => {
  mounted?.unmount()
  mounted = null
  vi.useRealTimers()
})

describe('document type selection', () => {
  it('keeps buttons, selector, tour hooks and list in step', async () => {
    const wrapper = await mountView()
    const buttons = wrapper.findAll('.doc-type-tabs button')
    expect(buttons.map(button => button.text())).toEqual(texts(wrapper, '#mobile-document-type option'))
    expect(buttons.map(button => button.attributes('data-tour'))).toEqual([
      'doc-tab-invoice', 'doc-tab-offer', 'doc-tab-costCalculation'
    ])
    const picker = wrapper.get<HTMLSelectElement>('[data-testid="mobile-document-type"]')
    expect(picker.attributes('data-tour')).toBe('doc-type-picker')
    expect(wrapper.get('.invoices').attributes('data-tour-active-tab')).toBe('invoice')

    await nth(wrapper, '.doc-type-tabs button', 1).trigger('click')
    await flushPromises()

    expect(picker.element.value).toBe('offer')
    expect(wrapper.get('.invoices').attributes('data-tour-active-tab')).toBe('offer')
    expect(buttons.map(button => button.attributes('aria-pressed'))).toEqual(['false', 'true', 'false'])
    expect(buttons.map(button => button.classes('active'))).toEqual([false, true, false])
    expect(lastQuery()).toMatchObject({ types: [2], page: 0 })

    await picker.setValue('costCalculation')
    await flushPromises()
    expect(buttons.map(button => button.attributes('aria-pressed'))).toEqual(['false', 'false', 'true'])
    expect(wrapper.get('.invoices').attributes('data-tour-active-tab')).toBe('costCalculation')
    expect(lastQuery()).toMatchObject({ types: [3] })
  })

  it('clears the status filter on a switch and keeps year and search', async () => {
    vi.useFakeTimers()
    const wrapper = await mountView('/invoices?year=2024&filter=open')
    await wrapper.get('.search-input').setValue('Muster')
    vi.advanceTimersByTime(300)
    await flushPromises()
    expect(lastQuery()).toMatchObject({ status: 'open', year: 2024, q: 'Muster' })

    await nth(wrapper, '.doc-type-tabs button', 1).trigger('click')
    await flushPromises()

    expect(lastQuery()).toMatchObject({ types: [2], status: '', year: 2024, q: 'Muster' })
    expect(wrapper.get<HTMLSelectElement>('.filter-select').element.value).toBe('')
    expect(wrapper.get<HTMLInputElement>('.search-input').element.value).toBe('Muster')
  })
})

describe('archive tabs and filter toolbar', () => {
  it('switches between active documents and the archive, which has no create button', async () => {
    const wrapper = await mountView()
    expect(texts(wrapper, '.tabs .tab-btn')).toEqual(['Aktiv', 'Archiv'])
    expect(nth(wrapper, '.tabs .tab-btn', 0).classes('active')).toBe(true)
    expect(wrapper.find('[data-tour="document-new"]').exists()).toBe(true)

    await nth(wrapper, '.tabs .tab-btn', 1).trigger('click')
    await flushPromises()
    expect(lastQuery()).toMatchObject({ archived: true })
    expect(nth(wrapper, '.tabs .tab-btn', 0).classes('active')).toBe(false)
    expect(nth(wrapper, '.tabs .tab-btn', 1).classes('active')).toBe(true)
    expect(wrapper.find('[data-tour="document-new"]').exists()).toBe(false)

    await nth(wrapper, '.tabs .tab-btn', 0).trigger('click')
    await flushPromises()
    expect(lastQuery()).toMatchObject({ archived: false })
    expect(wrapper.find('[data-tour="document-new"]').exists()).toBe(true)
  })

  it.each([
    ['invoice', 1, 'Neue Rechnung'],
    ['offer', 2, 'Neues Angebot'],
    ['costCalculation', 3, 'Neuer Kostenvoranschlag']
  ])('opens the empty form for the type of the %s tab', async (tab, documentType, label) => {
    const wrapper = await mountView(`/invoices?type=${tab}`)
    const create = wrapper.get('.filters [data-tour="document-new"]')
    expect(create.text()).toBe(label)
    expect(modalProps(wrapper, 'DocumentModal')).toMatchObject({ visible: false })

    await create.trigger('click')

    expect(modalProps(wrapper, 'DocumentModal')).toMatchObject({ visible: true, documentType, invoice: null })
  })

  it('offers the status filters of the document type with their hint', async () => {
    const wrapper = await mountView()
    expect(wrapper.get('.search-input').attributes()).toMatchObject({ type: 'text', placeholder: 'Suchen...' })
    expect(optionValues(wrapper, '.filter-select')).toEqual([
      '', 'draft', 'sent', 'partiallyPaid', 'open', 'paid', 'overdue', 'dunningDue', 'cancelled'
    ])
    const open = wrapper.get('.filter-select option[value="open"]')
    expect(open.text()).toBe('Offen')
    expect(open.attributes('title')).toBe('Gesendet oder teilweise bezahlt')
    expect(wrapper.get('.filter-select option[value="paid"]').attributes('title')).toBeUndefined()

    await nth(wrapper, '.doc-type-tabs button', 1).trigger('click')
    expect(optionValues(wrapper, '.filter-select')).toEqual(['', 'draft', 'sent', 'accepted', 'rejected', 'expired'])
  })

  it('sends the chosen year as a number and all years as an empty text', async () => {
    const wrapper = await mountView()
    const select = wrapper.get<HTMLSelectElement>('.year-select')
    expect(optionValues(wrapper, '.year-select')).toEqual(['', String(YEAR), '2024'])
    expect(select.element.value).toBe(String(YEAR))

    await select.setValue('2024')
    await flushPromises()
    expect(lastQuery().year).toBe(2024)

    await select.setValue('')
    await flushPromises()
    expect(lastQuery().year).toBe('')
    expect(nth(wrapper, '.year-select option', 0).text()).toBe('Alle Jahre')
  })

  it('sends the search trimmed, but leaves the typed text alone', async () => {
    vi.useFakeTimers()
    const wrapper = await mountView()
    const input = wrapper.get<HTMLInputElement>('.search-input')
    const before = requestCount()

    await input.setValue('  Muster ')
    vi.advanceTimersByTime(299)
    await flushPromises()
    expect(requestCount()).toBe(before)

    vi.advanceTimersByTime(1)
    await flushPromises()
    expect(requestCount()).toBe(before + 1)
    expect(lastQuery().q).toBe('Muster')
    expect(input.element.value).toBe('  Muster ')
  })

  it('waits for the end of an input composition before searching', async () => {
    vi.useFakeTimers()
    const wrapper = await mountView()
    const input = wrapper.get<HTMLInputElement>('.search-input')
    const before = requestCount()

    await input.trigger('compositionstart')
    // not setValue(): it also fires `change`, which ends the composition early
    input.element.value = 'Mü'
    await input.trigger('input')
    vi.advanceTimersByTime(300)
    await flushPromises()
    expect(requestCount()).toBe(before)
    expect(input.element.value).toBe('Mü')

    await input.trigger('compositionend')
    vi.advanceTimersByTime(300)
    await flushPromises()
    expect(requestCount()).toBe(before + 1)
    expect(lastQuery().q).toBe('Mü')
  })
})
