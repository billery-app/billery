import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import RecurringPlanModal from './RecurringPlanModal.vue'

afterEach(() => {
  vi.useRealTimers()
})

describe('RecurringPlanModal (#71)', () => {
  it('presets the first date one interval after the invoice and sets the plan up', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-10T10:00:00'))
    const api = { create: vi.fn().mockResolvedValue({ nextDate: '2027-01-05' }) }
    const wrapper = mount(RecurringPlanModal, { props: { visible: true, invoiceId: 7, invoiceDate: '2026-12-05', api } })

    expect(wrapper.get('[data-testid="recurring-start"]').element.value).toBe('2027-01-05')
    await wrapper.get('[data-testid="recurring-interval"]').setValue('3')
    await wrapper.get('[data-testid="recurring-end"]').setValue('2027-12-31')
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(api.create).toHaveBeenCalledWith({ sourceInvoiceId: 7, intervalMonths: 3, startDate: '2027-01-05', endDate: '2027-12-31' })
    expect(wrapper.emitted('created')).toHaveLength(1)
    expect(wrapper.emitted('update:visible')).toEqual([[false]])
  })

  it('starts today when one interval after the invoice has already passed', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-10T10:00:00'))
    const wrapper = mount(RecurringPlanModal, { props: { visible: true, invoiceId: 7, invoiceDate: '2026-01-15', api: {} } })

    expect(wrapper.get('[data-testid="recurring-start"]').element.value).toBe('2026-12-10')
  })

  it('keeps the dialog open and shows a refusal', async () => {
    const api = { create: vi.fn().mockRejectedValue(new Error('Nur eine Rechnung kann als Serie wiederholt werden (keine Gutschrift).')) }
    const wrapper = mount(RecurringPlanModal, { props: { visible: true, invoiceId: 7, invoiceDate: null, api } })
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toContain('Nur eine Rechnung')
    expect(wrapper.emitted('update:visible')).toBeUndefined()
  })
})
