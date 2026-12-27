import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../../services/platform/baseService.js'
import OfferBilling from './OfferBilling.vue'
import { session } from '../../services/platform/session.js'
import { t } from '../../i18n/index.js'

vi.mock('../../services/platform/baseService.js', () => ({
  apiClient: { get: vi.fn(), post: vi.fn() }
}))

async function open(overrides = {}) {
  const offer = { id: 8, items: [{ itemName: 'Fahrt' }, { itemName: 'Montage' }], taxTreatment: 'STANDARD' }
  apiClient.get.mockResolvedValue({ data: { revision: 'r1', available: [2], remainingNet: 50, total: 1, ...overrides } })
  const wrapper = mount(OfferBilling, { props: { offer } })
  await flushPromises()
  return wrapper
}

describe('billing an accepted offer', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    apiClient.post.mockResolvedValue({ data: { id: 14 } })
  })

  it('reserves the same draft on a retry after a network failure', async () => {
    const wrapper = await open()
    await wrapper.get('button').trigger('click')
    await wrapper.get('select').setValue('fixed')
    await wrapper.get('[data-testid="billing-amount"]').setValue('25')
    apiClient.post.mockRejectedValueOnce(new Error('Offline'))
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toBe('Offline')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const first = apiClient.post.mock.calls[0][1]
    expect(first).toMatchObject({ kind: 'ADVANCE', amount: 25, revision: 'r1', requestId: expect.any(String) })
    expect(apiClient.post).toHaveBeenLastCalledWith('/invoices/8/billing', first)
    expect(wrapper.emitted('open')).toEqual([[14]])
  })

  it('blocks settlement on an unpaid advance but allows separate completed work', async () => {
    const wrapper = await open({ openAdvances: true })
    await wrapper.get('button').trigger('click')
    await wrapper.get('select').setValue('FINAL')
    expect(wrapper.get('[type="submit"]').attributes('disabled')).toBeDefined()
    await wrapper.get('select').setValue('PARTIAL')
    expect(wrapper.text()).not.toContain('Fahrt')
    await wrapper.get('input[type="checkbox"]').setValue(true)
    await wrapper.get('form').trigger('submit')
    expect(apiClient.post).toHaveBeenCalledWith('/invoices/8/billing', expect.objectContaining({ kind: 'PARTIAL', positions: [2] }))
  })

  it('preselects only the remaining work, and can replace it with an extra', async () => {
    const wrapper = await open()
    await wrapper.get('button').trigger('click')
    await wrapper.get('select').setValue('FINAL')
    const line = wrapper.get('input[type="checkbox"]')
    expect(line.element.checked).toBe(true)
    await line.setValue(false)
    await wrapper.get('form button').trigger('click')
    await wrapper.get('.extra input').setValue('Nacharbeit')
    await wrapper.get('.extra [type="number"]').setValue('15')
    await wrapper.get('form').trigger('submit')
    expect(apiClient.post.mock.calls[0][1]).toMatchObject({ kind: 'FINAL', positions: [], extras: [{ name: 'Nacharbeit', net: 15, rate: 19 }] })
  })
})

describe('billing an accepted offer per SaaS role', () => {
  beforeEach(() => vi.clearAllMocks())
  afterEach(() => {
    session.mode = 'selfhost'
    session.memberships = []
    session.activeTenantId = null
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['BOOKKEEPER', true],
    ['ACCOUNTANT', false],
    ['READER', false]
  ])('offers %s to bill the offer only when the role may write (%s)', async (role, writes) => {
    session.mode = 'saas'
    session.memberships = [{ tenantId: 1, tenantName: 'Eins', role }]
    session.activeTenantId = 1
    const wrapper = await open()

    expect(wrapper.find('.billing').exists()).toBe(true)
    const start = wrapper.findAll('button').filter(button => button.text() === t('billing.start'))
    expect(start).toHaveLength(writes ? 1 : 0)
  })
})
