import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

vi.mock('../../services/api/ownerService.js', () => ({
  default: {
    createOwner: vi.fn(owner => Promise.resolve({ data: { id: 1, ...owner } })),
    updateOwner: vi.fn((id, owner) => Promise.resolve({ data: owner }))
  }
}))

import ownerAPI from '../../services/api/ownerService.js'
import OwnerModal from './OwnerModal.vue'

/** The company defaults of the customer presets (#142): payment term and Skonto. */
const fromApi = {
  id: 3,
  firstName: 'Erika',
  lastName: 'Muster',
  companyName: 'Muster GmbH',
  houseNumber: 1,
  smallBusiness: false,
  paymentTermDays: 14,
  cashDiscountPercent: 2,
  cashDiscountDays: 7
}

/**
 * The element behind a selector, after asserting that it is there: a missing field fails as an
 * assertion naming the selector, never as an error of the test itself.
 */
function present(wrapper, selector) {
  expect(wrapper.find(selector).exists(), selector).toBe(true)
  return wrapper.find(selector)
}

/** The body of the one update call, after asserting that the form sent it. */
function sentOwner() {
  expect(ownerAPI.updateOwner, 'updateOwner').toHaveBeenCalledTimes(1)
  return ownerAPI.updateOwner.mock.calls[0][1]
}

async function openForm(owner) {
  const wrapper = mount(OwnerModal, { props: { visible: false, owner } })
  await wrapper.setProps({ visible: true })
  await flushPromises()
  return wrapper
}

describe('OwnerModal — default payment term and Skonto', () => {
  beforeEach(() => vi.clearAllMocks())

  it('shows the defaults of the company and sends changed ones', async () => {
    const wrapper = await openForm(fromApi)

    expect(present(wrapper, '#owner-paymentTermDays').element.value).toBe('14')
    expect(present(wrapper, '#owner-cashDiscountPercent').element.value).toBe('2')
    expect(present(wrapper, '#owner-cashDiscountDays').element.value).toBe('7')

    await present(wrapper, '#owner-paymentTermDays').setValue('30')
    await present(wrapper, '#owner-cashDiscountPercent').setValue('3')
    await present(wrapper, '#owner-cashDiscountDays').setValue('10')
    await present(wrapper, 'form').trigger('submit')
    await flushPromises()

    const sent = sentOwner()
    expect(Number(sent.paymentTermDays)).toBe(30)
    expect(Number(sent.cashDiscountPercent)).toBe(3)
    expect(Number(sent.cashDiscountDays)).toBe(10)
  })

  it('sends defaults left empty as null: no payment term, no Skonto', async () => {
    const wrapper = await openForm(fromApi)

    await present(wrapper, '#owner-paymentTermDays').setValue('')
    await present(wrapper, '#owner-cashDiscountPercent').setValue('')
    await present(wrapper, '#owner-cashDiscountDays').setValue('')
    await present(wrapper, 'form').trigger('submit')
    await flushPromises()

    const sent = sentOwner()
    expect(sent.paymentTermDays ?? null).toBeNull()
    expect(sent.cashDiscountPercent ?? null).toBeNull()
    expect(sent.cashDiscountDays ?? null).toBeNull()
  })
})
