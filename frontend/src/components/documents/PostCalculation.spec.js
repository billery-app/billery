import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../../services/platform/baseService.js'
import PostCalculationPanel from './PostCalculationPanel.vue'
import PostCalculationList from './PostCalculationList.vue'

vi.mock('../../services/platform/baseService.js', () => ({ apiClient: { get: vi.fn() } }))

const range = { from: '2026-01-01', to: '2026-01-31' }
const job = {
  customer: 'Alma Test', planId: 7, planNumber: 'A-7', lastInvoiceDate: range.to,
  planned: 50, invoiced: 120, difference: 70, settled: true, invoiceCount: 1
}

describe('post-calculation', () => {
  beforeEach(() => vi.resetAllMocks())

  it('only requests the selected plan, handles an empty report and reloads on reopening', async () => {
    const wrapper = mount(PostCalculationPanel, { props: { planId: 7 } })
    const panel = wrapper.get('details')
    expect(apiClient.get).not.toHaveBeenCalled()
    apiClient.get.mockResolvedValueOnce({ status: 204 })
    panel.element.open = true
    await panel.trigger('toggle')
    await flushPromises()
    expect(apiClient.get).toHaveBeenCalledWith('/invoices/7/post-calculation', expect.anything())
    expect(wrapper.text()).toContain('keine gültige Rechnung')
    panel.element.open = false
    await panel.trigger('toggle')
    apiClient.get.mockResolvedValueOnce({ data: {
      ...job, missingCosts: 1, lines: [{
        ...job, name: 'Holz', unit: 'm', position: '1.1', invoiceNumber: 'R-8',
        plannedQuantity: 2, invoicedQuantity: 4.5, missingCost: true
      }]
    } })
    panel.element.open = true
    await panel.trigger('toggle')
    await flushPromises()
    expect(wrapper.get('.line').text()).toContain('4,5 m')
    expect(wrapper.findAll('dd')[2].text()).toContain('+70,00')
    expect(wrapper.findAll('dd')[3].text()).toBe('-')
    expect(wrapper.get('.notice').text()).toContain('Einkaufspreis: 1')
    expect(wrapper.get('.line').text()).toContain('R-8')
  })

  it('resets paging on period changes and ignores late replies from the previous period', async () => {
    const wrapper = mount(PostCalculationList, { props: { range } })
    expect(apiClient.get).not.toHaveBeenCalled()
    apiClient.get.mockResolvedValueOnce({ data: { items: [job], hasMore: true } })
    await wrapper.get('button').trigger('click')
    await flushPromises()
    expect(wrapper.get('.job').text()).toContain(job.customer)
    const delayed = Promise.withResolvers()
    apiClient.get.mockReturnValueOnce(delayed.promise)
    await wrapper.findAll('.pager button')[1].trigger('click')
    const options = apiClient.get.mock.calls[1][1]
    expect(options.params.page).toBe(1)
    const feb = { from: '2026-02-01', to: '2026-02-28' }
    apiClient.get.mockResolvedValueOnce({ data: { items: [], hasMore: false } })
    await wrapper.setProps({ range: feb })
    await flushPromises()
    expect(options.signal.aborted).toBe(true)
    expect(apiClient.get).toHaveBeenLastCalledWith('/invoices/post-calculations', expect.objectContaining({
      params: { ...feb, page: 0 }
    }))
    delayed.resolve({ data: { items: [job], hasMore: true } })
    await flushPromises()
    expect(wrapper.text()).toContain('Keine abgerechneten Aufträge')
    expect(wrapper.find('.job').exists()).toBe(false)
    expect(wrapper.find('.pager').exists()).toBe(false)
  })

  it('distinguishes a failed request from a period without jobs', async () => {
    const wrapper = mount(PostCalculationList, { props: { range } })
    apiClient.get.mockRejectedValueOnce(new Error('Offline'))
    await wrapper.get('button').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('Offline')
    expect(wrapper.text()).not.toContain('Keine abgerechneten Aufträge')
  })
})
