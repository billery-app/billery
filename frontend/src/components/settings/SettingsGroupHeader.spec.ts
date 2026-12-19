import { afterEach, describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import SettingsGroupHeader from './SettingsGroupHeader.vue'
import { applyLanguage } from '../../i18n/index.js'
import { session } from '../../services/platform/session.js'

async function mountHeader(areaId: string, extra: { fallbackTitle?: string; initialPath?: string; slots?: Record<string, string> } = {}) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/settings', component: { template: '<div />' } },
      { path: '/owners', component: { template: '<div />' } },
      { path: '/templates', component: { template: '<div />' } },
      { path: '/settings/:id', component: { template: '<div />' } }
    ]
  })
  await router.push(extra.initialPath ?? '/settings/mail')
  await router.isReady()
  const wrapper = mount(SettingsGroupHeader, {
    props: { areaId, ...(extra.fallbackTitle ? { fallbackTitle: extra.fallbackTitle } : {}) },
    slots: extra.slots,
    global: { plugins: [router] }
  })
  await flushPromises()
  return { wrapper, router }
}

afterEach(() => {
  applyLanguage('de')
  session.mode = 'selfhost'
  session.user = null
  session.memberships = []
  session.activeTenantId = null
  session.desktop = false
  session.demo = false
})

describe('SettingsGroupHeader', () => {
  it('renders desktop tabs, active area description and mobile tab picker and navigates on mobile selection', async () => {
    const { wrapper, router } = await mountHeader('mail', { initialPath: '/settings/mail' })

    expect(wrapper.get('h1').text()).toBe('E-Mail-Versand')
    expect(wrapper.get('[data-testid="settings-area-description"]').text()).toBe(
      'Postfächer einrichten und Versand testen'
    )
    expect(wrapper.get('[data-testid="settings-back"]').attributes('href')).toBe('/settings')
    expect(wrapper.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Absenderkonten',
      'E-Mail-Vorlagen'
    ])
    expect(wrapper.get('[data-testid="settings-tab-mail"]').attributes('aria-current')).toBe('page')

    const picker = wrapper.get('[data-testid="mobile-settings-tab"]')
    expect((picker.element as HTMLSelectElement).value).toBe('mail')
    expect(picker.findAll('option').map(o => o.text())).toEqual(['Absenderkonten', 'E-Mail-Vorlagen'])

    await picker.setValue('mailTemplates')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/settings/mail?tab=templates')
  })

  it('renders distinct active descriptions in German and English for account vs team, updates vs help, and templates vs mail templates', async () => {
    session.mode = 'saas'
    session.user = { id: 'u', email: 'anna@example.com' }
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' }]
    session.activeTenantId = 1

    const { wrapper: account } = await mountHeader('account', { initialPath: '/settings/account' })
    const { wrapper: team } = await mountHeader('team', { initialPath: '/settings/team' })
    expect(account.get('[data-testid="settings-area-description"]').text()).toContain('Rolle einsehen')
    expect(team.get('[data-testid="settings-area-description"]').text()).toContain('Rollen verwalten')

    applyLanguage('en')
    await flushPromises()
    expect(account.get('[data-testid="settings-area-description"]').text()).toContain('your email address and role')
    expect(team.get('[data-testid="settings-area-description"]').text()).toContain('manage their roles')

    applyLanguage('de')
    session.mode = 'selfhost'
    const { wrapper: updates } = await mountHeader('updates', { initialPath: '/settings/updates' })
    const { wrapper: help } = await mountHeader('help', { initialPath: '/settings/help' })
    const { wrapper: templates } = await mountHeader('templates', { initialPath: '/templates' })
    const { wrapper: mailTemplates } = await mountHeader('mailTemplates', { initialPath: '/settings/mail?tab=templates' })

    expect(updates.get('[data-testid="settings-area-description"]').text()).toContain('Nach Updates suchen')
    expect(help.get('[data-testid="settings-area-description"]').text()).not.toMatch(/version/i)
    expect(templates.get('[data-testid="settings-area-description"]').text()).toContain('Layout und Inhalt')
    expect(mailTemplates.get('[data-testid="settings-area-description"]').text()).toContain('Betreff und Nachricht')

    applyLanguage('en')
    await flushPromises()
    expect(updates.get('[data-testid="settings-area-description"]').text()).toContain('Check for updates')
    expect(help.get('[data-testid="settings-area-description"]').text()).not.toMatch(/version/i)
    expect(templates.get('[data-testid="settings-area-description"]').text()).toContain('Layout and content')
    expect(mailTemplates.get('[data-testid="settings-area-description"]').text()).toContain('subject and message')
  })

  it('hides tabs and mobile picker for single-area groups and renders optional actions slot', async () => {
    const { wrapper } = await mountHeader('owners', {
      initialPath: '/owners',
      slots: { actions: '<button data-testid="header-action">Neu</button>' }
    })

    expect(wrapper.get('h1').text()).toBe('Firmendaten')
    expect(wrapper.get('[data-testid="settings-area-description"]').text()).toBe(
      'Adresse, Logo, Steuerdaten und Bankverbindung'
    )
    expect(wrapper.find('[data-testid="settings-tabs"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="mobile-settings-tab"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="header-action"]').exists()).toBe(true)
  })

  it('falls back to fallbackTitle when no group matches the area id', async () => {
    const { wrapper } = await mountHeader('unknown', { fallbackTitle: 'Eigener Titel' })
    expect(wrapper.get('h1').text()).toBe('Eigener Titel')
    expect(wrapper.find('[data-testid="settings-area-description"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="settings-tabs"]').exists()).toBe(false)
  })
})
