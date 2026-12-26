import { flushPromises, shallowMount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import App from './App.vue'
import AccountMenu from './components/shell/AccountMenu.vue'
import { session } from './services/platform/session.js'

vi.mock('./utils/tour/tour.js', () => ({
  maybeStartTour: vi.fn().mockResolvedValue(undefined),
  runTour: vi.fn(),
  runGuidedTour: vi.fn()
}))
vi.mock('./utils/tour/firstRun.ts', () => ({
  shouldAskLanguage: vi.fn(() => false),
  shouldOfferOwner: vi.fn().mockResolvedValue(false)
}))

const NO_LEGAL = { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' }

/** Mounts the shell with its children stubbed, on a router with one page. */
async function mountApp() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', component: { template: '<div />' } }]
  })
  await router.push('/')
  await router.isReady()
  const wrapper = shallowMount(App, { global: { plugins: [router] } })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  session.status = 'ready'
  session.demo = false
  session.legal = { ...NO_LEGAL }
  session.invitations = []
})

afterEach(() => {
  session.mode = 'selfhost'
  session.desktop = false
  session.status = 'loading'
  session.user = null
  session.memberships = []
  session.activeTenantId = null
})

describe('App account menu (company switcher with "create a company")', () => {
  it('is shown in SaaS', async () => {
    session.mode = 'saas'
    session.desktop = false
    session.user = { id: 'u', email: 'anna@example.com' }
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' }]
    session.activeTenantId = 1

    const wrapper = await mountApp()

    expect(wrapper.findComponent(AccountMenu).exists()).toBe(true)
  })

  it.each([
    ['self-host', false],
    ['desktop', true]
  ])('is not rendered in %s', async (_name, desktop) => {
    session.mode = 'selfhost'
    session.desktop = desktop

    const wrapper = await mountApp()

    expect(wrapper.findComponent(AccountMenu).exists()).toBe(false)
  })
})
