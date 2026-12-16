import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import UnbilledWorkPanel from './UnbilledWorkPanel.vue'
import unbilledAPI from '../../services/api/unbilledService.ts'
import { askConfirm } from '../../composables/useConfirm.ts'

vi.mock('../../services/api/unbilledService.ts', () => ({
  default: { list: vi.fn(), create: vi.fn(), update: vi.fn(), remove: vi.fn(), startTimer: vi.fn(), stopTimer: vi.fn() }
}))
vi.mock('../../services/api/articleService.js', () => ({
  default: {
    getArticles: vi.fn(() => Promise.resolve({ data: [{ id: 3, name: 'Silikon', salesPrice: 8.9, unit: 'Kartusche', taxRate: 19 }] })),
    getServices: vi.fn(() => Promise.resolve({ data: [{ id: 7, name: 'Arbeitsstunde', hourlyRate: 65, unit: 'Std', taxRate: 19 }] }))
  }
}))
vi.mock('../../composables/useConfirm.ts', () => ({ askConfirm: vi.fn(() => Promise.resolve(true)) }))

let running
let open

beforeEach(() => {
  vi.clearAllMocks()
  running = [{ id: 9, itemName: 'Arbeitsstunde', timerStartedAt: '2026-12-16T09:00:00' }]
  open = [{ id: 4, itemName: 'Silikon', quantity: 3, unit: 'Kartusche', unitPrice: 8.9, workDate: '2026-12-10' }]
  unbilledAPI.list.mockImplementation((customerId, state) => Promise.resolve({ items: state === 'running' ? running : open, page: 0, size: 20, total: state === 'running' ? running.length : open.length }))
})

describe('UnbilledWorkPanel', () => {
  it('shows running timers and open work of the customer', async () => {
    const wrapper = mount(UnbilledWorkPanel, { props: { customerId: 5 } })
    await flushPromises()
    expect(unbilledAPI.list).toHaveBeenCalledWith(5, 'running', 0, 50)
    expect(unbilledAPI.list).toHaveBeenCalledWith(5, 'open', 0, 20)
    expect(wrapper.findAll('[data-testid="timer-running"]')).toHaveLength(1)
    expect(wrapper.get('[data-testid="unbilled-row"]').text()).toContain('Silikon')
  })

  it('starts a timer for a catalog service or a free name, and stops it', async () => {
    const wrapper = mount(UnbilledWorkPanel, { props: { customerId: 5 } })
    await flushPromises()
    expect(wrapper.get('[data-testid="timer-start"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="timer-name"]').setValue('Beratung')
    await wrapper.get('form.timer-start').trigger('submit')
    await flushPromises()
    expect(unbilledAPI.startTimer).toHaveBeenCalledWith(5, null, 'Beratung')

    await wrapper.get('[data-testid="timer-service"]').setValue(7)
    expect(wrapper.find('[data-testid="timer-name"]').exists()).toBe(false)
    await wrapper.get('form.timer-start').trigger('submit')
    await flushPromises()
    expect(unbilledAPI.startTimer).toHaveBeenLastCalledWith(5, 7, null)

    await wrapper.get('[data-testid="timer-stop"]').trigger('click')
    await flushPromises()
    expect(unbilledAPI.stopTimer).toHaveBeenCalledWith(9)
  })

  it('notes work from the catalog and deletes it after asking', async () => {
    unbilledAPI.create.mockResolvedValue({ id: 5 })
    const wrapper = mount(UnbilledWorkPanel, { props: { customerId: 5 } })
    await flushPromises()
    await wrapper.get('[data-testid="unbilled-add"]').trigger('click')
    await wrapper.get('[data-testid="unbilled-catalog"]').setValue('article:3')
    expect(wrapper.get('[data-testid="unbilled-name"]').element.value).toBe('Silikon')
    await wrapper.get('[data-testid="unbilled-form"]').trigger('submit')
    await flushPromises()
    expect(unbilledAPI.create).toHaveBeenCalledWith(expect.objectContaining({ customerId: 5, itemType: 'article', itemId: 3, itemName: 'Silikon', unitPrice: 8.9, unit: 'Kartusche' }))
    expect(wrapper.find('[data-testid="unbilled-form"]').exists()).toBe(false)

    await wrapper.get('[data-testid="unbilled-delete"]').trigger('click')
    await flushPromises()
    expect(askConfirm).toHaveBeenCalled()
    expect(unbilledAPI.remove).toHaveBeenCalledWith(4)
  })
})
