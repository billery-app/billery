import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import DocumentLineSources from './DocumentLineSources.vue'
import packageAPI from '../../services/api/packageService.ts'

vi.mock('../../services/api/packageService.ts', () => ({ default: { list: vi.fn() } }))

const tapJob = {
  id: 4,
  name: 'Wasserhahn tauschen',
  lines: [{
    itemType: 'service', itemId: 7, quantity: 1.5, itemName: 'Montage', unit: 'Std', catalogPrice: 65, taxRate: 19,
    children: [{ itemType: 'custom', note: 'inkl. Anfahrt', children: [] }]
  }]
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(packageAPI.list).mockResolvedValue({ items: [tapJob], hasNext: false })
})

describe('DocumentLineSources', () => {
  it('inserts a package as ordinary lines and closes its dialog', async () => {
    const wrapper = mount(DocumentLineSources, { props: { customerId: '', invoice: false, taken: [] }, attachTo: document.body })
    expect(wrapper.get('[data-testid="earlier-open"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-testid="unbilled-open"]').exists()).toBe(false)

    await wrapper.get('[data-testid="package-open"]').trigger('click')
    await flushPromises()
    expect(packageAPI.list).toHaveBeenCalledWith(0, '')
    await wrapper.get('[data-testid="package-take"]').trigger('click')

    const [lines] = wrapper.emitted<[Array<Record<string, unknown>>]>('add')?.[0] ?? [[]]
    expect(lines).toHaveLength(1)
    expect(lines[0]).toMatchObject({ itemType: 'service', itemId: 7, quantity: 1.5, unitPrice: 65 })
    expect(lines[0]).not.toHaveProperty('packageId')
    expect(wrapper.find('[data-testid="package-take"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('offers unbilled work only on invoices with a customer', () => {
    const wrapper = mount(DocumentLineSources, { props: { customerId: 5, invoice: true, taken: [] } })
    expect(wrapper.get('[data-testid="unbilled-open"]').attributes('disabled')).toBeUndefined()
    expect(wrapper.get('[data-testid="earlier-open"]').attributes('disabled')).toBeUndefined()
  })
})
