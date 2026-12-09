import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import RecurringSettings from './RecurringSettings.vue'
import { session } from '../../services/platform/session.js'
import { askConfirm } from '../../composables/useConfirm.ts'

vi.mock('../../composables/useConfirm.ts', () => ({ askConfirm: vi.fn() }))

const plan = (id, extra = {}) => ({
  id,
  sourceInvoiceId: 10 + id,
  sourceNumber: id === 1 ? 'RE-2026-007' : '',
  sourceDate: '2026-12-01',
  customerName: 'Max Kunde',
  intervalMonths: 1,
  startDate: '2027-01-01',
  endDate: null,
  nextDate: '2027-02-01',
  active: true,
  unseenDrafts: 0,
  ...extra
})

async function render(api) {
  const wrapper = mount(RecurringSettings, { props: { api } })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
  vi.clearAllMocks()
})

describe('RecurringSettings (#71)', () => {
  it('lists every plan with its source, interval and next date', async () => {
    const wrapper = await render({ list: vi.fn().mockResolvedValue([plan(1), plan(2, { active: false })]) })

    const rows = wrapper.findAll('[data-testid="recurring-row"]')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('RE-2026-007')
    expect(rows[0].text()).toContain('Max Kunde')
    expect(rows[0].text()).toContain('01.02.2027')
    expect(rows[1].text()).toContain('Entwurf vom 01.12.2026')
    expect(rows[1].text()).toContain('pausiert')
  })

  it('pauses a plan and shows what the server answered', async () => {
    const api = {
      list: vi.fn().mockResolvedValue([plan(1)]),
      update: vi.fn().mockResolvedValue({ ...plan(1), active: false, sourceNumber: '' })
    }
    const wrapper = await render(api)

    await wrapper.get('[data-testid="recurring-toggle"]').trigger('click')
    await flushPromises()

    expect(api.update).toHaveBeenCalledWith(1, { intervalMonths: 1, endDate: null, active: false })
    expect(wrapper.get('[data-testid="recurring-row"]').text()).toContain('RE-2026-007')
    expect(wrapper.get('[data-testid="recurring-toggle"]').text()).toBe('Fortsetzen')
  })

  it('deletes a plan only after the confirmation', async () => {
    const api = { list: vi.fn().mockResolvedValue([plan(1)]), remove: vi.fn().mockResolvedValue() }
    const wrapper = await render(api)
    askConfirm.mockResolvedValueOnce(false)
    await wrapper.get('[data-testid="recurring-delete"]').trigger('click')
    await flushPromises()
    expect(api.remove).not.toHaveBeenCalled()

    askConfirm.mockResolvedValueOnce(true)
    await wrapper.get('[data-testid="recurring-delete"]').trigger('click')
    await flushPromises()
    expect(api.remove).toHaveBeenCalledWith(1)
    expect(wrapper.get('[data-testid="recurring-empty"]').exists()).toBe(true)
  })

  it('shows a reader of a SaaS company the list without controls', async () => {
    session.mode = 'saas'
    session.memberships = [{ tenantId: 5, role: 'READER' }]
    session.activeTenantId = 5
    const wrapper = await render({ list: vi.fn().mockResolvedValue([plan(1)]) })

    expect(wrapper.find('[data-testid="recurring-toggle"]').exists()).toBe(false)
    expect(wrapper.find('select').exists()).toBe(false)
    expect(wrapper.get('[data-testid="recurring-row"]').text()).toContain('monatlich')
  })
})
