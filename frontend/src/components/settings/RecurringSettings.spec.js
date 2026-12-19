import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import RecurringSettings from './RecurringSettings.vue'
import { session } from '../../services/platform/session.js'
import { askConfirm } from '../../composables/useConfirm.ts'
import { SENT } from '../../utils/documents/documentStatus.ts'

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
  includeServicePeriod: true,
  unseenDrafts: 0,
  ...extra
})

async function render(api, invoicesApi, extraProps = {}) {
  const wrapper = mount(RecurringSettings, {
    props: { api, ...(invoicesApi ? { invoicesApi } : {}), ...extraProps },
    global: { stubs: { RouterLink: RouterLinkStub } }
  })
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
  it('lists every plan with a clickable source link, interval and next date', async () => {
    const wrapper = await render({ list: vi.fn().mockResolvedValue([plan(1), plan(2, { active: false })]) })

    const rows = wrapper.findAll('[data-testid="recurring-row"]')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('RE-2026-007')
    expect(rows[0].text()).toContain('Max Kunde')
    expect(rows[0].text()).toContain('01.02.2027')
    expect(rows[1].text()).toContain('Entwurf vom 01.12.2026')
    expect(rows[1].text()).toContain('pausiert')

    const links = wrapper.findAllComponents(RouterLinkStub)
    expect(links[0].props('to')).toEqual({ path: '/invoices', query: { view: 11 } })
    expect(links[1].props('to')).toEqual({ path: '/invoices', query: { view: 12 } })
  })

  it('opens the setup modal from the settings page and reloads the list after creating a plan', async () => {
    const api = {
      list: vi.fn().mockResolvedValueOnce([]).mockResolvedValueOnce([plan(1)]),
      create: vi.fn().mockResolvedValue({ nextDate: '2027-02-01' })
    }
    const invoicesApi = {
      getInvoicePage: vi.fn().mockResolvedValue({
        data: {
          items: [
            { id: 11, invoiceNumber: 'RE-2026-007', customerName: 'Max Kunde', invoiceDate: '2026-12-01', grossAmount: 119, documentStatusId: SENT }
          ]
        }
      })
    }
    const wrapper = await render(api, invoicesApi)
    expect(wrapper.find('[data-testid="recurring-empty"]').exists()).toBe(true)

    await wrapper.get('[data-testid="recurring-new"]').trigger('click')
    await flushPromises()

    await wrapper.get('[data-testid="recurring-plan"] form').trigger('submit')
    await flushPromises()

    expect(api.create).toHaveBeenCalledWith(expect.objectContaining({ sourceInvoiceId: 11, intervalMonths: 1 }))
    expect(api.list).toHaveBeenCalledTimes(2)
    expect(wrapper.findAll('[data-testid="recurring-row"]')).toHaveLength(1)
  })

  it('pauses a plan and shows what the server answered', async () => {
    const api = {
      list: vi.fn().mockResolvedValue([plan(1)]),
      update: vi.fn().mockResolvedValue({ ...plan(1), active: false, sourceNumber: '' })
    }
    const wrapper = await render(api)

    await wrapper.get('[data-testid="recurring-toggle"]').trigger('click')
    await flushPromises()

    expect(api.update).toHaveBeenCalledWith(1, { intervalMonths: 1, endDate: null, active: false, includeServicePeriod: true })
    expect(wrapper.get('[data-testid="recurring-row"]').text()).toContain('RE-2026-007')
    expect(wrapper.get('[data-testid="recurring-toggle"]').text()).toBe('Fortsetzen')
  })

  it('toggles whether generated drafts include a service period', async () => {
    const api = {
      list: vi.fn().mockResolvedValue([plan(1, { includeServicePeriod: true })]),
      update: vi.fn().mockResolvedValue({ ...plan(1), includeServicePeriod: false })
    }
    const wrapper = await render(api)

    await wrapper.get('[data-testid="recurring-period-toggle"]').setValue(false)
    await flushPromises()

    expect(api.update).toHaveBeenCalledWith(1, { intervalMonths: 1, endDate: null, active: true, includeServicePeriod: false })
    expect(wrapper.get('[data-testid="recurring-row"]').text()).toContain('Nein')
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

    expect(wrapper.find('[data-testid="recurring-new"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="recurring-period-toggle"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="recurring-toggle"]').exists()).toBe(false)
    expect(wrapper.find('select').exists()).toBe(false)
    expect(wrapper.get('[data-testid="recurring-row"]').text()).toContain('monatlich')
  })

  it('opens the setup modal immediately when create is true, unless the user is a SaaS reader', async () => {
    const invoicesApi = { getInvoicePage: vi.fn().mockResolvedValue({ data: { items: [] } }) }
    const writer = await render({ list: vi.fn().mockResolvedValue([]) }, invoicesApi, { create: true })
    expect(writer.find('[data-testid="recurring-plan"]').exists()).toBe(true)

    session.mode = 'saas'
    session.memberships = [{ tenantId: 5, role: 'READER' }]
    session.activeTenantId = 5
    const reader = await render({ list: vi.fn().mockResolvedValue([]) }, invoicesApi, { create: true })
    expect(reader.find('[data-testid="recurring-plan"]').exists()).toBe(false)
    expect(reader.find('[data-testid="recurring-new"]').exists()).toBe(false)
  })
})
