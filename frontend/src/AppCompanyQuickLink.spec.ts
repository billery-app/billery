import { flushPromises, mount, type DOMWrapper, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import { session } from './services/platform/session.js'
import { applyLanguage } from './i18n/index.js'
import AccountSettings from './components/settings/AccountSettings.vue'
import App from './App.vue'

vi.mock('./services/platform/baseService.js', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
vi.mock('./services/platform/authService.js', () => ({
  openTenant: vi.fn(),
  setActiveTenant: vi.fn(),
  signOut: vi.fn()
}))
vi.mock('./services/api/teamService.js', () => ({
  default: { acceptInvitation: vi.fn(), createTenant: vi.fn() }
}))
vi.mock('./composables/useToast.ts', () => ({ showToast: vi.fn() }))
vi.mock('./utils/tour/tour.js', () => ({
  maybeStartTour: vi.fn().mockResolvedValue(undefined),
  runTour: vi.fn(),
  runGuidedTour: vi.fn()
}))
vi.mock('./utils/tour/firstRun.ts', () => ({
  shouldAskLanguage: vi.fn(() => false),
  shouldOfferOwner: vi.fn().mockResolvedValue(false)
}))

/**
 * The real navbar with the real AccountMenu and NoTenantNotice; only parts that are not about the
 * company shortcut are stubbed.
 */
const STUBS = {
  SpotlightSearch: true,
  WelcomeLanguageDialog: true,
  OwnerModal: true,
  UpdateBanner: true,
  RecurringDraftsBanner: true,
  LegalNotice: true,
  GuidedTourBar: true,
  ToastHost: true,
  ConfirmHost: true,
  SaasFeedback: true,
  DemoFeedback: true
}

const NO_LEGAL = { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' }
const ONE = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER', status: 'ACTIVE' }]
const TWO = [...ONE, { tenantId: 2, tenantName: 'Zwei AG', role: 'READER', status: 'ACTIVE' }]

function makeRouter(): Router {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: { template: '<div data-testid="home" />' } },
      { path: '/customers', component: { template: '<div />' } },
      { path: '/invoices', component: { template: '<div />' } },
      { path: '/articles-services', component: { template: '<div />' } },
      { path: '/settings', component: { template: '<div />' }, meta: { settings: true } },
      { path: '/settings/account', component: AccountSettings, meta: { settings: true } }
    ]
  })
}

/** A signed-in SaaS user without any company: the state right after the first sign-in. */
function noTenant(): void {
  session.mode = 'saas'
  session.status = 'no-tenant'
  session.user = { id: 'u', email: 'anna@example.com' } as never
  session.memberships = []
  session.invitations = []
  session.activeTenantId = null
}

/** A signed-in SaaS user after the initial company setup. */
function ready(memberships: typeof ONE): void {
  session.mode = 'saas'
  session.status = 'ready'
  session.user = { id: 'u', email: 'anna@example.com' } as never
  session.memberships = memberships as never
  session.invitations = []
  session.activeTenantId = 1 as never
}

async function render(path = '/'): Promise<VueWrapper> {
  const router = makeRouter()
  await router.push(path)
  const wrapper = mount(App, { attachTo: document.body, global: { plugins: [router], stubs: STUBS } })
  await router.isReady()
  await flushPromises()
  return wrapper
}

/** Every clickable element in the top navbar whose text is the given label. */
function navbarActions(wrapper: VueWrapper, label: string): DOMWrapper<Element>[] {
  return wrapper
    .findAll('nav.navbar button, nav.navbar a, nav.navbar summary, nav.navbar [role="button"]')
    .filter(element => element.text().trim() === label)
}

describe('"Unternehmen anlegen" in the top-right navbar only during the initial setup', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    session.desktop = false
    session.demo = false
    session.legal = { ...NO_LEGAL }
  })

  afterEach(() => {
    applyLanguage('de')
    session.mode = 'selfhost'
    session.status = 'loading'
    session.user = null
    session.memberships = []
    session.invitations = []
    session.activeTenantId = null
    session.legal = { ...NO_LEGAL }
    document.body.innerHTML = ''
  })

  it('without a company offers a visible navbar action that focuses the one existing form', async () => {
    noTenant()
    const wrapper = await render()

    expect(wrapper.find('[data-testid="create-tenant"]').exists(), 'NoTenantNotice shows its form').toBe(true)
    const actions = navbarActions(wrapper, 'Unternehmen anlegen')
    expect(actions.length, 'one "Unternehmen anlegen" action in the navbar').toBe(1)
    expect(actions[0].isVisible()).toBe(true)

    await actions[0].trigger('click')
    await flushPromises()

    expect(wrapper.findAll('[data-testid="create-tenant"]').length, 'no second form').toBe(1)
    expect(document.activeElement?.id, 'the name field of NoTenantNotice has the focus').toBe('tenant-name')
    wrapper.unmount()
  })

  it('names the navbar action in English too', async () => {
    applyLanguage('en')
    noTenant()
    const wrapper = await render()

    expect(navbarActions(wrapper, 'Create a company').length).toBe(1)
    wrapper.unmount()
  })

  it('after the initial setup shows no "Unternehmen anlegen" in the navbar, with one or several companies', async () => {
    for (const memberships of [ONE, TWO]) {
      ready(memberships)
      const wrapper = await render()
      const label = `${memberships.length} companies`

      expect(wrapper.find('.account-menu').exists(), `${label}: account menu`).toBe(true)
      expect(navbarActions(wrapper, 'Unternehmen anlegen').length, label).toBe(0)
      expect(wrapper.find('nav.navbar [data-testid="create-tenant"]').exists(), label).toBe(false)
      expect(wrapper.find('nav.navbar').text(), label).not.toContain('Unternehmen anlegen')
      wrapper.unmount()
    }
  })

  it('keeps the company switcher in the navbar with several companies', async () => {
    ready(TWO)
    const wrapper = await render()

    expect(wrapper.find('nav.navbar select').exists()).toBe(true)
    expect(wrapper.findAll('nav.navbar option').map(o => o.text())).toEqual(['Eins GmbH', 'Zwei AG'])
    wrapper.unmount()
  })

  it('keeps creating a further company under Einstellungen → Konto', async () => {
    ready(ONE)
    const wrapper = await render('/settings/account')

    expect(wrapper.find('main [data-testid="account-settings"]').exists()).toBe(true)
    expect(wrapper.find('main [data-testid="create-tenant"]').exists()).toBe(true)
    expect(wrapper.findAll('[data-testid="create-tenant"]').length).toBe(1)
    wrapper.unmount()
  })
})
