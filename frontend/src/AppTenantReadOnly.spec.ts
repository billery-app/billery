import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from './services/platform/baseService.js'
import { session } from './services/platform/session.js'
import { applyLanguage } from './i18n/index.js'
import App from './App.vue'

vi.mock('./services/platform/baseService.js', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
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

/** The persistent notice of a company that is not active (#174). */
const BANNER = '[data-testid="tenant-readonly-banner"]'

/** The shell's other parts are not under test here. */
const STUBS = {
  RouterLink: { template: '<a><slot /></a>' },
  RouterView: true,
  SpotlightSearch: true,
  AccountMenu: true,
  NoTenantNotice: true,
  WelcomeLanguageDialog: true,
  OwnerModal: true,
  UpdateBanner: true,
  RecurringDraftsBanner: true,
  LegalNotice: true,
  GuidedTourBar: true,
  ToastHost: true,
  ConfirmHost: true,
  SaasFeedback: true
}

function signIn(status: string, role: string): void {
  session.mode = 'saas'
  session.status = 'ready'
  session.activeTenantId = 1 as never
  session.memberships = [{ tenantId: 1, tenantName: 'Firma', role, status }] as never
}

async function render(): Promise<VueWrapper> {
  const wrapper = mount(App, {
    attachTo: document.body,
    global: {
      stubs: STUBS,
      mocks: {
        $route: { path: '/', meta: {} },
        $router: { isReady: () => Promise.resolve(), push: vi.fn() }
      }
    }
  })
  await flushPromises()
  return wrapper
}

/** What the notice says in German and English, in its own words for the status. */
const EXPECTED: Record<string, { de: { says: RegExp[]; not: RegExp }; en: { says: RegExp[]; not: RegExp } }> = {
  CLOSED: {
    de: { says: [/geschlossen/i, /lesen|lesbar|lesemodus/i, /export/i, /verlass|austr/i], not: /gesperrt/i },
    en: { says: [/closed/i, /read/i, /export/i, /leave/i], not: /suspended/i }
  },
  SUSPENDED: {
    de: { says: [/gesperrt/i, /lesen|lesbar|lesemodus/i, /export/i, /verlass|austr/i], not: /geschlossen/i },
    en: { says: [/suspended/i, /read/i, /export/i, /leave/i], not: /closed/i }
  }
}

describe('notice of a closed or suspended company in the app shell (#174)', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    vi.mocked(apiClient.get).mockResolvedValue({ data: {} })
  })

  afterEach(() => {
    applyLanguage('de')
    session.mode = 'selfhost'
    session.status = 'loading'
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it('shows a status-specific notice in German and English for every role, and none while active', async () => {
    signIn('ACTIVE', 'OWNER')
    const active = await render()
    expect(active.find(BANNER).exists(), 'ACTIVE: no notice').toBe(false)
    active.unmount()

    for (const status of ['CLOSED', 'SUSPENDED']) {
      for (const role of ['OWNER', 'ACCOUNTANT', 'READER']) {
        for (const language of ['de', 'en'] as const) {
          applyLanguage(language)
          signIn(status, role)
          const wrapper = await render()
          const label = `${status} ${role} ${language}`
          expect(wrapper.find(BANNER).exists(), label).toBe(true)
          const banner = wrapper.find(BANNER)
          expect(banner.isVisible(), label).toBe(true)
          const text = banner.text()
          for (const word of EXPECTED[status][language].says) expect(text, label).toMatch(word)
          expect(text, label).not.toMatch(EXPECTED[status][language].not)
          wrapper.unmount()
        }
      }
    }
  })
})
