import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import EarlierItemsModal from './EarlierItemsModal.vue'
import customerAPI from '../../services/api/customerService.js'

vi.mock('../../services/api/customerService.js', () => ({ default: { getItems: vi.fn() } }))

const line = (n, more = {}) => ({ documentId: n, documentNumber: `RE-${n}`, documentDate: '2026-11-03', itemType: 'service', itemId: 7,
  itemName: `Position ${n}`, unit: 'Std', quantity: 1, unitPrice: 65, taxRate: 19, ...more })

beforeEach(() => {
  vi.clearAllMocks()
  customerAPI.getItems.mockImplementation((id, { page }) => Promise.resolve({
    data: { items: page === 0 ? [line(1), line(2)] : [line(3)], page, size: 20, total: 3 }
  }))
})
afterEach(() => vi.useRealTimers())

describe('EarlierItemsModal', () => {
  it('lists the customer\'s earlier lines a page at a time and takes the ticked ones over', async () => {
    const wrapper = mount(EarlierItemsModal, { props: { customerId: 5 } })
    await flushPromises()
    expect(customerAPI.getItems).toHaveBeenCalledWith(5, { q: '', page: 0, size: 20 })
    expect(wrapper.findAll('[data-testid="earlier-line"]')).toHaveLength(2)

    await wrapper.get('[data-testid="earlier-more"]').trigger('click')
    await flushPromises()
    expect(wrapper.findAll('[data-testid="earlier-line"]')).toHaveLength(3)
    expect(wrapper.find('[data-testid="earlier-more"]').exists()).toBe(false)

    const boxes = wrapper.findAll('[data-testid="earlier-line"] input')
    await boxes[2].setValue(true)
    await boxes[0].setValue(true)
    await wrapper.get('[data-testid="earlier-take"]').trigger('click')
    expect(wrapper.emitted('take')[0][0].map(l => l.itemName)).toEqual(['Position 1', 'Position 3'])
  })

  it('searches after typing pauses', async () => {
    vi.useFakeTimers()
    const wrapper = mount(EarlierItemsModal, { props: { customerId: 5 } })
    await flushPromises()
    await wrapper.get('[data-testid="earlier-search"]').setValue('kab')
    vi.advanceTimersByTime(300)
    await flushPromises()
    expect(customerAPI.getItems).toHaveBeenLastCalledWith(5, { q: 'kab', page: 0, size: 20 })
  })
})
