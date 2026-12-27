import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import TeamSettings from './TeamSettings.vue'
import { session } from '../../services/platform/session.js'
import { applyLanguage } from '../../i18n/index.js'
import teamService from '../../services/api/teamService.js'

vi.mock('../../services/api/teamService.js', () => ({
  default: {
    members: vi.fn(),
    invitations: vi.fn(),
    invite: vi.fn(),
    changeRole: vi.fn(),
    removeMember: vi.fn(),
    revokeInvitation: vi.fn(),
    auditLog: vi.fn(),
    closeTenant: vi.fn()
  }
}))

const MEMBERS = [
  { userId: 'me', email: 'owner@example.com', displayName: 'Olga', role: 'OWNER' },
  { userId: 'u2', email: 'reader@example.com', displayName: null, role: 'READER' }
]

function signedInAs(role) {
  session.mode = 'saas'
  session.user = { id: 'me', email: 'owner@example.com' }
  session.memberships = [{ tenantId: 1, tenantName: 'Eins', role }]
  session.activeTenantId = 1
}

async function mounted() {
  const wrapper = mount(TeamSettings)
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  vi.clearAllMocks()
  teamService.members.mockResolvedValue(MEMBERS)
  teamService.auditLog.mockResolvedValue([])
  teamService.invitations.mockResolvedValue([
    { id: 'inv', email: 'new@example.com', role: 'READER', expiresAt: '2026-12-01T00:00:00Z' }
  ])
  vi.spyOn(window, 'confirm').mockReturnValue(true)
})

describe('TeamSettings as an owner', () => {
  beforeEach(() => signedInAs('OWNER'))

  it('lists members and open invitations', async () => {
    const wrapper = await mounted()

    expect(wrapper.text()).toContain('reader@example.com')
    expect(wrapper.text()).toContain('new@example.com')
  })

  it('offers every role and invites with the chosen one', async () => {
    teamService.invite.mockResolvedValue({})
    const wrapper = await mounted()

    expect(wrapper.find('select[aria-label="Rolle der Einladung"]').exists()).toBe(true)
    const options = wrapper.get('select[aria-label="Rolle der Einladung"]').findAll('option')
    expect(options.map(o => o.element.value)).toEqual(['OWNER', 'ADMIN', 'BOOKKEEPER', 'ACCOUNTANT', 'READER'])
    expect(options.map(o => o.text())).toEqual(['Inhaber', 'Administrator', 'Buchhaltung', 'Steuerberatung', 'Leser'])

    expect(wrapper.find('[data-testid="invite-form"] input').exists()).toBe(true)
    await wrapper.get('[data-testid="invite-form"] input').setValue('  bob@example.com ')
    await wrapper.get('select[aria-label="Rolle der Einladung"]').setValue('BOOKKEEPER')
    expect(wrapper.find('[data-testid="invite-form"]').exists()).toBe(true)
    await wrapper.get('[data-testid="invite-form"]').trigger('submit')
    await flushPromises()

    expect(teamService.invite).toHaveBeenCalledWith('bob@example.com', 'BOOKKEEPER')
  })

  it('shows the five role names of members and invitations in German and English', async () => {
    teamService.members.mockResolvedValue([
      ...MEMBERS,
      { userId: 'u3', email: 'books@example.com', displayName: null, role: 'BOOKKEEPER' },
      { userId: 'u4', email: 'tax@example.com', displayName: null, role: 'ACCOUNTANT' }
    ])
    teamService.invitations.mockResolvedValue([
      { id: 'inv-b', email: 'new-books@example.com', role: 'BOOKKEEPER', expiresAt: '2026-12-01T00:00:00Z' },
      { id: 'inv-a', email: 'new-tax@example.com', role: 'ACCOUNTANT', expiresAt: '2026-12-01T00:00:00Z' }
    ])
    const wrapper = await mounted()

    for (const [email, label] of [['books@example.com', 'Buchhaltung'], ['tax@example.com', 'Steuerberatung'], ['reader@example.com', 'Leser']]) {
      const select = `select[aria-label="Rolle von ${email}"]`
      expect(wrapper.find(select).exists()).toBe(true)
      const chosen = wrapper.get(select).findAll('option').find(o => o.element.selected)
      expect(chosen?.text()).toBe(label)
    }
    expect(wrapper.find('.invitations').exists()).toBe(true)
    const invitations = wrapper.get('.invitations').text()
    expect(invitations).toContain('Buchhaltung')
    expect(invitations).toContain('Steuerberatung')
    expect(invitations).not.toContain('Buchhaltung / Steuerberatung')

    applyLanguage('en')
    try {
      const english = await mounted()
      expect(english.find('select[aria-label="Role of the invitation"]').exists()).toBe(true)
      const labels = english.get('select[aria-label="Role of the invitation"]').findAll('option').map(o => o.text())
      expect(labels).toEqual(['Owner', 'Administrator', 'Bookkeeping', 'Tax adviser', 'Reader'])
    } finally {
      applyLanguage('de')
    }
  })

  it('shows each of the five role names at its member in German and in English', async () => {
    teamService.members.mockResolvedValue([
      { userId: 'me', email: 'owner@example.com', displayName: 'Olga', role: 'OWNER' },
      { userId: 'u1', email: 'admin@example.com', displayName: null, role: 'ADMIN' },
      { userId: 'u3', email: 'books@example.com', displayName: null, role: 'BOOKKEEPER' },
      { userId: 'u4', email: 'tax@example.com', displayName: null, role: 'ACCOUNTANT' },
      { userId: 'u2', email: 'reader@example.com', displayName: null, role: 'READER' }
    ])
    /** The role name shown in the role cell of one member row: selected option or badge. */
    const roleAt = (wrapper, email) => {
      const cell = `[data-testid="member-${email}"] .role-cell`
      expect(wrapper.find(cell).exists(), cell).toBe(true)
      const select = wrapper.find(`${cell} select`)
      if (select.exists()) {
        const chosen = select.findAll('option').find(o => o.element.selected)
        expect(chosen, `${cell} selected option`).toBeDefined()
        return chosen?.text()
      }
      expect(wrapper.find(`${cell} .badge`).exists(), `${cell} .badge`).toBe(true)
      return wrapper.get(`${cell} .badge`).text()
    }
    const expected = {
      de: { 'owner@example.com': 'Inhaber', 'admin@example.com': 'Administrator', 'books@example.com': 'Buchhaltung', 'tax@example.com': 'Steuerberatung', 'reader@example.com': 'Leser' },
      en: { 'owner@example.com': 'Owner', 'admin@example.com': 'Administrator', 'books@example.com': 'Bookkeeping', 'tax@example.com': 'Tax adviser', 'reader@example.com': 'Reader' }
    }

    try {
      for (const language of ['de', 'en']) {
        applyLanguage(language)
        const wrapper = await mounted()
        for (const [email, label] of Object.entries(expected[language])) {
          expect(roleAt(wrapper, email), `${language} ${email}`).toBe(label)
        }
      }
    } finally {
      applyLanguage('de')
    }
  })

  it('confirms that the invitation mail went out', async () => {
    teamService.invite.mockResolvedValue({ mailSent: true, mailProblem: null })
    const wrapper = await mounted()

    await wrapper.get('[data-testid="invite-form"] input').setValue('bob@example.com')
    await wrapper.get('[data-testid="invite-form"]').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[role="status"]').text()).toBe('Einladung an bob@example.com verschickt.')
    expect(wrapper.get('[data-testid="invite-form"] input').element.value).toBe('')
  })

  it('says plainly when no mail went out and how to tell the person instead', async () => {
    teamService.invite.mockResolvedValue({
      mailSent: false,
      mailProblem: 'Der Mailversand ist nicht eingerichtet.'
    })
    const wrapper = await mounted()

    await wrapper.get('[data-testid="invite-form"] input').setValue('bob@example.com')
    await wrapper.get('[data-testid="invite-form"]').trigger('submit')
    await flushPromises()

    const text = wrapper.get('[role="status"]').text()
    expect(text).toContain('Einladung für bob@example.com angelegt, aber keine E-Mail verschickt')
    expect(text).toContain('(Der Mailversand ist nicht eingerichtet)')
    expect(text).toContain(`Anmeldung unter ${window.location.origin}`)
    expect(wrapper.find('.notice-warning').exists()).toBe(true)
  })

  it.each([
    ['saas.inviteAccountFailed', 'konnte nicht vorbereitet werden'],
    ['saas.inviteAccountUnavailable', 'gesperrt oder deaktiviert']
  ])('does not tell the invitee to sign in when the account is unavailable (%s)', async (code, reason) => {
    teamService.invite.mockResolvedValue({ mailSent: false, mailProblemCode: code })
    const wrapper = await mounted()
    await wrapper.get('[data-testid="invite-form"] input').setValue('bob@example.com')
    await wrapper.get('[data-testid="invite-form"]').trigger('submit')
    await flushPromises()

    const text = wrapper.get('[role="status"]').text()
    expect(text).toContain('Einladung für bob@example.com gespeichert')
    expect(text).toContain(reason)
    expect(text).toContain('Betreiber informieren')
    expect(text).not.toContain(window.location.origin)
    expect(wrapper.find('.notice-warning').exists()).toBe(true)
  })

  it('uses the shared design-system classes for its controls', async () => {
    const wrapper = await mounted()

    expect(wrapper.get('[data-testid="team-settings"]').classes()).toContain('settings-section')
    expect(wrapper.get('[data-testid="invite-form"] input').classes()).toContain('form-control')
    expect(wrapper.get('select[aria-label="Rolle der Einladung"]').classes()).toContain('form-control')
    expect(wrapper.get('[data-testid="invite-form"] button').classes()).toEqual(
      expect.arrayContaining(['btn', 'btn-primary'])
    )
    expect(wrapper.get('.danger-button').classes()).toEqual(expect.arrayContaining(['btn', 'btn-danger']))
  })

  it('changes a role, removes a member and withdraws an invitation', async () => {
    teamService.changeRole.mockResolvedValue({})
    teamService.removeMember.mockResolvedValue({})
    teamService.revokeInvitation.mockResolvedValue({})
    const wrapper = await mounted()

    await wrapper.get('select[aria-label="Rolle von reader@example.com"]').setValue('ADMIN')
    await flushPromises()
    expect(teamService.changeRole).toHaveBeenCalledWith('u2', 'ADMIN')

    await wrapper.get('[data-testid="member-reader@example.com"] button').trigger('click')
    await flushPromises()
    expect(teamService.removeMember).toHaveBeenCalledWith('u2')

    await wrapper.get('.invitations button').trigger('click')
    await flushPromises()
    expect(teamService.revokeInvitation).toHaveBeenCalledWith('inv')
  })

  it('shows the message of the backend when something is refused', async () => {
    teamService.changeRole.mockRejectedValue(new Error('The last owner cannot be demoted'))
    const wrapper = await mounted()

    await wrapper.get('select[aria-label="Rolle von owner@example.com"]').setValue('READER')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toBe('The last owner cannot be demoted')
  })

  it('lets the owner leave and close the company after a confirmation', async () => {
    teamService.closeTenant.mockResolvedValue({})
    const reload = vi.fn()
    vi.stubGlobal('location', { ...window.location, reload })
    const wrapper = await mounted()

    expect(wrapper.get('[data-testid="member-owner@example.com"] button').text()).toBe('Verlassen')
    await wrapper.get('.danger-button').trigger('click')
    await flushPromises()

    expect(window.confirm).toHaveBeenCalled()
    expect(teamService.closeTenant).toHaveBeenCalled()
    vi.unstubAllGlobals()
  })

  it('does nothing when the confirmation is declined', async () => {
    window.confirm.mockReturnValue(false)
    const wrapper = await mounted()

    await wrapper.get('.danger-button').trigger('click')
    await wrapper.get('[data-testid="member-reader@example.com"] button').trigger('click')

    expect(teamService.closeTenant).not.toHaveBeenCalled()
    expect(teamService.removeMember).not.toHaveBeenCalled()
  })
})

describe('TeamSettings as an admin', () => {
  beforeEach(() => signedInAs('ADMIN'))

  it('may only hand out and change bookkeeper, tax adviser and reader and cannot close the company', async () => {
    teamService.members.mockResolvedValue([
      { userId: 'me', email: 'owner@example.com', displayName: null, role: 'ADMIN' },
      { userId: 'boss', email: 'boss@example.com', displayName: null, role: 'OWNER' },
      { userId: 'u2', email: 'reader@example.com', displayName: null, role: 'READER' }
    ])
    const wrapper = await mounted()

    expect(wrapper.find('select[aria-label="Rolle der Einladung"]').exists()).toBe(true)
    const options = wrapper.get('select[aria-label="Rolle der Einladung"]').findAll('option')
    expect(options.map(o => o.element.value)).toEqual(['BOOKKEEPER', 'ACCOUNTANT', 'READER'])
    expect(wrapper.find('select[aria-label="Rolle von boss@example.com"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="member-boss@example.com"] button').exists()).toBe(false)
    expect(wrapper.find('.danger-button').exists()).toBe(false)
  })
})

describe('TeamSettings administration log', () => {
  it('shows who did what, with German labels and role names', async () => {
    signedInAs('OWNER')
    teamService.auditLog.mockResolvedValue([
      { id: 3, occurredAt: '2026-11-10T13:10:00Z', action: 'ROLE_CHANGED', details: 'eva@example.com: BOOKKEEPER → ACCOUNTANT', actor: 'Tina' },
      { id: 2, occurredAt: '2026-11-10T13:05:00Z', action: 'ROLE_CHANGED', details: 'tom@example.com: READER → BOOKKEEPER', actor: 'Tina' },
      { id: 1, occurredAt: '2026-11-10T13:00:00Z', action: 'SOMETHING_NEW', details: null, actor: null }
    ])
    const wrapper = await mounted()

    expect(wrapper.find('[data-testid="audit-log"]').exists()).toBe(true)
    const entries = wrapper.findAll('[data-testid="audit-log"] li')
    expect(entries).toHaveLength(3)
    expect(entries[0].find('.audit-details').exists()).toBe(true)
    expect(entries[0].get('.audit-details').text()).toBe('eva@example.com: Buchhaltung → Steuerberatung')
    expect(entries[1].find('.audit-action').exists()).toBe(true)
    expect(entries[1].get('.audit-action').text()).toBe('Rolle geändert')
    expect(entries[1].find('.audit-details').exists()).toBe(true)
    expect(entries[1].get('.audit-details').text()).toBe('tom@example.com: Leser → Buchhaltung')
    expect(entries[1].find('.audit-actor').exists()).toBe(true)
    expect(entries[1].get('.audit-actor').text()).toBe('Tina')
    expect(entries[2].find('.audit-action').exists()).toBe(true)
    expect(entries[2].get('.audit-action').text()).toBe('Sonstige Änderung')
    expect(entries[2].find('.audit-details').exists()).toBe(false)

    applyLanguage('en')
    try {
      const english = await mounted()
      expect(english.find('[data-testid="audit-log"] li .audit-details').exists()).toBe(true)
      expect(english.get('[data-testid="audit-log"] li .audit-details').text()).toBe('eva@example.com: Bookkeeping → Tax adviser')
    } finally {
      applyLanguage('de')
    }
  })

  it.each([
    ['de', [
      'a@example.com: Inhaber → Administrator',
      'b@example.com: Buchhaltung → Steuerberatung',
      'c@example.com: Leser → Inhaber'
    ]],
    ['en', [
      'a@example.com: Owner → Administrator',
      'b@example.com: Bookkeeping → Tax adviser',
      'c@example.com: Reader → Owner'
    ]]
  ])('names all five roles in the log details (%s)', async (language, expected) => {
    signedInAs('OWNER')
    teamService.auditLog.mockResolvedValue([
      { id: 3, occurredAt: '2026-11-10T13:10:00Z', action: 'ROLE_CHANGED', details: 'a@example.com: OWNER → ADMIN', actor: 'Tina' },
      { id: 2, occurredAt: '2026-11-10T13:05:00Z', action: 'ROLE_CHANGED', details: 'b@example.com: BOOKKEEPER → ACCOUNTANT', actor: 'Tina' },
      { id: 1, occurredAt: '2026-11-10T13:00:00Z', action: 'ROLE_CHANGED', details: 'c@example.com: READER → OWNER', actor: 'Tina' }
    ])
    applyLanguage(language)
    try {
      const wrapper = await mounted()
      expect(wrapper.find('[data-testid="audit-log"]').exists()).toBe(true)
      const entries = wrapper.findAll('[data-testid="audit-log"] li')
      expect(entries).toHaveLength(expected.length)
      expected.forEach((text, index) => {
        expect(entries[index].find('.audit-details').exists()).toBe(true)
        expect(entries[index].get('.audit-details').text()).toBe(text)
      })
    } finally {
      applyLanguage('de')
    }
  })

  it('says when there is nothing yet', async () => {
    signedInAs('OWNER')
    const wrapper = await mounted()
    expect(wrapper.text()).toContain('Noch keine Einträge.')
  })
})
