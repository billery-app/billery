import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import AccountMenu from './AccountMenu.vue'
import { session } from '../../services/platform/session.js'
import { applyLanguage } from '../../i18n/index.js'
import { openTenant, setActiveTenant, signOut } from '../../services/platform/authService.js'
import teamService from '../../services/api/teamService.js'

vi.mock('../../services/platform/authService.js', () => ({
  openTenant: vi.fn(),
  setActiveTenant: vi.fn(),
  signOut: vi.fn()
}))
vi.mock('../../services/api/teamService.js', () => ({
  default: { acceptInvitation: vi.fn(), createTenant: vi.fn() }
}))

const ONE = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' }]
const TWO = [...ONE, { tenantId: 2, tenantName: 'Zwei AG', role: 'READER' }]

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
  session.legal = { ...NO_LEGAL }
  session.user = { id: 'u', email: 'anna@example.com' }
  session.activeTenantId = 1
  session.invitations = []
})

afterEach(() => {
  session.mode = 'selfhost'
  session.status = 'loading'
  session.user = null
  session.memberships = []
  session.invitations = []
  session.activeTenantId = null
  session.legal = { ...NO_LEGAL }
})

/**
 * Opens the "create a further company" action of the company switcher. The form is rendered
 * inside the menu (no Teleport), so the wrapper finds it.
 */
async function openCreateForm(wrapper) {
  expect(wrapper.find('[data-testid="account-create-tenant"]').exists()).toBe(true)
  await wrapper.get('[data-testid="account-create-tenant"]').trigger('click')
  expect(wrapper.find('[data-testid="create-tenant"]').exists()).toBe(true)
  expect(wrapper.find('[data-testid="create-tenant"] input[type="text"]').exists()).toBe(true)
  expect(wrapper.find('[data-testid="create-tenant-submit"]').exists()).toBe(true)
}

describe('AccountMenu', () => {
  it('shows neither the company nor the e-mail (they are in Settings) and no switcher for one company', () => {
    session.memberships = ONE

    const wrapper = mount(AccountMenu)

    expect(wrapper.find('select').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Eins GmbH')
    expect(wrapper.text()).not.toContain('anna@example.com')
    expect(wrapper.find('button.sign-out').exists()).toBe(true)
  })

  it('offers every tenant and switches on selection', async () => {
    session.memberships = TWO

    const wrapper = mount(AccountMenu)
    const options = wrapper.findAll('option')
    await wrapper.find('select').setValue('2')

    expect(options.map(o => o.text())).toEqual(['Eins GmbH', 'Zwei AG'])
    expect(setActiveTenant).toHaveBeenCalledWith(2)
  })

  it('signs out', async () => {
    session.memberships = ONE

    await mount(AccountMenu).find('button.sign-out').trigger('click')

    expect(signOut).toHaveBeenCalled()
  })

  it('shows no invitations entry without open invitations', () => {
    session.memberships = ONE

    expect(mount(AccountMenu).find('[data-testid="account-invitations"]').exists()).toBe(false)
  })

  it('lets a user who already has a company accept an invitation and opens the joined one', async () => {
    session.memberships = ONE
    session.invitations = [{ id: 'inv-1', tenantId: 7, tenantName: 'Sieben KG', role: 'ACCOUNTANT' }]
    teamService.acceptInvitation.mockResolvedValue({ tenantId: 7 })

    const wrapper = mount(AccountMenu)
    expect(wrapper.find('[data-testid="account-invitations"]').exists()).toBe(true)
    const entry = wrapper.get('[data-testid="account-invitations"]')
    expect(entry.text()).toContain('Sieben KG')
    expect(entry.text()).toContain('Steuerberatung')
    expect(entry.text()).not.toContain('Buchhaltung')
    expect(entry.find('button').exists()).toBe(true)
    await entry.get('button').trigger('click')
    await Promise.resolve()
    await Promise.resolve()

    expect(teamService.acceptInvitation).toHaveBeenCalledWith('inv-1')
    expect(openTenant).toHaveBeenCalledWith(7)
  })

  it.each([
    ['BOOKKEEPER', 'Buchhaltung', 'Bookkeeping'],
    ['ACCOUNTANT', 'Steuerberatung', 'Tax adviser'],
    ['READER', 'Leser', 'Reader']
  ])('names the role %s of an invitation in German and English', async (role, german, english) => {
    session.memberships = ONE
    session.invitations = [{ id: 'inv-1', tenantId: 7, tenantName: 'Sieben KG', role }]

    const wrapper = mount(AccountMenu)
    expect(wrapper.find('[data-testid="account-invitations"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="account-invitations"]').text()).toContain(german)
    applyLanguage('en')
    try {
      const englishMenu = mount(AccountMenu)
      expect(englishMenu.find('[data-testid="account-invitations"]').exists()).toBe(true)
      expect(englishMenu.get('[data-testid="account-invitations"]').text()).toContain(english)
    } finally {
      applyLanguage('de')
    }
  })

  it('shows why accepting failed', async () => {
    session.memberships = ONE
    session.invitations = [{ id: 'inv-1', tenantId: 7, tenantName: 'Sieben KG', role: 'READER' }]
    teamService.acceptInvitation.mockRejectedValue(new Error('Invitation not found'))

    const wrapper = mount(AccountMenu)
    await wrapper.get('[data-testid="account-invitations"] button').trigger('click')
    await new Promise(resolve => setTimeout(resolve))

    expect(wrapper.get('[role="alert"]').text()).toBe('Invitation not found')
    expect(openTenant).not.toHaveBeenCalled()
  })

  it('offers to create a further company with one company and opens the new one', async () => {
    session.memberships = ONE
    teamService.createTenant.mockResolvedValue({ tenantId: 21 })

    const wrapper = mount(AccountMenu)
    await openCreateForm(wrapper)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('  Zwei GmbH ')
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalledWith('Zwei GmbH', { termsVersion: undefined, dpaVersion: undefined })
    expect(openTenant).toHaveBeenCalledWith(21)
  })

  it('offers to create a further company next to the switcher with several companies', async () => {
    session.memberships = TWO

    const wrapper = mount(AccountMenu)

    expect(wrapper.find('select').exists()).toBe(true)
    await openCreateForm(wrapper)
  })

  it('does not create a company with only the AV-Vertrag accepted (no AGB)', async () => {
    session.memberships = ONE
    session.legal = { ...LEGAL }

    const wrapper = mount(AccountMenu)
    await openCreateForm(wrapper)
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
    session.memberships = ONE
    session.legal = { ...LEGAL }

    const wrapper = mount(AccountMenu)
    await openCreateForm(wrapper)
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
    session.memberships = ONE
    session.legal = { ...LEGAL }
    teamService.createTenant.mockResolvedValue({ tenantId: 22 })

    const wrapper = mount(AccountMenu)
    await openCreateForm(wrapper)
    expect(wrapper.find('[data-testid="accept-terms"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="accept-dpa"]').exists()).toBe(true)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('Zwei GmbH')
    await wrapper.get('[data-testid="accept-terms"]').setValue(true)
    await wrapper.get('[data-testid="accept-dpa"]').setValue(true)
    expect(wrapper.get('[data-testid="create-tenant-submit"]').attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalledWith('Zwei GmbH', { termsVersion: '2027-01', dpaVersion: '1.1' })
    expect(openTenant).toHaveBeenCalledWith(22)
  })

  it.each([
    [409, 'Sie besitzen bereits 5 Firmen, mehr sind nicht möglich. Schließen Sie eine Firma oder wenden Sie sich an den Betreiber.'],
    [429, 'Zu viele neue Firmen in kurzer Zeit. Bitte später erneut versuchen.']
  ])('shows the backend message when creating is refused with %i', async (status, message) => {
    session.memberships = ONE
    teamService.createTenant.mockRejectedValue(Object.assign(new Error(message), { response: { status } }))

    const wrapper = mount(AccountMenu)
    await openCreateForm(wrapper)
    await wrapper.get('[data-testid="create-tenant"] input[type="text"]').setValue('Sechs GmbH')
    await wrapper.get('[data-testid="create-tenant"]').trigger('submit')
    await flushPromises()

    expect(teamService.createTenant).toHaveBeenCalled()
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)
    expect(wrapper.get('[role="alert"]').text()).toBe(message)
    expect(openTenant).not.toHaveBeenCalled()
  })
})
