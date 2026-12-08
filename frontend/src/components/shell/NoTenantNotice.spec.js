import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import NoTenantNotice from './NoTenantNotice.vue'
import { session } from '../../services/platform/session.js'
import { openTenant, signOut } from '../../services/platform/authService.js'
import teamService from '../../services/api/teamService.js'

vi.mock('../../services/platform/authService.js', () => ({ openTenant: vi.fn(), signOut: vi.fn() }))
vi.mock('../../services/api/teamService.js', () => ({
  default: { createTenant: vi.fn(), acceptInvitation: vi.fn() }
}))

beforeEach(() => {
  vi.clearAllMocks()
  session.user = { id: 'u', email: 'anna@example.com' }
  session.invitations = []
  session.legal = { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' }
})

describe('NoTenantNotice', () => {
  it('lists the invitations and joins the tenant of an accepted one', async () => {
    session.invitations = [{ id: 'inv-1', tenantId: 9, tenantName: 'Olga AG', role: 'READER' }]
    teamService.acceptInvitation.mockResolvedValue({ tenantId: 9 })

    const wrapper = mount(NoTenantNotice)
    expect(wrapper.get('[data-testid="invitations"]').text()).toContain('Olga AG')
    await wrapper.get('[data-testid="invitations"] button').trigger('click')
    await flushPromises()

    expect(teamService.acceptInvitation).toHaveBeenCalledWith('inv-1')
    expect(openTenant).toHaveBeenCalledWith(9)
  })

  it('creates a company and opens it', async () => {
    teamService.createTenant.mockResolvedValue({ tenantId: 12 })

    const wrapper = mount(NoTenantNotice)
    await wrapper.get('[data-testid="create-tenant"] input').setValue('  Anna GmbH ')
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalledWith('Anna GmbH', { termsVersion: undefined, dpaVersion: undefined })
    expect(openTenant).toHaveBeenCalledWith(12)
  })

  it('does not offer to create a company without a name and shows the backend message', async () => {
    teamService.createTenant.mockRejectedValue(new Error('Der Name ist ungültig'))

    const wrapper = mount(NoTenantNotice)
    const submit = wrapper.get('[data-testid="create-tenant"] button[type="submit"]')
    expect(submit.attributes('disabled')).toBeDefined()

    await wrapper.get('[data-testid="create-tenant"] input').setValue('X')
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toBe('Der Name ist ungültig')
    expect(openTenant).not.toHaveBeenCalled()
  })

  it('creates a company only with the terms and the AV-Vertrag accepted, and sends their versions (#36)', async () => {
    session.legal = {
      imprintUrl: 'https://billery.example.com/impressum',
      privacyUrl: 'https://billery.example.com/datenschutz',
      termsUrl: 'https://billery.example.com/agb',
      termsVersion: '2027-01',
      dpaUrl: 'https://billery.example.com/avv',
      dpaVersion: '1.1'
    }
    teamService.createTenant.mockResolvedValue({ tenantId: 14 })
    const wrapper = mount(NoTenantNotice)
    const submit = wrapper.get('[data-testid="create-tenant-submit"]')
    await wrapper.get('#tenant-name').setValue('Anna GmbH')
    expect(submit.attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-testid="create-tenant"]').text()).toContain('Ich akzeptiere die AGB (Fassung 2027-01).')
    expect(wrapper.get('[data-testid="create-tenant"] a[href="https://billery.example.com/avv"]').text()).toBe('AV-Vertrag')

    await wrapper.get('[data-testid="accept-terms"]').setValue(true)
    expect(submit.attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="accept-dpa"]').setValue(true)
    expect(submit.attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalledWith('Anna GmbH', { termsVersion: '2027-01', dpaVersion: '1.1' })
    expect(openTenant).toHaveBeenCalledWith(14)
    expect(wrapper.get('[data-testid="no-tenant-legal"]').text()).toContain('Impressum')
  })

  it('does not submit without the acceptance, even when the form is sent by Enter', async () => {
    session.legal = { imprintUrl: '', privacyUrl: '', termsUrl: 'https://billery.example.com/agb', termsVersion: '1', dpaUrl: '', dpaVersion: '' }
    const wrapper = mount(NoTenantNotice)
    await wrapper.get('#tenant-name').setValue('Anna GmbH')
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()
    expect(teamService.createTenant).not.toHaveBeenCalled()
  })

  it('signs out', async () => {
    await mount(NoTenantNotice).get('button.link').trigger('click')

    expect(signOut).toHaveBeenCalled()
  })
})
