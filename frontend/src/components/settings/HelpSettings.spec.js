import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import HelpSettings from './HelpSettings.vue'
import feedback from '../../services/api/saasFeedbackService.ts'
import tourService from '../../services/tour/tourService.js'
import { runGuidedTour, runTemplateTour, runTour } from '../../utils/tour/tour.js'
import { session } from '../../services/platform/session.js'

vi.mock('../../services/api/saasFeedbackService.ts', () => ({ default: { state: vi.fn() } }))
vi.mock('../../services/tour/tourService.js', () => ({ default: { state: vi.fn(), save: vi.fn() } }))
vi.mock('../../utils/tour/tour.js', () => ({ runTour: vi.fn(), runTemplateTour: vi.fn(), runGuidedTour: vi.fn() }))

const router = { push: vi.fn() }
const mountHelp = () => mount(HelpSettings, { global: { mocks: { $router: router } } })

beforeEach(() => {
  vi.clearAllMocks()
  feedback.state.mockResolvedValue({ enabled: true, maxLength: 2000 })
  tourService.state.mockResolvedValue({ seen: true, everySession: false, hasDocuments: true })
})

afterEach(() => {
  session.mode = 'selfhost'
  session.demo = false
  session.version = ''
  session.supportEmail = ''
  delete window.__TAURI__
})

describe('HelpSettings', () => {
  it('starts the tour', async () => {
    const wrapper = mountHelp()
    await wrapper.get('[data-testid="help-start-tour"]').trigger('click')
    expect(runTour).toHaveBeenCalledWith(router)
  })

  it('starts the templates tour', async () => {
    const wrapper = mountHelp()
    await wrapper.get('[data-testid="help-start-template-tour"]').trigger('click')
    expect(runTemplateTour).toHaveBeenCalledWith(router)
    expect(runTour).not.toHaveBeenCalled()
  })

  it('starts the interactive first-steps walkthrough (#78)', async () => {
    const wrapper = mountHelp()
    await wrapper.get('[data-testid="help-start-guided"]').trigger('click')
    expect(runGuidedTour).toHaveBeenCalledWith(router)
    expect(runTour).not.toHaveBeenCalled()
  })

  it('self-host: shows and stores "Tour bei jedem Start zeigen"', async () => {
    tourService.save.mockResolvedValue({ seen: true, everySession: true, hasDocuments: true })
    const wrapper = mountHelp()
    await flushPromises()
    const box = wrapper.get('[data-testid="help-every-session"]')
    expect(box.element.checked).toBe(false)
    expect(box.element.disabled).toBe(false)

    box.element.checked = true
    await box.trigger('change')
    await flushPromises()

    expect(tourService.save).toHaveBeenCalledWith({ everySession: true })
    expect(box.element.checked).toBe(true)
  })

  it('says so when the setting cannot be saved', async () => {
    tourService.save.mockRejectedValue(new Error('500'))
    const wrapper = mountHelp()
    await flushPromises()
    const box = wrapper.get('[data-testid="help-every-session"]')
    box.element.checked = true
    await box.trigger('change')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('nicht gespeichert')
  })

  it('demo and SaaS: only the button (the demo shows the tour every session, SaaS stores nothing)', async () => {
    session.demo = true
    let wrapper = mountHelp()
    await flushPromises()
    expect(wrapper.find('[data-testid="help-every-session"]').exists()).toBe(false)
    expect(tourService.state).not.toHaveBeenCalled()
    expect(feedback.state).not.toHaveBeenCalled()

    session.demo = false
    session.mode = 'saas'
    wrapper = mountHelp()
    await flushPromises()
    expect(wrapper.find('[data-testid="help-every-session"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="help-start-tour"]').exists()).toBe(true)
  })
  it('self-host: offers a mail to the address of its .env with version and mode in the subject', async () => {
    session.version = '0.4.0'
    session.supportEmail = 'it@firma.example'
    const wrapper = mountHelp()
    await flushPromises()
    const link = wrapper.get('[data-testid="help-support-mail"]')
    expect(link.text()).toBe('it@firma.example')
    expect(link.attributes('href')).toBe('mailto:it@firma.example?subject=Billery%200.4.0%20(Self-Host)')
  })

  it('self-host without BILLERY_SUPPORT_EMAIL and the demo: no support card', async () => {
    let wrapper = mountHelp()
    await flushPromises()
    expect(wrapper.find('[data-testid="help-support"]').exists()).toBe(false)

    session.demo = true
    session.supportEmail = 'it@firma.example'
    wrapper = mountHelp()
    await flushPromises()
    expect(wrapper.find('[data-testid="help-support"]').exists()).toBe(false)
  })

  it('desktop: opens the bare address through the opener plugin (nothing else is allowed) and asks for the version', async () => {
    session.version = '0.4.0'
    const openUrl = vi.fn().mockResolvedValue(undefined)
    window.__TAURI__ = { dialog: { open: vi.fn() }, opener: { revealItemInDir: vi.fn(), openUrl } }
    const wrapper = mountHelp()
    await flushPromises()
    const link = wrapper.get('[data-testid="help-support-mail"]')
    expect(link.attributes('href')).toBe('mailto:support@billery.de')
    expect(wrapper.get('[data-testid="help-support"]').text()).toContain('Billery 0.4.0 (Desktop)')
    const click = new MouseEvent('click', { cancelable: true })
    link.element.dispatchEvent(click)
    await flushPromises()
    expect(click.defaultPrevented).toBe(true)
    expect(openUrl).toHaveBeenCalledWith('mailto:support@billery.de')
  })

  it('SaaS offers the configured feedback form without a support address', async () => {
    session.mode = 'saas'
    session.supportEmail = 'it@firma.example'
    const wrapper = mountHelp()
    await flushPromises()
    expect(wrapper.find('[data-testid="help-support"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="saas-feedback"]').exists()).toBe(true)
  })
})
