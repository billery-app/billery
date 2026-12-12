import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { routerKey } from 'vue-router'
import SpotlightSearch from './SpotlightSearch.vue'
import searchService from '../../services/api/searchService.js'

vi.mock('../../services/api/searchService.js', () => ({ default: { search: vi.fn() } }))

const router = { push: vi.fn() }

/** Six customers (only five are shown), one of each other kind. */
const RESULT = {
  customers: Array.from({ length: 6 }, (_, i) => ({ id: i + 1, displayName: `Kunde ${i + 1}`, firstName: 'Kunde', lastName: `${i + 1}`, email: '' })),
  articles: [{ id: 30, name: 'Kabel', salesValue: 12.5 }],
  services: [{ id: 40, name: 'Montage', price: 80, unit: 'Std' }],
  invoices: [{ id: 11, documentNumber: 'RE-2026-007', customerName: 'Anna', totalPrice: 100 }],
  offers: [{ id: 12, documentNumber: null, customerName: 'Anna', totalPrice: 50 }],
  calculations: [{ id: 13, documentNumber: 'KV-2026-001', customerName: 'Anna', totalPrice: 10 }]
}

function mountSpotlight(isOpen = true) {
  return mount(SpotlightSearch, { props: { isOpen }, global: { provide: { [routerKey]: router }, stubs: { teleport: true } } })
}

/** Types into the field and lets the debounce (150 ms) and the request finish. */
async function type(wrapper, text) {
  await wrapper.get('.spotlight-input').setValue(text)
  vi.advanceTimersByTime(150)
  await flushPromises()
}

const key = (wrapper, name) => wrapper.get('.spotlight-input').trigger('keydown', { key: name })
const active = wrapper => wrapper.get('.result-item.active .result-name').text()

beforeEach(() => {
  vi.useFakeTimers()
  vi.clearAllMocks()
  searchService.search.mockResolvedValue({ data: RESULT })
})

afterEach(() => {
  vi.useRealTimers()
})

describe('SpotlightSearch', () => {
  it('is hidden while closed', () => {
    expect(mountSpotlight(false).find('.spotlight-overlay').exists()).toBe(false)
  })

  it('asks for two characters before it searches', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'a')
    expect(searchService.search).not.toHaveBeenCalled()
    expect(wrapper.get('.spotlight-hint').text()).toBe('Geben Sie mindestens 2 Zeichen ein')
    await type(wrapper, ' an ')
    expect(searchService.search).toHaveBeenCalledWith('an')
  })

  it('shows at most five hits per kind', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    expect(wrapper.findAll('.result-item')).toHaveLength(10)
    expect(wrapper.text()).toContain('Kunde 5')
    expect(wrapper.text()).not.toContain('Kunde 6')
    expect(wrapper.text()).toContain('AN-12') // a draft offer without a number shows its id
  })

  it('walks through all kinds with the arrow keys, within the list', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    await key(wrapper, 'ArrowUp')
    expect(wrapper.find('.result-item.active').exists()).toBe(false)
    for (let i = 0; i < 6; i++) await key(wrapper, 'ArrowDown')
    expect(active(wrapper)).toBe('Kabel') // after the five customers
    for (let i = 0; i < 20; i++) await key(wrapper, 'ArrowDown')
    expect(active(wrapper)).toBe('KV-2026-001') // stops at the last hit
    await key(wrapper, 'ArrowUp')
    expect(active(wrapper)).toBe('AN-12')
  })

  it('opens the chosen hit with Enter and closes', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    await key(wrapper, 'Enter') // nothing chosen yet: nothing happens
    expect(router.push).not.toHaveBeenCalled()
    for (let i = 0; i < 7; i++) await key(wrapper, 'ArrowDown')
    await key(wrapper, 'Enter')
    expect(router.push).toHaveBeenCalledWith('/articles-services?service=40')
    expect(wrapper.emitted('close')).toHaveLength(1)
  })

  it('opens documents in their view on their tab, never straight into editing', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    const items = wrapper.findAll('.result-item')
    await items[7].trigger('click')
    await items[8].trigger('click')
    await items[9].trigger('click')
    expect(router.push.mock.calls.map(call => call[0])).toEqual([
      { path: '/invoices', query: { view: 11, type: 'invoice' } },
      { path: '/invoices', query: { view: 12, type: 'offer' } },
      { path: '/invoices', query: { view: 13, type: 'costCalculation' } }
    ])
    for (let i = 0; i < 9; i++) await key(wrapper, 'ArrowDown')
    await key(wrapper, 'Enter')
    expect(router.push).toHaveBeenLastCalledWith({ path: '/invoices', query: { view: 12, type: 'offer' } })
  })

  it('opens customers and articles by click; the mouse moves the selection', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    const items = wrapper.findAll('.result-item')
    await items[5].trigger('mouseenter')
    expect(active(wrapper)).toBe('Kabel')
    await items[0].trigger('click')
    await items[5].trigger('click')
    expect(router.push.mock.calls.map(call => call[0])).toEqual(['/customers/1', '/articles-services?article=30'])
  })

  it('says when nothing was found and when the search failed', async () => {
    searchService.search.mockResolvedValueOnce({ data: {} })
    const wrapper = mountSpotlight()
    await type(wrapper, 'xyz')
    expect(wrapper.get('.spotlight-empty').text()).toBe('Keine Ergebnisse für „xyz“')
    searchService.search.mockRejectedValueOnce(new Error('Netzwerkfehler'))
    await type(wrapper, 'xyzz')
    expect(wrapper.get('.spotlight-error').text()).toBe('Suche fehlgeschlagen: Netzwerkfehler')
  })

  it('closes on Escape and a click beside it, and starts empty when opened again', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    await key(wrapper, 'Escape')
    await wrapper.get('.spotlight-overlay').trigger('click')
    expect(wrapper.emitted('close')).toHaveLength(2)
    await wrapper.setProps({ isOpen: false })
    await wrapper.setProps({ isOpen: true })
    expect(wrapper.get('.spotlight-input').element.value).toBe('')
    expect(wrapper.findAll('.result-item')).toHaveLength(0)
  })

  it('ignores a late failure after the overlay has closed and reopened', async () => {
    const first = Promise.withResolvers()
    searchService.search.mockReturnValueOnce(first.promise)
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    await wrapper.setProps({ isOpen: false })
    await wrapper.setProps({ isOpen: true })
    first.reject(new Error('Netzwerkfehler'))
    await flushPromises()
    expect(wrapper.find('.spotlight-loading').exists()).toBe(false)
    expect(wrapper.find('.spotlight-error').exists()).toBe(false)
    expect(wrapper.get('.spotlight-hint').text()).toContain('mindestens 2 Zeichen')
  })

  it('resets the selection when a new query starts', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    await key(wrapper, 'ArrowDown')
    await wrapper.get('.spotlight-input').setValue('anna')
    await key(wrapper, 'Enter')
    expect(router.push).not.toHaveBeenCalled()
  })

  it('clears the field with its button', async () => {
    const wrapper = mountSpotlight()
    await type(wrapper, 'an')
    await wrapper.get('.clear-btn').trigger('click')
    expect(wrapper.get('.spotlight-input').element.value).toBe('')
    expect(wrapper.find('.clear-btn').exists()).toBe(false)
  })
})
