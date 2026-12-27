import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import AccountSettings from './AccountSettings.vue'
import { session } from '../../services/platform/session.js'
import { applyLanguage } from '../../i18n/index.js'
import { openTenant, setActiveTenant } from '../../services/platform/authService.js'
import teamService from '../../services/api/teamService.js'
import { visibleGroups } from '../../utils/settingsAreas.js'

vi.mock('../../services/platform/authService.js', () => ({ setActiveTenant: vi.fn(), openTenant: vi.fn(), signOut: vi.fn() }))
vi.mock('../../services/api/teamService.js', () => ({
  default: { createTenant: vi.fn(), acceptInvitation: vi.fn() }
}))

const NO_LEGAL = { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' }
const LEGAL = {
  imprintUrl: '',
  privacyUrl: '',
  termsUrl: 'https://billery.example.com/agb',
  termsVersion: '2027-01',
  dpaUrl: 'https://billery.example.com/avv',
  dpaVersion: '1.1'
}

beforeEach(() => {
  vi.clearAllMocks()
  session.mode = 'saas'
  session.status = 'ready'
  session.desktop = false
  session.user = { id: 'u', email: 'anna@example.com' }
  session.activeTenantId = 1
  session.invitations = []
  session.legal = { ...NO_LEGAL }
})

afterEach(() => {
  session.mode = 'selfhost'
  session.status = 'loading'
  session.desktop = false
  session.user = null
  session.memberships = []
  session.activeTenantId = null
  session.legal = { ...NO_LEGAL }
})

/** Mounts the account page of a user who already owns one company. */
function mountWithOneCompany() {
  session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' }]
  return mount(AccountSettings)
}

/** The form to create a further company must be on the account page (bug: it was missing). */
function expectCreateForm(wrapper) {
  expect(wrapper.find('[data-testid="create-tenant"]').exists()).toBe(true)
  expect(wrapper.find('[data-testid="create-tenant"] input[type="text"]').exists()).toBe(true)
  expect(wrapper.find('[data-testid="create-tenant-submit"]').exists()).toBe(true)
}

describe('AccountSettings', () => {
  it('shows who is signed in, the active company and the role', () => {
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'ADMIN' }]

    const wrapper = mount(AccountSettings)

    expect(wrapper.get('[data-testid="account-email"]').text()).toBe('anna@example.com')
    expect(wrapper.get('[data-testid="account-company"]').text()).toBe('Eins GmbH')
    expect(wrapper.text()).toContain('Administrator')
    expect(wrapper.find('.other-companies').exists()).toBe(false)
  })

  it.each([
    ['OWNER', 'Inhaber', 'Owner'],
    ['ADMIN', 'Administrator', 'Administrator'],
    ['BOOKKEEPER', 'Buchhaltung', 'Bookkeeping'],
    ['ACCOUNTANT', 'Steuerberatung', 'Tax adviser'],
    ['READER', 'Leser', 'Reader']
  ])('names the membership role %s in German and English', (role, german, english) => {
    session.memberships = [
      { tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' },
      { tenantId: 2, tenantName: 'Zwei AG', role }
    ]
    const wrapper = mount(AccountSettings)
    expect(wrapper.find('.other-companies').exists()).toBe(true)
    expect(wrapper.get('.other-companies').text()).toContain(german)
    applyLanguage('en')
    try {
      const englishView = mount(AccountSettings)
      expect(englishView.find('.other-companies').exists()).toBe(true)
      expect(englishView.get('.other-companies').text()).toContain(english)
    } finally {
      applyLanguage('de')
    }
  })

  it('lists the other companies and switches to one', async () => {
    session.memberships = [
      { tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' },
      { tenantId: 2, tenantName: 'Zwei AG', role: 'READER' }
    ]

    const wrapper = mount(AccountSettings)
    expect(wrapper.find('.other-companies').exists()).toBe(true)
    const other = wrapper.get('.other-companies')
    expect(other.text()).toContain('Zwei AG')
    expect(other.text()).toContain('Leser')
    expect(other.text()).not.toContain('Nur lesen')
    expect(other.find('button').exists()).toBe(true)
    expect(other.text()).not.toContain('Eins GmbH')
    await other.get('button').trigger('click')

    expect(setActiveTenant).toHaveBeenCalledWith(2)
  })

  it('creates a further company after the first one and opens it', async () => {
    teamService.createTenant.mockResolvedValue({ tenantId: 15 })

    const wrapper = mountWithOneCompany()
    expectCreateForm(wrapper)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('  Zwei GmbH ')
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalledWith('Zwei GmbH', { termsVersion: undefined, dpaVersion: undefined })
    expect(openTenant).toHaveBeenCalledWith(15)
  })

  it('does not create a company with only the AV-Vertrag accepted (no AGB)', async () => {
    session.legal = { ...LEGAL }

    const wrapper = mountWithOneCompany()
    expectCreateForm(wrapper)
    expect(wrapper.find('[data-testid="accept-dpa"]').exists()).toBe(true)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('Zwei GmbH')
    await wrapper.get('[data-testid="accept-dpa"]').setValue(true)

    expect(wrapper.get('[data-testid="create-tenant-submit"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()
    expect(teamService.createTenant).not.toHaveBeenCalled()
    expect(openTenant).not.toHaveBeenCalled()
  })

  it('does not create a company with only the AGB accepted (no AV-Vertrag)', async () => {
    session.legal = { ...LEGAL }

    const wrapper = mountWithOneCompany()
    expectCreateForm(wrapper)
    expect(wrapper.find('[data-testid="accept-terms"]').exists()).toBe(true)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('Zwei GmbH')
    await wrapper.get('[data-testid="accept-terms"]').setValue(true)

    expect(wrapper.get('[data-testid="create-tenant-submit"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()
    expect(teamService.createTenant).not.toHaveBeenCalled()
    expect(openTenant).not.toHaveBeenCalled()
  })

  it('creates a company with AGB and AV-Vertrag accepted and sends their versions', async () => {
    session.legal = { ...LEGAL }
    teamService.createTenant.mockResolvedValue({ tenantId: 16 })

    const wrapper = mountWithOneCompany()
    expectCreateForm(wrapper)
    expect(wrapper.find('[data-testid="accept-terms"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="accept-dpa"]').exists()).toBe(true)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('Zwei GmbH')
    await wrapper.get('[data-testid="accept-terms"]').setValue(true)
    await wrapper.get('[data-testid="accept-dpa"]').setValue(true)
    expect(wrapper.get('[data-testid="create-tenant-submit"]').attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalledWith('Zwei GmbH', { termsVersion: '2027-01', dpaVersion: '1.1' })
    expect(openTenant).toHaveBeenCalledWith(16)
  })

  it.each([
    [409, 'Sie besitzen bereits 5 Firmen, mehr sind nicht möglich. Schließen Sie eine Firma oder wenden Sie sich an den Betreiber.'],
    [429, 'Zu viele neue Firmen in kurzer Zeit. Bitte später erneut versuchen.']
  ])('shows the backend message when creating is refused with %i', async (status, message) => {
    teamService.createTenant.mockRejectedValue(Object.assign(new Error(message), { response: { status } }))

    const wrapper = mountWithOneCompany()
    expectCreateForm(wrapper)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('Sechs GmbH')
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalled()
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)
    expect(wrapper.get('[role="alert"]').text()).toBe(message)
    expect(openTenant).not.toHaveBeenCalled()
  })
})

describe('Konto settings area', () => {
  const companyAreas = () => visibleGroups().find(group => group.id === 'company').areas.map(area => area.id)

  it('is offered in SaaS', () => {
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' }]

    expect(companyAreas()).toContain('account')
  })

  it.each([
    ['self-host', false],
    ['desktop', true]
  ])('is not offered in %s', (_name, desktop) => {
    session.mode = 'selfhost'
    session.desktop = desktop
    session.memberships = []

    expect(companyAreas()).not.toContain('account')
  })
})
