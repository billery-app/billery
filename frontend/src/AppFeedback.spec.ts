import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from './services/platform/baseService.js'
import { session } from './services/platform/session.js'
import { showToast } from './composables/useToast.ts'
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

const TOGGLE = '[data-testid="saas-feedback-toggle"]'

/** The shell's other parts are not under test here; the feedback badges stay real. */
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
  ConfirmHost: true
}

/** `GET /api/feedback` (SaaS) and `GET /api/demo/feedback` (demo) answer with these states. */
function serve(saas: unknown, demo: unknown = { enabled: false, maxLength: 2000 }): void {
  vi.mocked(apiClient.get).mockImplementation(async (url: string) => {
    if (url === '/feedback') {
      if (saas instanceof Error) throw saas
      return { data: saas }
    }
    if (url === '/demo/feedback') return { data: demo }
    return { data: {} }
  })
}

function signIn(role = 'OWNER'): void {
  session.mode = 'saas'
  session.status = 'ready'
  session.activeTenantId = 't1'
  session.memberships = [{ tenantId: 't1', tenantName: 'Firma', role }] as never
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

/** The panel the toggle names in `aria-controls`. */
function panelOf(wrapper: VueWrapper) {
  const id = wrapper.get(TOGGLE).attributes('aria-controls')
  expect(id).toBeTruthy()
  return wrapper.find(`#${id}`)
}

async function open(wrapper: VueWrapper) {
  expect(wrapper.find(TOGGLE).exists()).toBe(true)
  await wrapper.get(TOGGLE).trigger('click')
  await flushPromises()
  const panel = panelOf(wrapper)
  expect(panel.exists()).toBe(true)
  return panel
}

describe('SaaS feedback badge in the app shell', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    serve({ enabled: true, maxLength: 1500 })
  })

  afterEach(() => {
    session.mode = 'selfhost'
    session.status = 'loading'
    session.demo = false
    session.activeTenantId = null
    session.memberships = []
    session.legal.privacyUrl = ''
    document.body.innerHTML = ''
  })

  it.each(['OWNER', 'ADMIN', 'ACCOUNTANT', 'READER'])('shows the badge on every main page for %s', async role => {
    signIn(role)
    const wrapper = await render()
    expect(apiClient.get).toHaveBeenCalledWith('/feedback')
    expect(wrapper.find(TOGGLE).exists()).toBe(true)
    expect(wrapper.get(TOGGLE).isVisible()).toBe(true)
    expect(wrapper.get(TOGGLE).attributes('aria-expanded')).toBe('false')
  })

  it('stays hidden without a configured channel or when the state cannot be read', async () => {
    signIn()
    serve({ enabled: false, maxLength: 2000 })
    expect((await render()).find(TOGGLE).exists()).toBe(false)
    document.body.innerHTML = ''
    serve(new Error('503'))
    expect((await render()).find(TOGGLE).exists()).toBe(false)
  })

  it('stays hidden outside SaaS and while the SaaS session is not ready', async () => {
    session.mode = 'selfhost'
    session.status = 'ready'
    expect((await render()).find(TOGGLE).exists()).toBe(false)
    document.body.innerHTML = ''
    signIn()
    session.status = 'loading'
    expect((await render()).find(TOGGLE).exists()).toBe(false)
  })

  it('keeps the demo badge unchanged and shows no SaaS badge there', async () => {
    session.demo = true
    session.status = 'ready'
    serve({ enabled: true, maxLength: 1500 }, { enabled: true, maxLength: 2000 })
    const wrapper = await render()
    expect(wrapper.find('[data-testid="demo-feedback-toggle"]').exists()).toBe(true)
    expect(wrapper.find(TOGGLE).exists()).toBe(false)
  })

  it('opens the form with the keyboard focus in the text and closes it on Escape', async () => {
    signIn()
    const wrapper = await render()
    const panel = await open(wrapper)
    expect(wrapper.get(TOGGLE).attributes('aria-expanded')).toBe('true')
    expect(panel.isVisible()).toBe(true)
    expect(panel.find('textarea').exists()).toBe(true)
    expect(document.activeElement).toBe(panel.get('textarea').element)
    await panel.get('textarea').setValue('Halb geschrieben')
    await panel.trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(wrapper.get(TOGGLE).attributes('aria-expanded')).toBe('false')
    expect(panelOf(wrapper).exists() && panelOf(wrapper).isVisible()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get(TOGGLE).element)
    const again = await open(wrapper)
    expect((again.get('textarea').element as HTMLTextAreaElement).value).toBe('Halb geschrieben')
  })

  it('sends only the declared fields, confirms with a toast and resets message and consent', async () => {
    signIn()
    session.legal.privacyUrl = 'https://example.org/privacy'
    const wrapper = await render()
    const panel = await open(wrapper)
    expect(panel.find(`a[href="${session.legal.privacyUrl}"]`).exists()).toBe(true)
    expect(panel.get('textarea').attributes('maxlength')).toBe('1500')
    expect(panel.find('select').exists()).toBe(true)
    expect(panel.find('input[type="checkbox"]').exists()).toBe(true)
    await panel.get('textarea').setValue('  Ein CSV-Export wäre schön. ')
    await panel.get('select').setValue('idea')
    await panel.get('input[type="checkbox"]').setValue(true)
    expect(panel.find('form').exists() || panel.element.tagName === 'FORM').toBe(true)
    const form = panel.element.tagName === 'FORM' ? panel : panel.get('form')
    await form.trigger('submit')
    await flushPromises()
    expect(apiClient.post).toHaveBeenCalledWith('/feedback', {
      message: 'Ein CSV-Export wäre schön.', category: 'idea', reply: true, language: 'de'
    })
    expect(showToast).toHaveBeenCalledTimes(1)
    if (wrapper.get(TOGGLE).attributes('aria-expanded') === 'true') {
      await wrapper.get(TOGGLE).trigger('click')
      await flushPromises()
    }
    const again = await open(wrapper)
    expect(again.find('textarea').exists()).toBe(true)
    expect((again.get('textarea').element as HTMLTextAreaElement).value).toBe('')
    expect((again.get('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false)
  })

  it('shows the translated refusal in the panel and keeps the message', async () => {
    signIn()
    vi.mocked(apiClient.post).mockRejectedValueOnce({
      isAxiosError: true, response: { status: 429, data: { code: 'feedback.limit' } }
    })
    const wrapper = await render()
    const panel = await open(wrapper)
    await panel.get('textarea').setValue('Frage')
    const form = panel.element.tagName === 'FORM' ? panel : panel.get('form')
    await form.trigger('submit')
    await flushPromises()
    expect(panel.find('[role="alert"]').exists()).toBe(true)
    expect(panel.get('[role="alert"]').text()).toContain('zu viele Nachrichten')
    expect((panel.get('textarea').element as HTMLTextAreaElement).value).toBe('Frage')
    expect(showToast).not.toHaveBeenCalled()
  })
})
