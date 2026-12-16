import { flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import { useCompanions } from './useCompanions.ts'
import articleAPI from '../services/api/articleService.js'

vi.mock('../services/api/articleService.js', () => ({ default: { getCompanions: vi.fn() } }))

const getCompanions = vi.mocked(articleAPI.getCompanions)

beforeEach(() => {
  vi.clearAllMocks()
  getCompanions.mockResolvedValue({ data: [{ forKey: 'service:7', itemType: 'article', itemId: 3, together: 3, total: 4 }] } as never)
})

describe('useCompanions', () => {
  it('asks once per set of catalog items and forgets them when none is left', async () => {
    const items = ref([{ itemType: 'service', itemId: 7 }, { itemType: 'custom', itemId: 0 }])
    const companions = useCompanions(items)
    await flushPromises()
    expect(getCompanions).toHaveBeenCalledWith(['service:7'])
    expect(companions.value).toHaveLength(1)

    items.value = [...items.value, { itemType: 'custom', itemId: 0 }]
    await flushPromises()
    expect(getCompanions).toHaveBeenCalledTimes(1)

    items.value = []
    await flushPromises()
    expect(companions.value).toEqual([])
  })

  it('leaves only the fixed suggestions when the server fails', async () => {
    getCompanions.mockRejectedValue(new Error('down'))
    const companions = useCompanions(ref([{ itemType: 'article', itemId: 3 }]))
    await flushPromises()
    expect(companions.value).toEqual([])
  })
})
