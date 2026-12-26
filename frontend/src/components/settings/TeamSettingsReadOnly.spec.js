import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import TeamSettings from './TeamSettings.vue'
import { session } from '../../services/platform/session.js'
import teamService from '../../services/api/teamService.js'

vi.mock('../../services/api/teamService.js', () => ({
  default: {
    members: vi.fn(), invitations: vi.fn(), invite: vi.fn(), changeRole: vi.fn(), removeMember: vi.fn(),
    revokeInvitation: vi.fn(), auditLog: vi.fn(), closeTenant: vi.fn()
  }
}))

/** ACTIVE first (the positive control), then every role in a closed or suspended company. */
const CASES = [
  ['ACTIVE', 'OWNER', true],
  ...['CLOSED', 'SUSPENDED'].flatMap(status => ['OWNER', 'ACCOUNTANT', 'READER'].map(role => [status, role, false]))
]

function enter(status, role) {
  session.mode = 'saas'
  session.status = 'ready'
  session.user = { id: 'me', email: 'me@example.com' }
  session.activeTenantId = 1
  session.memberships = [{ tenantId: 1, tenantName: 'Eins', role, status }]
  teamService.members.mockResolvedValue([
    { userId: 'me', email: 'me@example.com', displayName: 'Ich', role },
    { userId: 'u2', email: 'reader@example.com', displayName: null, role: 'READER' }
  ])
}

/** Usable: present, visible, not disabled itself and not inside a disabled fieldset. */
function usableElement(found) {
  if (!found || !found.exists() || !found.isVisible()) return false
  return !found.element.matches(':disabled') && !found.element.closest('fieldset[disabled]')
}
const usable = (wrapper, selector) => usableElement(wrapper.find(selector))
const button = (wrapper, scope, text) => wrapper.findAll(`${scope} button`).find(b => b.text().trim() === text)

const HINT = 'Die Person bekommt eine E-Mail'

async function check(writable, label) {
  const wrapper = mount(TeamSettings, { attachTo: document.body })
  await flushPromises()
  expect(wrapper.text(), `${label}: members listed`).toContain('reader@example.com')
  expect(wrapper.text(), `${label}: invitations listed`).toContain('new@example.com')

  expect(usable(wrapper, '#invite-email'), `${label}: invite address`).toBe(writable)
  expect(usable(wrapper, '#invite-role'), `${label}: invite role`).toBe(writable)
  const email = wrapper.find('#invite-email')
  if (email.exists()) await email.setValue('bob@example.com')
  expect(usableElement(button(wrapper, '[data-testid="invite-form"]', 'Einladen')), `${label}: invite`).toBe(writable)
  const hint = wrapper.findAll('p').find(p => p.text().includes(HINT))
  expect(Boolean(hint) && hint.isVisible(), `${label}: invite hint`).toBe(writable)

  expect(usable(wrapper, 'select[aria-label="Rolle von reader@example.com"]'), `${label}: change role`).toBe(writable)
  expect(usableElement(button(wrapper, '[data-testid="member-reader@example.com"]', 'Entfernen')), `${label}: remove member`).toBe(writable)
  expect(usableElement(button(wrapper, '.invitations', 'Zurückziehen')), `${label}: revoke`).toBe(writable)
  expect(usableElement(button(wrapper, '.danger-zone', 'Unternehmen schließen')), `${label}: close company`).toBe(writable)
  // leaving stays possible in every company and for every role
  expect(usableElement(button(wrapper, '[data-testid="member-me@example.com"]', 'Verlassen')), `${label}: leave`).toBe(true)
  wrapper.unmount()
}

describe('team in a closed or suspended company (#174)', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    teamService.auditLog.mockResolvedValue([])
    teamService.invitations.mockResolvedValue([
      { id: 'inv', email: 'new@example.com', role: 'READER', expiresAt: '2026-12-01T00:00:00Z' }
    ])
  })
  afterEach(() => {
    session.mode = 'selfhost'
    session.status = 'loading'
    session.user = null
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it('lists members and invitations, keeps leaving and offers nothing else that writes', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      await check(writable, `${status} ${role}`)
    }
  })
})
