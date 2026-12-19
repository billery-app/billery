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

vi.mock('../services/api/recurringPlanService.ts', () => ({
  INTERVALS: [1, 3, 6, 12],
  default: { list: vi.fn(() => Promise.resolve([])) }
}))

vi.mock('../services/api/invoiceService.js', () => ({
  default: { getInvoicePage: vi.fn(() => Promise.resolve({ data: { items: [] } })) }
}))

function saasAs(role) {
  session.mode = 'saas'
  session.user = { id: 'u', email: 'anna@example.com' }
  session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role }]
  session.activeTenantId = 1
}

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
    expect(wrapper.find('[data-testid="company-import"]').exists()).toBe(false)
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

    await wrapper.get('[data-testid="settings-tab-companyImport"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="company-import"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="company-export-button"]').exists()).toBe(false)
  })

  it.each([
    ['/settings/export?tab=company-export', 'company-export-button', 'settings-tab-companyExport'],
    ['/settings/export?tab=company-import', 'company-import', 'settings-tab-companyImport'],
    ['/settings/export#company-export', 'company-export-button', 'settings-tab-companyExport'],
    ['/settings/export#company-import', 'company-import', 'settings-tab-companyImport']
  ])('opens %s directly for self-host and SaaS OWNER', async (path, testId, tabTestId) => {
    const { wrapper: selfhostView } = await open(path)
    expect(selfhostView.find(`[data-testid="${testId}"]`).exists()).toBe(true)
    expect(selfhostView.find('[data-testid="gobd-export"]').exists()).toBe(false)
    expect(selfhostView.get(`[data-testid="${tabTestId}"]`).attributes('aria-current')).toBe('page')

    saasAs('OWNER')
    const { wrapper: ownerView } = await open(path)
    expect(ownerView.find(`[data-testid="${testId}"]`).exists()).toBe(true)
    expect(ownerView.find('[data-testid="gobd-export"]').exists()).toBe(false)
    expect(ownerView.get(`[data-testid="${tabTestId}"]`).attributes('aria-current')).toBe('page')
  })

  it('splits mail accounts and mail templates into tabs, supports ?tab=templates and #mail-templates, and switches tabs', async () => {
    const { wrapper } = await open('/settings/mail')
    expect(wrapper.get('h1').text()).toBe('E-Mail-Versand')
    expect(wrapper.find('[data-testid="mail-account-form"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="mail-template-form"]').exists()).toBe(false)

    await wrapper.get('[data-testid="settings-tab-mailTemplates"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="mail-account-form"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="mail-template-form"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="settings-tab-mailTemplates"]').attributes('aria-current')).toBe('page')

    await wrapper.get('[data-testid="settings-tab-mail"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="mail-account-form"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="mail-template-form"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="settings-tab-mail"]').attributes('aria-current')).toBe('page')

    for (const path of ['/settings/mail?tab=templates', '/settings/mail#mail-templates']) {
      const { wrapper: deepView } = await open(path)
      expect(deepView.find('[data-testid="mail-account-form"]').exists()).toBe(false)
      expect(deepView.find('[data-testid="mail-template-form"]').exists()).toBe(true)
      expect(deepView.get('[data-testid="settings-tab-mailTemplates"]').attributes('aria-current')).toBe('page')
    }
  })

  it('hides the tab bar for single-area groups and forwards ?create=1 only when writing is permitted', async () => {
    const { wrapper } = await open('/settings/recurring')
    expect(wrapper.get('h1').text()).toBe('Wiederkehrende Rechnungen')
    expect(wrapper.find('[data-testid="settings-tabs"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="recurring-plan"]').exists()).toBe(false)

    const { wrapper: createView } = await open('/settings/recurring?create=1')
    expect(createView.find('[data-testid="recurring-plan"]').exists()).toBe(true)

    saasAs('READER')
    const { wrapper: readerView } = await open('/settings/recurring?create=1')
    expect(readerView.find('[data-testid="recurring-plan"]').exists()).toBe(false)
    expect(readerView.find('[data-testid="recurring-new"]').exists()).toBe(false)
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

  it.each(['ADMIN', 'READER'])('blocks company transfer queries and legacy hashes for SaaS %s', async role => {
    saasAs(role)

    for (const path of [
      '/settings/export?tab=company-export',
      '/settings/export?tab=company-import',
      '/settings/export#company-export',
      '/settings/export#company-import'
    ]) {
      const { wrapper: exportView } = await open(path)
      expect(exportView.find('[data-testid="settings-tabs"]').exists()).toBe(false)
      expect(exportView.find('[data-testid="gobd-export"]').exists()).toBe(true)
      expect(exportView.find('[data-testid="company-export-button"]').exists()).toBe(false)
      expect(exportView.find('[data-testid="company-import"]').exists()).toBe(false)
    }
  })

  it('limits tabs to permitted areas in SaaS mode for READER and ADMIN', async () => {
    saasAs('READER')
    const { wrapper: readerAccount } = await open('/settings/account')
    expect(readerAccount.get('h1').text()).toBe('Unternehmen & Konto')
    expect(readerAccount.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Firmendaten',
      'Konto'
    ])

    saasAs('ADMIN')
    const { wrapper: adminAccount } = await open('/settings/account')
    expect(adminAccount.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Firmendaten',
      'Konto',
      'Team & Zugriff'
    ])
    const { wrapper: adminMail } = await open('/settings/mail')
    expect(adminMail.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Absenderkonten',
      'E-Mail-Vorlagen'
    ])
  })
})
