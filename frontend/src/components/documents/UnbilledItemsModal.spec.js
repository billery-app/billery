import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import UnbilledItemsModal from './UnbilledItemsModal.vue'
import unbilledAPI from '../../services/api/unbilledService.ts'

vi.mock('../../services/api/unbilledService.ts', () => ({ default: { list: vi.fn() } }))

const row = (id, name) => ({ id, customerId: 5, itemType: 'service', itemId: 7, itemName: name, unit: 'Std', quantity: 0.75, unitPrice: 65, taxRate: 19, workDate: '2026-12-10' })

beforeEach(() => {
  vi.clearAllMocks()
  unbilledAPI.list.mockResolvedValue({ items: [row(1, 'Montage'), row(2, 'Anfahrt'), row(3, 'Silikon')], page: 0, size: 50, total: 3 })
})

describe('UnbilledItemsModal', () => {
  it('offers the open work not on the form yet and takes the ticked rows', async () => {
    const wrapper = mount(UnbilledItemsModal, { props: { customerId: 5, taken: [2] } })
    await flushPromises()
    expect(unbilledAPI.list).toHaveBeenCalledWith(5, 'open', 0, 50)
    const rows = wrapper.findAll('[data-testid="unbilled-take-row"]')
    expect(rows.map(r => r.text())).toEqual([expect.stringContaining('Montage'), expect.stringContaining('Silikon')])

    await rows[1].get('input').setValue(true)
    await wrapper.get('[data-testid="unbilled-take"]').trigger('click')
    expect(wrapper.emitted('take')[0][0].map(r => r.id)).toEqual([3])
  })

  it('selects all with one click', async () => {
    const wrapper = mount(UnbilledItemsModal, { props: { customerId: 5, taken: [] } })
    await flushPromises()
    await wrapper.findAll('.form-actions button')[1].trigger('click')
    await wrapper.get('[data-testid="unbilled-take"]').trigger('click')
    expect(wrapper.emitted('take')[0][0]).toHaveLength(3)
  })
})
