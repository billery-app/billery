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
const cardTitle = (wrapper, id) => wrapper.get(`[data-testid="settings-group-${id}"] strong`).text()
const cardDescription = (wrapper, id) => wrapper.get(`[data-testid="settings-group-${id}"] .description`).text()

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
  it('renders the visually hidden navigation page title and no subtitle', () => {
    const wrapper = mountWithRouter()
    expect(wrapper.get('h1.nav-destination-page-title').text()).toBe('Einstellungen')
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

  it('distinguishes rendered document template, customer email and app card copy in German and English', async () => {
    const wrapper = mountWithRouter()
    expect(cardTitle(wrapper, 'company')).toBe('Firmendaten')
    expect(cardTitle(wrapper, 'documents')).toBe('Dokumentvorlagen')
    expect(cardDescription(wrapper, 'documents')).toBe('Dokumentlayouts, Textbausteine, Nummernkreise und Mahnungen')
    expect(cardTitle(wrapper, 'mail')).toBe('E-Mail-Versand')
    expect(cardDescription(wrapper, 'mail')).toBe('Absenderkonten und Kunden-E-Mail-Vorlagen')
    expect(cardTitle(wrapper, 'data')).toBe('Daten & Export')
    expect(cardDescription(wrapper, 'data')).toBe('Firmenimport, Firmenexport und GoBD-Export')
    expect(cardTitle(wrapper, 'app')).toBe('App & Hilfe')
    expect(cardDescription(wrapper, 'app')).toBe('Sprache, Updates und Hilfe')

    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(cardTitle(wrapper, 'company')).toBe('Company details')
    expect(cardTitle(wrapper, 'documents')).toBe('Document templates')
    expect(cardDescription(wrapper, 'documents')).toBe('Document layouts, text snippets, number ranges and reminders')
    expect(cardTitle(wrapper, 'mail')).toBe('Email delivery')
    expect(cardDescription(wrapper, 'mail')).toBe('Sender accounts and customer email templates')
    expect(cardTitle(wrapper, 'data')).toBe('Data & export')
    expect(cardDescription(wrapper, 'data')).toBe('Company import, company export and GoBD export')
    expect(cardTitle(wrapper, 'app')).toBe('App & help')
    expect(cardDescription(wrapper, 'app')).toBe('Language, Updates, and Help')
  })

  it('keeps demo links and descriptions in sync and includes backup only on desktop', async () => {
    session.demo = true
    const demoWrapper = mountWithRouter()
    expect(items('app')).toEqual(['language', 'help'])
    expect(cardDescription(demoWrapper, 'app')).not.toContain('Updates')

    session.desktop = true
    const wrapper = mountWithRouter()
    expect(items('data')).toEqual(['export', 'companyExport', 'companyImport', 'backup'])
    expect(group('data').areas.at(-1).to).toBe('/settings/backup')
    expect(cardDescription(wrapper, 'data')).toBe('Firmenimport, Firmenexport, GoBD-Export und Datensicherung')
    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(cardDescription(wrapper, 'data')).toBe('Company import, company export, GoBD export and backups')
  })
})

describe('SettingsView in SaaS mode', () => {
  it.each(['BOOKKEEPER', 'ACCOUNTANT'])('renders 5 cards without mail and limits %s copy to own role and available actions', async role => {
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
    expect(cardTitle(wrapper, 'company')).toBe('Unternehmen & Konto')
    expect(cardDescription(wrapper, 'company')).toBe('Firmendaten sowie Ihr Konto und Ihre Rolle')
    expect(cardDescription(wrapper, 'documents')).toBe('Dokumentlayouts und Textbausteine')
    expect(cardDescription(wrapper, 'data')).toBe('GoBD-Export für die Betriebsprüfung')
    expect(cardDescription(wrapper, 'app')).toBe('Sprache und Hilfe')

    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(cardTitle(wrapper, 'company')).toBe('Company & account')
    expect(cardDescription(wrapper, 'company')).toBe('Company details, your account and your role')
    expect(cardDescription(wrapper, 'documents')).toBe('Document layouts and text snippets')
    expect(cardDescription(wrapper, 'data')).toBe('GoBD export for tax audits')
    expect(cardDescription(wrapper, 'app')).toBe('Language and Help')
    expect(items('data')).toEqual(['export'])
  })

  it('renders 4 cards for READER without the data card and without any text promising a GoBD export', async () => {
    saasAs('READER')
    const wrapper = mountWithRouter()
    expect(wrapper.findAll('.settings-card').map(card => card.attributes('data-group'))).toEqual([
      'company',
      'documents',
      'recurring',
      'app'
    ])
    expect(wrapper.find('[data-testid="settings-group-data"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="settings-group-mail"]').exists()).toBe(false)
    expect(group('data')).toBeUndefined()
    expect(wrapper.text()).not.toContain('GoBD')
    expect(cardDescription(wrapper, 'company')).toBe('Firmendaten sowie Ihr Konto und Ihre Rolle')
    expect(cardDescription(wrapper, 'documents')).toBe('Dokumentlayouts und Textbausteine')

    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="settings-group-data"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('GoBD')
  })

  it.each(['OWNER', 'ADMIN'])('renders 6 cards for %s and distinguishes own role from team role management in both languages', async role => {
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
    expect(cardDescription(wrapper, 'company')).toBe('Firmendaten, Ihre Rolle im Konto sowie Team und Rollen verwalten')
    expect(cardDescription(wrapper, 'data')).toBe(
      role === 'OWNER'
        ? 'Firmenimport, Firmenexport und GoBD-Export'
        : 'GoBD-Export für die Betriebsprüfung'
    )
    expect(items('company')).toEqual(['owners', 'account', 'team'])
    expect(items('documents')).toEqual(['templates', 'snippets', 'numbers', 'reminders'])
    expect(items('mail')).toEqual(['mail', 'mailTemplates'])
    expect(items('data')).toEqual(role === 'OWNER' ? ['export', 'companyExport', 'companyImport'] : ['export'])

    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(cardTitle(wrapper, 'company')).toBe('Company & account')
    expect(cardDescription(wrapper, 'company')).toBe('Company details, your account role, and team role management')
    expect(cardDescription(wrapper, 'data')).toBe(
      role === 'OWNER'
        ? 'Company import, company export and GoBD export'
        : 'GoBD export for tax audits'
    )
  })

  it('includes legal notices only when configured in either mode', async () => {
    saasAs('READER')
    const wrapper = mountWithRouter()
    expect(cardDescription(wrapper, 'app')).not.toContain('Impressum & Datenschutz')
    session.legal.privacyUrl = 'https://example.com/privacy'
    await wrapper.vm.$nextTick()
    expect(cardDescription(wrapper, 'app')).toContain('Impressum & Datenschutz')
    session.mode = 'selfhost'
    await wrapper.vm.$nextTick()
    expect(cardDescription(wrapper, 'app')).toContain('Impressum & Datenschutz')
    session.legal.privacyUrl = ''
    await wrapper.vm.$nextTick()
    expect(cardDescription(wrapper, 'app')).not.toContain('Impressum & Datenschutz')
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
