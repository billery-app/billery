import { describe, it, expect, afterEach } from 'vitest'
import { applyLanguage } from '../i18n/index.js'
import { mount } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import { visibleGroups } from '../utils/settingsAreas.js'
import SettingsView from './SettingsView.vue'
import { session } from '../services/platform/session.js'

function mountWithRouter() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: { template: '<div />' } },
      { path: '/settings', component: SettingsView },
      { path: '/:pathMatch(.*)*', component: { template: '<div />' } }
    ]
  })
  return mount(SettingsView, { global: { plugins: [router] } })
}

const group = id => visibleGroups().find(item => item.id === id)
const items = id => group(id).areas.map(area => area.id)

/** Signs in a SaaS user with the given role in company 1. */
function saasAs(role) {
  session.mode = 'saas'
  session.user = { id: 'u', email: 'anna@example.com' }
  session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role }]
  session.activeTenantId = 1
}

afterEach(() => {
  applyLanguage('de')
  session.demo = false
  session.version = ''
  session.availableUpdate = ''
  session.mode = 'selfhost'
  session.user = null
  session.memberships = []
  session.activeTenantId = null
  session.desktop = false
  session.legal = { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' }
})

describe('SettingsView', () => {
  it('renders the page title and no subtitle', () => {
    const wrapper = mountWithRouter()
    expect(wrapper.find('h1').text()).toBe('Einstellungen')
    expect(wrapper.find('.view-header p').exists()).toBe(false)
  })

  it('offers six action cards linking directly to their first settings tab without popups or placeholders', () => {
    const wrapper = mountWithRouter()
    const cards = wrapper.findAll('.settings-card')
    expect(cards.map(card => card.attributes('href'))).toEqual([
      '/owners',
      '/templates',
      '/settings/recurring',
      '/settings/mail',
      '/settings/export',
      '/settings/language'
    ])
    for (const card of cards) {
      expect(card.get('img').attributes('src')).toBeTruthy()
      expect(card.get('strong').text()).toBeTruthy()
      expect(card.get('.description').text()).toBeTruthy()
      expect(card.find('.chevron').exists()).toBe(true)
    }
    expect(wrapper.find('dialog, form').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Demnächst verfügbar')
    expect(items('company')).toEqual(['owners'])
    expect(items('documents')).toEqual(['templates', 'snippets', 'numbers', 'reminders'])
    expect(items('recurring')).toEqual(['recurring'])
    expect(items('mail')).toEqual(['mail', 'mailTemplates'])
    expect(items('data')).toEqual(['export', 'companyExport', 'companyImport'])
    expect(items('app')).toEqual(['language', 'updates', 'help'])
  })

  it('distinguishes document layout, customer emails and update checks in both languages', async () => {
    const wrapper = mountWithRouter()
    expect(group('documents').description).toContain('Layouts')
    expect(group('mail').description).toContain('Betreff')
    expect(group('app').areas[1].description).toContain('Nach Updates suchen')
    expect(group('app').areas[2].description).not.toMatch(/version/i)
    expect(wrapper.get('[data-testid="settings-group-company"] strong').text()).toBe('Firmendaten')
    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(wrapper.get('[data-testid="settings-group-company"] strong').text()).toBe('Company details')
    expect(wrapper.get('[data-testid="settings-group-documents"] .description').text()).toBe(
      'Layouts, text snippets, number ranges and reminders'
    )
    expect(wrapper.get('[data-testid="settings-group-mail"] strong').text()).toBe('Email delivery')
    expect(wrapper.get('[data-testid="settings-group-mail"] .description').text()).toContain('subject lines')
    expect(group('documents').areas[0].title).toBe('Templates & layouts')
    expect(group('app').areas[1].description).toContain('Check for updates')
    expect(group('app').areas[2].description).not.toMatch(/version/i)
    expect(group('data').title).toBe('Data & export')
  })

  it('keeps demo links and descriptions in sync and includes backup only on desktop', async () => {
    session.demo = true
    expect(items('app')).toEqual(['language', 'help'])
    expect(group('app').description).not.toContain('Updates')
    session.desktop = true
    const wrapper = mountWithRouter()
    expect(items('data')).toEqual(['export', 'companyExport', 'companyImport', 'backup'])
    expect(group('data').areas.at(-1).to).toBe('/settings/backup')
    expect(wrapper.get('[data-testid="settings-group-data"] .description').text()).toBe(
      'Firmenimport, Firmenexport, GoBD-Export und Datensicherung'
    )
    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(wrapper.get('[data-testid="settings-group-data"] .description').text()).toBe(
      'Company import, company export, GoBD export and backups'
    )
  })
})

describe('SettingsView in SaaS mode', () => {
  it.each(['ACCOUNTANT', 'READER'])('renders 5 cards without mail and limits %s tabs and summaries', async role => {
    saasAs(role)
    const wrapper = mountWithRouter()
    expect(wrapper.findAll('.settings-card').map(card => card.attributes('data-group'))).toEqual([
      'company',
      'documents',
      'recurring',
      'data',
      'app'
    ])
    expect(wrapper.find('[data-testid="settings-group-mail"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="settings-group-company"] strong').text()).toBe('Unternehmen & Konto')
    expect(wrapper.get('[data-testid="settings-group-company"] .description').text()).toBe(
      'Firmendaten und persönliches Konto'
    )
    expect(wrapper.get('[data-testid="settings-group-documents"] .description').text()).toBe(
      'Layouts und Textbausteine'
    )
    expect(wrapper.get('[data-testid="settings-group-data"] .description').text()).toBe(
      'GoBD-Export für die Betriebsprüfung'
    )
    expect(items('company')).toEqual(['owners', 'account'])
    expect(items('documents')).toEqual(['templates', 'snippets'])
    expect(items('recurring')).toEqual(['recurring'])
    expect(group('mail')).toBeUndefined()
    expect(items('data')).toEqual(['export'])
    expect(items('app')).toEqual(['language', 'help'])

    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(wrapper.get('[data-testid="settings-group-company"] .description').text()).toBe(
      'Company details and personal account'
    )
    expect(wrapper.get('[data-testid="settings-group-documents"] .description').text()).toBe(
      'Layouts and text snippets'
    )
    expect(wrapper.get('[data-testid="settings-group-data"] .description').text()).toBe(
      'GoBD export for tax audits'
    )
  })

  it.each(['OWNER', 'ADMIN'])('renders 6 cards for %s and distinguishes team management from transfer access', async role => {
    saasAs(role)
    const wrapper = mountWithRouter()
    expect(wrapper.findAll('.settings-card').map(card => card.attributes('data-group'))).toEqual([
      'company',
      'documents',
      'recurring',
      'mail',
      'data',
      'app'
    ])
    expect(wrapper.get('[data-testid="settings-group-company"] .description').text()).toBe(
      'Firmendaten, persönliches Konto und Team'
    )
    expect(wrapper.get('[data-testid="settings-group-data"] .description').text()).toBe(
      role === 'OWNER'
        ? 'Firmenimport, Firmenexport und GoBD-Export'
        : 'GoBD-Export für die Betriebsprüfung'
    )
    expect(items('company')).toEqual(['owners', 'account', 'team'])
    expect(items('documents')).toEqual(['templates', 'snippets', 'numbers', 'reminders'])
    expect(items('mail')).toEqual(['mail', 'mailTemplates'])
    expect(items('data')).toEqual(role === 'OWNER' ? ['export', 'companyExport', 'companyImport'] : ['export'])
    expect(group('company').areas[1].description).toContain('Rolle einsehen')
    expect(group('company').areas[2].description).toContain('Rollen verwalten')
    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(wrapper.get('[data-testid="settings-group-company"] strong').text()).toBe('Company & account')
    expect(wrapper.get('[data-testid="settings-group-company"] .description').text()).toBe(
      'Company details, personal account and team'
    )
    expect(wrapper.get('[data-testid="settings-group-data"] .description').text()).toBe(
      role === 'OWNER'
        ? 'Company import, company export and GoBD export'
        : 'GoBD export for tax audits'
    )
    expect(group('company').areas[1].description).toContain('your email address and role')
    expect(group('company').areas[2].description).toContain('manage their roles')
  })

  it('includes legal notices only when configured in either mode', () => {
    saasAs('READER')
    expect(items('app')).not.toContain('legal')
    session.legal.privacyUrl = 'https://example.com/privacy'
    expect(items('app')).toContain('legal')
    session.mode = 'selfhost'
    expect(items('app')).toContain('legal')
    session.legal.privacyUrl = ''
    expect(items('app')).not.toContain('legal')
  })

  it('shows the compact version and links to updates with a badge only in self-host/desktop', async () => {
    session.mode = 'selfhost'
    session.version = '0.2.0'
    const wrapper = mountWithRouter()
    expect(wrapper.get('[data-testid="app-version"]').text()).toBe('v0.2.0')
    expect(wrapper.find('[data-testid="app-version-update"]').exists()).toBe(false)

    session.availableUpdate = '0.3.0'
    await wrapper.vm.$nextTick()
    const link = wrapper.get('[data-testid="app-version-update"]')
    expect(link.attributes('href')).toBe('/settings/updates')
    expect(link.attributes('title')).toBe('Update v0.3.0 verfügbar')
    expect(link.text()).toContain('v0.2.0')
    expect(link.find('.update-dot').text()).toBe('!')

    session.demo = true
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="app-version-update"]').exists()).toBe(false)
    session.demo = false

    saasAs('READER')
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="app-version-update"]').exists()).toBe(false)

    session.version = 'dev'
    await wrapper.vm.$nextTick()
    expect(wrapper.get('[data-testid="app-version"]').text()).toBe('dev')

    session.version = ''
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="app-version"]').exists()).toBe(false)
  })
})
