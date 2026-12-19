import { describe, it, expect, afterEach, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import SettingsAreaView from './SettingsAreaView.vue'
import { session } from '../services/platform/session.js'

vi.mock('../services/api/backupService.js', () => ({
  default: { getStatus: vi.fn(() => new Promise(() => {})) }
}))

vi.mock('../services/api/mailService.js', () => ({
  default: {
    settings: vi.fn(() => Promise.resolve({
      passwordsStorable: true,
      restricted: false,
      templates: { invoice: { subject: 'Rechnung', text: '' } }
    })),
    accounts: vi.fn(() => Promise.resolve([]))
  }
}))

async function open(path) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/settings', component: { template: '<div />' } },
      { path: '/owners', component: { template: '<div />' } },
      { path: '/templates', component: { template: '<div />' } },
      ...['account', 'team', 'numbers', 'snippets', 'recurring', 'export', 'backup', 'mail', 'reminders', 'language', 'updates', 'legal', 'help'].map(id => ({
        path: `/settings/${id}`, component: SettingsAreaView, meta: { area: id }
      }))
    ]
  })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(SettingsAreaView, { global: { plugins: [router] } })
  await flushPromises()
  return { wrapper, router }
}

afterEach(() => {
  session.mode = 'selfhost'
  session.user = null
  session.memberships = []
  session.activeTenantId = null
  session.desktop = false
  session.demo = false
})

describe('SettingsAreaView', () => {
  it('shows the GoBD export tab under Daten & Export and switches to company export/import tabs', async () => {
    const { wrapper } = await open('/settings/export')
    expect(wrapper.get('h1').text()).toBe('Daten & Export')
    expect(wrapper.find('[data-testid="gobd-export"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="company-export-button"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="settings-back"]').attributes('href')).toBe('/settings')
    expect(wrapper.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'GoBD-Export',
      'Firma exportieren',
      'Firma importieren'
    ])

    await wrapper.get('[data-testid="settings-tab-companyExport"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="company-export-button"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="gobd-export"]').exists()).toBe(false)
  })

  it('splits mail accounts and mail templates into tabs and honors the legacy #mail-templates hash', async () => {
    const { wrapper } = await open('/settings/mail')
    expect(wrapper.get('h1').text()).toBe('E-Mail-Versand')
    expect(wrapper.find('[data-testid="mail-account-form"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="mail-template-form"]').exists()).toBe(false)

    const { wrapper: hashView } = await open('/settings/mail#mail-templates')
    expect(hashView.find('[data-testid="mail-account-form"]').exists()).toBe(false)
    expect(hashView.find('[data-testid="mail-template-form"]').exists()).toBe(true)
    expect(hashView.get('[data-testid="settings-tab-mailTemplates"]').attributes('aria-current')).toBe('page')
  })

  it('hides the tab bar for single-area groups like recurring invoices', async () => {
    const { wrapper } = await open('/settings/recurring')
    expect(wrapper.get('h1').text()).toBe('Wiederkehrende Rechnungen')
    expect(wrapper.find('[data-testid="settings-tabs"]').exists()).toBe(false)
  })

  it('shows the backup settings as a tab of Daten & Export on desktop with exactly one h1', async () => {
    session.desktop = true
    const { wrapper } = await open('/settings/backup')
    expect(wrapper.findAll('h1')).toHaveLength(1)
    expect(wrapper.get('h1').text()).toBe('Daten & Export')
    expect(wrapper.find('[data-testid="backup-settings"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="settings-tab-backup"]').attributes('aria-current')).toBe('page')
    expect(wrapper.findAll('h2').map(h => h.text())).not.toContain('Datensicherung')
  })

  it('limits tabs to permitted areas in SaaS mode and blocks transfer tabs for readers', async () => {
    session.mode = 'saas'
    session.user = { id: 'u', email: 'anna@example.com' }
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'READER' }]
    session.activeTenantId = 1

    const { wrapper: accountView } = await open('/settings/account')
    expect(accountView.get('h1').text()).toBe('Unternehmen & Konto')
    expect(accountView.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Firmendaten',
      'Konto'
    ])

    const { wrapper: exportView } = await open('/settings/export?tab=company-export')
    expect(exportView.find('[data-testid="settings-tabs"]').exists()).toBe(false)
    expect(exportView.find('[data-testid="gobd-export"]').exists()).toBe(true)
    expect(exportView.find('[data-testid="company-export-button"]').exists()).toBe(false)
  })
})
