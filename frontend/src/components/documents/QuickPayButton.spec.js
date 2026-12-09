import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import QuickPayButton from './QuickPayButton.vue'
import invoiceAPI from '../../services/api/invoiceService.js'
import { dismissToast, runToastAction, toasts } from '../../composables/useToast.ts'
import { localToday } from '../../utils/dates.ts'
import { PAID, PARTIALLY_PAID, SENT } from '../../utils/documents/documentStatus.ts'
import { paymentChanges } from '../../utils/documents/paymentEvents.ts'

vi.mock('../../services/api/invoiceService.js', () => ({
  default: { recordFullPayment: vi.fn(), reversePayment: vi.fn() }
}))

const open = { id: 7, invoiceNumber: 'RE-2026-007', documentTypeId: 1, documentStatusId: SENT, grossAmount: 119, paidAmount: 0 }

beforeEach(() => {
  invoiceAPI.recordFullPayment.mockResolvedValue({ data: { id: 41, amount: 119 } })
  invoiceAPI.reversePayment.mockResolvedValue({ data: { id: 42, amount: -119 } })
})

afterEach(() => {
  toasts.splice(0).forEach(toast => dismissToast(toast.id))
  vi.clearAllMocks()
})

describe('QuickPayButton', () => {
  it.each([
    ['an open invoice', open, true],
    ['a partly paid invoice', { ...open, documentStatusId: PARTIALLY_PAID }, true],
    ['a paid invoice', { ...open, documentStatusId: PAID }, false],
    ['an archived invoice', { ...open, archived: true }, false],
    ['an offer', { ...open, documentTypeId: 2 }, false]
  ])('is shown for %s: %s', (_, invoice, shown) => {
    const wrapper = mount(QuickPayButton, { props: { invoice } })
    expect(wrapper.find('[data-testid="quick-pay"]').exists()).toBe(shown)
  })

  it('pays the open amount with today, reports it and offers undo, without opening the row', async () => {
    const rowClick = vi.fn()
    const wrapper = mount({
      components: { QuickPayButton },
      template: '<div @click="rowClick"><QuickPayButton :invoice="invoice" @changed="changed" /></div>',
      setup: () => ({ invoice: open, rowClick, changed: vi.fn() })
    })
    await wrapper.find('[data-testid="quick-pay"]').trigger('click')
    await flushPromises()

    expect(invoiceAPI.recordFullPayment).toHaveBeenCalledWith(7, localToday())
    expect(rowClick).not.toHaveBeenCalled()
    expect(toasts).toHaveLength(1)
    expect(toasts[0].message).toContain('RE-2026-007')
    expect(toasts[0].message).toContain('119,00')
    expect(toasts[0].kind).toBe('success')

    await runToastAction(toasts[0].id)
    await flushPromises()
    expect(invoiceAPI.reversePayment).toHaveBeenCalledWith(7, 41)
    expect(toasts.at(-1).message).toContain('storniert')
  })

  it('emits changed after paying and after undoing', async () => {
    const wrapper = mount(QuickPayButton, { props: { invoice: open } })
    await wrapper.find('[data-testid="quick-pay"]').trigger('click')
    await flushPromises()
    await runToastAction(toasts[0].id)
    await flushPromises()
    expect(wrapper.emitted('changed')).toHaveLength(2)
  })

  it('reports a refusal as an error toast and emits nothing', async () => {
    invoiceAPI.recordFullPayment.mockRejectedValue(new Error('Die Rechnung ist nicht offen.'))
    const wrapper = mount(QuickPayButton, { props: { invoice: open } })
    await wrapper.find('[data-testid="quick-pay"]').trigger('click')
    await flushPromises()
    expect(toasts[0].kind).toBe('error')
    expect(toasts[0].message).toContain('Die Rechnung ist nicht offen.')
    expect(wrapper.emitted('changed')).toBeUndefined()
  })
  it('tells the app about the undo even when its row is gone by then', async () => {
    const wrapper = mount(QuickPayButton, { props: { invoice: open } })
    await wrapper.find('[data-testid="quick-pay"]').trigger('click')
    await flushPromises()
    const before = paymentChanges.value
    wrapper.unmount() // the overdue card dropped the paid row
    await runToastAction(toasts[0].id)
    await flushPromises()
    expect(invoiceAPI.reversePayment).toHaveBeenCalledWith(7, 41)
    expect(paymentChanges.value).toBe(before + 1)
  })
})
