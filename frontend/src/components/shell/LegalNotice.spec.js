import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import LegalNotice from './LegalNotice.vue'
import { session } from '../../services/platform/session.js'

const PENDING = {
  required: true,
  pending: true,
  mayAccept: true,
  termsUrl: 'https://billery.example.com/agb',
  termsVersion: '2027-01',
  dpaUrl: 'https://billery.example.com/avv',
  dpaVersion: '1.1'
}

function api(state, accept = vi.fn().mockResolvedValue({ ...state, pending: false })) {
  return { legalState: vi.fn().mockResolvedValue(state), acceptLegal: accept }
}

async function render(service) {
  const wrapper = mount(LegalNotice, { props: { api: service } })
  await flushPromises()
  return wrapper
}

function owner(role = 'OWNER') {
  session.mode = 'saas'
  session.status = 'ready'
  session.memberships = [{ tenantId: 1, tenantName: 'Eins', role }]
  session.activeTenantId = 1
}

beforeEach(() => owner())

afterEach(() => {
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
})

describe('LegalNotice (#36)', () => {
  it('asks the owner to accept the new versions and records the acceptance', async () => {
    const service = api(PENDING)
    const wrapper = await render(service)
    const notice = wrapper.get('[data-testid="legal-notice"]')
    expect(notice.text()).toContain('Neue Vertragsunterlagen')
    expect(notice.get('a[href="https://billery.example.com/agb"]').text()).toBe('AGB (Fassung 2027-01)')
    await wrapper.get('[data-testid="legal-notice-accept"]').trigger('click')
    await flushPromises()
    expect(service.acceptLegal).toHaveBeenCalledWith({ termsVersion: '2027-01', dpaVersion: '1.1' })
    expect(wrapper.find('[data-testid="legal-notice"]').exists()).toBe(false)
  })

  it('keeps the notice and says so when the acceptance fails', async () => {
    const wrapper = await render(api(PENDING, vi.fn().mockRejectedValue(new Error('500'))))
    await wrapper.get('[data-testid="legal-notice-accept"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('nicht gespeichert')
    expect(wrapper.find('[data-testid="legal-notice"]').exists()).toBe(true)
  })

  it('says nothing when everything is accepted, and asks nobody but owners in SaaS', async () => {
    expect((await render(api({ ...PENDING, pending: false }))).find('[data-testid="legal-notice"]').exists()).toBe(false)
    owner('ADMIN')
    const admin = api(PENDING)
    await render(admin)
    expect(admin.legalState).not.toHaveBeenCalled()
    owner()
    session.mode = 'selfhost'
    const selfhost = api(PENDING)
    await render(selfhost)
    expect(selfhost.legalState).not.toHaveBeenCalled()
  })

  it.each(['ADMIN', 'BOOKKEEPER', 'ACCOUNTANT', 'READER'])('never asks SaaS %s to accept new terms', async role => {
    owner(role)
    const service = api(PENDING)
    const wrapper = await render(service)
    expect(service.legalState).not.toHaveBeenCalled()
    expect(wrapper.find('[data-testid="legal-notice"]').exists()).toBe(false)
  })
})
