import { describe, it, expect, afterEach, vi } from 'vitest'
import { applyLanguage } from '../i18n/index.js'
import { mount } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import { SETTINGS_GROUPS, visibleGroups } from '../utils/settingsAreas.js'
import SettingsView from './SettingsView.vue'
import { session } from '../services/platform/session.js'

function mountWithRouter() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: { template: '<div />' } },
      { path: '/settings', component: SettingsView },
      ...SETTINGS_GROUPS.map(({ id }) => ({
        path: '/settings/group/' + id, component: SettingsView, meta: { group: id }
      })),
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
  vi.unstubAllGlobals()
  applyLanguage('de')
  session.demo = false
  session.version = ''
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

  it('offers six action groups without embedding forms or planned actions on the overview', () => {
    const wrapper = mountWithRouter()
    const cards = wrapper.findAll('.settings-card')
    expect(cards.map(card => card.attributes('href'))).toEqual(
      ['company', 'documents', 'recurring', 'mail', 'data', 'app'].map(id => '/settings/group/' + id)
    )
    for (const card of cards) {
      expect(card.get('img').attributes('src')).toBeTruthy()
      expect(card.get('strong').text()).toBeTruthy()
      expect(card.get('.description').text()).toBeTruthy()
      expect(card.find('.chevron').exists()).toBe(true)
    }
    expect(wrapper.find('dialog, form, .planned').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Demnächst verfügbar')
    expect(items('company')).toEqual(['owners', 'tax', 'bank'])
    expect(items('documents')).toEqual(['templates', 'snippets', 'numbers', 'reminders'])
    expect(items('recurring')).toEqual(['recurring', 'newPlan'])
    expect(items('mail')).toEqual(['mail', 'mailTemplates'])
    expect(items('app')).toEqual(['language', 'updates', 'help'])
    expect(items('data')).toEqual(['companyImport', 'companyExport', 'export'])
    expect(group('data').planned).toEqual(['Firmenumzug', 'DATEV-Zugriffe'])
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
    expect(group('documents').areas[0].title).toBe('Templates & layouts')
    expect(group('mail').description).toContain('subject lines')
    expect(group('app').areas[1].description).toContain('Check for updates')
    expect(group('app').areas[2].description).not.toMatch(/version/i)
    expect(group('data').title).toBe('Data & export')
  })

  it('keeps demo links and descriptions in sync and includes backup only on desktop', () => {
    session.demo = true
    expect(items('app')).toEqual(['language', 'help'])
    expect(group('app').description).not.toContain('Updates')
    session.desktop = true
    expect(items('data')).toEqual(['companyImport', 'companyExport', 'export', 'backup'])
    expect(group('data').areas.at(-1).to).toBe('/settings/backup')
  })
})

describe('SettingsView in SaaS mode', () => {
  it.each(['ACCOUNTANT', 'READER'])('limits the %s menus and summaries to available actions', role => {
    saasAs(role)
    expect(items('company')).toEqual(['owners', 'account'])
    expect(group('company').description).not.toContain('Team')
    expect(items('documents')).toEqual(['templates', 'snippets'])
    expect(group('documents').description).not.toContain('Mahnungen')
    expect(items('recurring')).toEqual(role === 'READER' ? ['recurring'] : ['recurring', 'newPlan'])
    expect(group('mail')).toBeUndefined()
    expect(items('data')).toEqual(['export'])
    expect(group('data').planned).toEqual([])
    expect(group('data').description).toBe('GoBD-Export für die Betriebsprüfung')
    expect(items('app')).toEqual(['language', 'help'])
  })

  it.each(['OWNER', 'ADMIN'])('combines company, account and team for %s but restricts transfers', role => {
    saasAs(role)
    expect(items('company')).toEqual(['owners', 'account', 'team'])
    expect(items('documents')).toEqual(['templates', 'snippets', 'numbers', 'reminders'])
    expect(items('mail')).toEqual(['mail', 'mailTemplates'])
    expect(items('data')).toEqual(role === 'OWNER' ? ['companyImport', 'companyExport', 'export'] : ['export'])
    expect(group('company').areas[1].description).toContain('Rolle einsehen')
    expect(group('company').areas[2].description).toContain('Rollen verwalten')
    applyLanguage('en')
    expect(group('company').title).toBe('Company & account')
    expect(group('company').areas[1].description).toContain('your email address and role')
  })

  it('opens the SaaS company menu as a mobile page with only permitted links', async () => {
    saasAs('OWNER')
    vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() }))
    vi.stubGlobal('scrollTo', vi.fn())
    const wrapper = mountWithRouter()
    await wrapper.vm.$router.push('/settings/group/company')
    expect(wrapper.find('dialog, .settings-grid').exists()).toBe(false)
    expect(wrapper.get('h1').text()).toBe('Unternehmen & Konto')
    expect(wrapper.get('.back-link').attributes('href')).toBe('/settings')
    const links = () => wrapper.findAll('.menu-item').map(link => link.attributes('href'))
    expect(links()).toEqual(['/owners', '/settings/account', '/settings/team'])
    saasAs('READER')
    await wrapper.vm.$nextTick()
    expect(links()).toEqual(['/owners', '/settings/account'])
    wrapper.unmount()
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

  it('shows the version of the backend, the reference for support and updates', async () => {
    saasAs('READER')
    session.version = '0.2.0'
    const wrapper = mountWithRouter()
    expect(wrapper.get('[data-testid="app-version"]').text()).toBe('Billery-Version 0.2.0')
    session.version = ''
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="app-version"]').exists()).toBe(false)
  })
})
