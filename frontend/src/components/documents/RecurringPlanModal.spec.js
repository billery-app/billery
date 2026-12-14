import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import RecurringPlanModal from './RecurringPlanModal.vue'
import { CANCELLED, SENT } from '../../utils/documents/documentStatus.ts'

afterEach(() => {
  vi.useRealTimers()
})

const mountModal = (props) =>
  mount(RecurringPlanModal, { props, global: { stubs: { RouterLink: RouterLinkStub } } })

describe('RecurringPlanModal (#71)', () => {
  it.each([
    ['2027-01-31', '2027-02-28'], ['2028-01-31', '2028-02-29'], ['2027-03-31', '2027-04-30']
  ])('clamps the first monthly date after %s to %s', (invoiceDate, expected) => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-10T10:00:00'))
    const wrapper = mountModal({ visible: true, invoiceId: 7, invoiceDate, api: {} })
    expect(wrapper.get('[data-testid="recurring-start"]').element.value).toBe(expected)
    wrapper.unmount()
  })

  it('presets the first date one interval after the invoice and sets the plan up', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-10T10:00:00'))
    const api = { create: vi.fn().mockResolvedValue({ nextDate: '2027-01-05' }) }
    const wrapper = mountModal({ visible: true, invoiceId: 7, invoiceDate: '2026-12-05', api })

    expect(wrapper.get('[data-testid="recurring-start"]').element.value).toBe('2027-01-05')
    await wrapper.get('[data-testid="recurring-interval"]').setValue('3')
    await wrapper.get('[data-testid="recurring-end"]').setValue('2027-12-31')
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(api.create).toHaveBeenCalledWith({
      sourceInvoiceId: 7,
      intervalMonths: 3,
      startDate: '2027-01-05',
      endDate: '2027-12-31',
      includeServicePeriod: true
    })
    expect(wrapper.emitted('created')).toHaveLength(1)
    expect(wrapper.emitted('update:visible')).toEqual([[false]])
  })

  it('starts today when one interval after the invoice has already passed', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-10T10:00:00'))
    const wrapper = mountModal({ visible: true, invoiceId: 7, invoiceDate: '2026-01-15', api: {} })

    expect(wrapper.get('[data-testid="recurring-start"]').element.value).toBe('2026-12-10')
  })

  it('keeps the dialog open and shows a refusal', async () => {
    const api = { create: vi.fn().mockRejectedValue(new Error('Nur eine Rechnung kann als Serie wiederholt werden (keine Gutschrift).')) }
    const wrapper = mountModal({ visible: true, invoiceId: 7, invoiceDate: null, api })
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toContain('Nur eine Rechnung')
    expect(wrapper.emitted('update:visible')).toBeUndefined()
  })

  it('loads non-cancelled invoices when opened without an invoiceId and creates a plan for the selected one', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-10T10:00:00'))
    const invoicesApi = {
      getInvoicePage: vi.fn().mockResolvedValue({
        data: {
          items: [
            { id: 10, invoiceNumber: 'RE-2026-010', customerName: 'Alpha GmbH', invoiceDate: '2026-12-01', grossAmount: 119, documentStatusId: SENT },
            { id: 13, invoiceNumber: 'TR-2026-001', documentStatusId: SENT, billingKind: 'ADVANCE' },
            { id: 11, invoiceNumber: 'RE-2026-011', customerName: 'Storno AG', invoiceDate: '2026-12-02', grossAmount: 200, documentStatusId: CANCELLED },
            { id: 12, invoiceNumber: 'RE-2026-012', customerName: 'Beta KG', invoiceDate: '2026-12-08', grossAmount: 500, documentStatusId: SENT }
          ]
        }
      })
    }
    const api = { create: vi.fn().mockResolvedValue({ nextDate: '2027-01-08' }) }
    const wrapper = mountModal({ visible: true, api, invoicesApi })
    await flushPromises()

    const options = wrapper.findAll('[data-testid="recurring-source"] option')
    expect(options).toHaveLength(2)
    expect(options.map(o => o.text())).toEqual([
      expect.stringContaining('RE-2026-010'),
      expect.stringContaining('RE-2026-012')
    ])
    expect(wrapper.get('[data-testid="recurring-start"]').element.value).toBe('2027-01-01')

    await wrapper.get('[data-testid="recurring-source"]').setValue('12')
    expect(wrapper.get('[data-testid="recurring-start"]').element.value).toBe('2027-01-08')

    await wrapper.get('[data-testid="recurring-period"]').setValue(false)
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(api.create).toHaveBeenCalledWith({
      sourceInvoiceId: 12,
      intervalMonths: 1,
      startDate: '2027-01-08',
      endDate: undefined,
      includeServicePeriod: false
    })
    expect(wrapper.emitted('created')).toHaveLength(1)
  })

  it('filters the invoice picker via the search input', async () => {
    vi.useFakeTimers()
    const invoicesApi = {
      getInvoicePage: vi.fn().mockResolvedValue({
        data: {
          items: [
            { id: 10, invoiceNumber: 'RE-2026-010', customerName: 'Alpha GmbH', invoiceDate: '2026-12-01', grossAmount: 119, documentStatusId: SENT }
          ]
        }
      })
    }
    const wrapper = mountModal({ visible: true, api: {}, invoicesApi })
    await flushPromises()

    await wrapper.get('[data-testid="recurring-source-search"]').setValue('Beta')
    await vi.advanceTimersByTimeAsync(250)
    await flushPromises()

    expect(invoicesApi.getInvoicePage).toHaveBeenLastCalledWith(expect.objectContaining({ q: 'Beta' }))
  })

  it('offers to create an invoice first when none exist yet', async () => {
    const invoicesApi = { getInvoicePage: vi.fn().mockResolvedValue({ data: { items: [] } }) }
    const wrapper = mountModal({ visible: true, api: {}, invoicesApi })
    await flushPromises()

    expect(wrapper.find('[data-testid="recurring-no-invoices"]').exists()).toBe(true)
    const link = wrapper.getComponent(RouterLinkStub)
    expect(link.props('to')).toBe('/invoices?create=true')
  })
})
