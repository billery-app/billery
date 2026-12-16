import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { ref } from 'vue'
import LastPriceHint from './LastPriceHint.vue'
import { LAST_PRICES } from '../../composables/useLastPrices.ts'

function mountHint(item, prices) {
  return mount(LastPriceHint, {
    props: { item },
    global: { provide: { [LAST_PRICES]: ref(new Map(Object.entries(prices))) } }
  })
}

describe('LastPriceHint', () => {
  it('shows what the customer paid last time and takes that price over', async () => {
    const item = { itemType: 'service', itemId: 7, unitPrice: 75 }
    const wrapper = mountHint(item, { 'service:7': { unitPrice: 65, documentNumber: 'RE-2026-012', documentDate: '2026-11-03' } })
    expect(wrapper.text().replace(/\s/g, ' ')).toContain('65,00 € (RE-2026-012, 03.11.2026)')
    await wrapper.get('[data-testid="last-price-use"]').trigger('click')
    expect(item.unitPrice).toBe(65)
  })

  it('offers no button when the price is already the last one, and nothing for an item without history', () => {
    const same = mountHint({ itemType: 'service', itemId: 7, unitPrice: 65 }, { 'service:7': { unitPrice: 65, documentNumber: 'RE-1', documentDate: '2026-11-03' } })
    expect(same.find('[data-testid="last-price-use"]').exists()).toBe(false)
    expect(mountHint({ itemType: 'article', itemId: 7, unitPrice: 2 }, { 'service:7': { unitPrice: 65 } }).find('[data-testid="last-price"]').exists()).toBe(false)
  })
})
