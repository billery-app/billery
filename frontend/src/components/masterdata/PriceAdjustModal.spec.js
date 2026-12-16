import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import PriceAdjustModal from './PriceAdjustModal.vue'
import articleAPI from '../../services/api/articleService.js'

vi.mock('../../services/api/articleService.js', () => ({
  default: { getArticles: vi.fn(), getServices: vi.fn(), adjustPrices: vi.fn() }
}))

beforeEach(() => {
  vi.clearAllMocks()
  // the DTO fields the API sends: salesPrice of an article, hourlyRate of a service
  articleAPI.getArticles.mockResolvedValue({ data: [{ id: 1, name: 'Kabel', salesPrice: 10 }] })
  articleAPI.getServices.mockResolvedValue({ data: [{ id: 7, name: 'Arbeitsstunde', hourlyRate: 75 }, { id: 8, name: 'Anfahrt', hourlyRate: 30 }] })
  articleAPI.adjustPrices.mockImplementation(request => Promise.resolve({
    data: {
      articles: request.articleIds.map(id => ({ id, name: 'Kabel', before: 10, after: 10.3 })),
      services: request.serviceIds.map(id => ({ id, name: 'x', before: 75, after: 77.25 })),
      applied: request.apply
    }
  }))
})

async function mountModal() {
  const wrapper = mount(PriceAdjustModal)
  await flushPromises()
  return wrapper
}

describe('PriceAdjustModal', () => {
  it('previews the chosen items, then changes exactly what the preview showed', async () => {
    const wrapper = await mountModal()
    expect(wrapper.get('[data-testid="price-apply"]').attributes('disabled')).toBeDefined()
    expect(wrapper.text().replace(/\s/g, '')).toContain('Arbeitsstunde75,00€')

    await wrapper.get('[data-testid="price-services-7"]').setValue(true)
    await wrapper.get('[data-testid="price-percent"]').setValue('3')
    await wrapper.get('[data-testid="price-preview"]').trigger('click')
    await flushPromises()

    expect(articleAPI.adjustPrices).toHaveBeenLastCalledWith({ articleIds: [], serviceIds: [7], percent: 3, rounding: 'CENT', apply: false })
    expect(wrapper.get('[data-testid="price-after"]').text().replace(/\s/g, ' ')).toContain('77,25 €')

    await wrapper.get('[data-testid="price-apply"]').trigger('click')
    await flushPromises()
    expect(vi.mocked(articleAPI.adjustPrices).mock.calls.at(-1)[0].apply).toBe(true)
    expect(wrapper.emitted('applied')).toHaveLength(1)
  })

  it('a change of the selection or the percentage needs a new preview', async () => {
    const wrapper = await mountModal()
    await wrapper.get('[data-testid="price-services-7"]').setValue(true)
    await wrapper.get('[data-testid="price-preview"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="price-percent"]').setValue('5')
    expect(wrapper.get('[data-testid="price-apply"]').attributes('disabled')).toBeDefined()
  })

  it('lowers with a minus, and refuses no selection or a wrong number without calling the server', async () => {
    const wrapper = await mountModal()
    await wrapper.get('[data-testid="price-preview"]').trigger('click')
    expect(wrapper.text()).toContain('mindestens einen Artikel')

    await wrapper.get('[data-testid="price-articles-1"]').setValue(true)
    await wrapper.get('[data-testid="price-percent"]').setValue('drei')
    await wrapper.get('[data-testid="price-preview"]').trigger('click')
    expect(articleAPI.adjustPrices).not.toHaveBeenCalled()

    await wrapper.get('[data-testid="price-percent"]').setValue('-2,5')
    await wrapper.get('[data-testid="price-preview"]').trigger('click')
    await flushPromises()
    expect(vi.mocked(articleAPI.adjustPrices).mock.calls[0][0].percent).toBe(-2.5)
  })
})
