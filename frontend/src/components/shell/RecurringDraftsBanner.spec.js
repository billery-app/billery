import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import RecurringDraftsBanner from './RecurringDraftsBanner.vue'
import { session } from '../../services/platform/session.js'

async function render(api) {
  const wrapper = mount(RecurringDraftsBanner, { props: { api }, global: { stubs: { RouterLink: RouterLinkStub } } })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  session.status = 'ready'
})

afterEach(() => {
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
})

describe('RecurringDraftsBanner (#71)', () => {
  it('counts the unseen drafts of all plans and links to the drafts', async () => {
    const api = { list: vi.fn().mockResolvedValue([{ unseenDrafts: 2 }, { unseenDrafts: 1 }]), markSeen: vi.fn().mockResolvedValue() }
    const wrapper = await render(api)

    expect(wrapper.get('[data-testid="recurring-banner"]').text()).toContain('3 neue Rechnungsentwürfe aus Serien')
    expect(wrapper.getComponent(RouterLinkStub).props('to')).toEqual({ path: '/invoices', query: { type: 'invoice', filter: 'draft' } })
  })

  it('marks the drafts as seen when dismissed', async () => {
    const api = { list: vi.fn().mockResolvedValue([{ unseenDrafts: 1 }]), markSeen: vi.fn().mockResolvedValue() }
    const wrapper = await render(api)
    expect(wrapper.text()).toContain('1 neuer Rechnungsentwurf aus einer Serie')

    await wrapper.get('[data-testid="recurring-banner-dismiss"]').trigger('click')
    await flushPromises()

    expect(api.markSeen).toHaveBeenCalledOnce()
    expect(wrapper.find('[data-testid="recurring-banner"]').exists()).toBe(false)
  })

  it('shows nothing without unseen drafts, and never asks for a reader', async () => {
    const empty = await render({ list: vi.fn().mockResolvedValue([{ unseenDrafts: 0 }]) })
    expect(empty.find('[data-testid="recurring-banner"]').exists()).toBe(false)

    session.mode = 'saas'
    session.memberships = [{ tenantId: 5, role: 'READER' }]
    session.activeTenantId = 5
    const api = { list: vi.fn() }
    await render(api)
    expect(api.list).not.toHaveBeenCalled()
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['BOOKKEEPER', true],
    ['ACCOUNTANT', false],
    ['READER', false]
  ])('asks for the drafts of SaaS %s only when the role may write (%s)', async (role, asks) => {
    session.mode = 'saas'
    session.memberships = [{ tenantId: 5, role }]
    session.activeTenantId = 5
    const api = { list: vi.fn().mockResolvedValue([{ unseenDrafts: 2 }]), markSeen: vi.fn().mockResolvedValue() }
    const wrapper = await render(api)
    expect(api.list).toHaveBeenCalledTimes(asks ? 1 : 0)
    expect(wrapper.find('[data-testid="recurring-banner"]').exists()).toBe(asks)
  })
})
