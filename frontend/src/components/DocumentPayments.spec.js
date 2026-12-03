import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import DocumentPayments from './DocumentPayments.vue'

const payments = [
  { id: 1, paymentDate: '2026-03-01', amount: 50, paymentMethod: 'Bar', reference: '', notes: '', reversesPaymentId: null },
  { id: 2, paymentDate: '2026-03-02', amount: 69, paymentMethod: '', reference: 'Ref', notes: '', reversesPaymentId: null },
  { id: 3, paymentDate: '2026-03-03', amount: -50, paymentMethod: 'Bar', reference: '', notes: 'Storno', reversesPaymentId: 1 }
]

describe('DocumentPayments', () => {
  it('shows nothing without payments', () => {
    expect(mount(DocumentPayments, { props: { payments: [] } }).find('[data-testid="document-payments"]').exists()).toBe(false)
  })

  it('strikes through reversed payments and reversals and offers reversing only the others', async () => {
    const wrapper = mount(DocumentPayments, { props: { payments } })
    const rows = wrapper.findAll('tbody tr')
    expect(rows.map(r => r.classes().includes('reversed'))).toEqual([true, false, true])
    expect(rows.map(r => r.find('button').exists())).toEqual([false, true, false])
    expect(rows[1].text()).toContain('69,00')

    await rows[1].find('button').trigger('click')
    expect(wrapper.emitted('reverse')).toEqual([[payments[1]]])
  })

  it('waits while an action runs', () => {
    const wrapper = mount(DocumentPayments, { props: { payments, busy: true } })
    expect(wrapper.find('tbody button').attributes('disabled')).toBeDefined()
  })
})
