import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DemoFeedback from './DemoFeedback.vue'
import { session } from '../../services/platform/session.js'

function api(state = { enabled: true, maxLength: 2000 }, send = vi.fn().mockResolvedValue(undefined)) {
  return { state: vi.fn().mockResolvedValue(state), send }
}

async function render(service) {
  const wrapper = mount(DemoFeedback, {
    props: { api: service },
    global: { mocks: { $route: { path: '/invoices' } } },
    attachTo: document.body
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  session.demo = true
})

afterEach(() => {
  session.demo = false
  document.body.innerHTML = ''
})

describe('DemoFeedback (#60)', () => {
  it('shows nothing and asks nothing outside the demo', async () => {
    session.demo = false
    const service = api()
    const wrapper = await render(service)
    expect(service.state).not.toHaveBeenCalled()
    expect(wrapper.find('[data-testid="demo-feedback"]').exists()).toBe(false)
  })

  it('shows nothing when the demo has no topic, or the server does not answer', async () => {
    expect((await render(api({ enabled: false }))).find('[data-testid="demo-feedback"]').exists()).toBe(false)
    const failing = { state: vi.fn().mockRejectedValue(new Error('500')), send: vi.fn() }
    expect((await render(failing)).find('[data-testid="demo-feedback"]').exists()).toBe(false)
  })

  it('opens the mini form and closes it again, keeping a started text', async () => {
    const wrapper = await render(api())
    const toggle = wrapper.get('[data-testid="demo-feedback-toggle"]')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(wrapper.get('[data-testid="demo-feedback-panel"]').isVisible()).toBe(false)
    await toggle.trigger('click')
    expect(toggle.attributes('aria-expanded')).toBe('true')
    expect(wrapper.get('[data-testid="demo-feedback-panel"]').isVisible()).toBe(true)
    await wrapper.get('[data-testid="demo-feedback-message"]').setValue('Halb geschrieben')
    await wrapper.get('[data-testid="demo-feedback-panel"]').trigger('keydown', { key: 'Escape' })
    expect(wrapper.get('[data-testid="demo-feedback-panel"]').isVisible()).toBe(false)
    await toggle.trigger('click')
    expect(wrapper.get('[data-testid="demo-feedback-message"]').element.value).toBe('Halb geschrieben')
  })

  it('sends the message with what the note says, then thanks and clears the form', async () => {
    const service = api()
    const wrapper = await render(service)
    await wrapper.get('[data-testid="demo-feedback-toggle"]').trigger('click')
    expect(wrapper.text()).toContain('per ntfy an den Betreiber dieser Demo')
    await wrapper.get('input[value="idea"]').setValue(true)
    await wrapper.get('[data-testid="demo-feedback-message"]').setValue('Ein CSV-Export wäre schön.')
    await wrapper.get('[data-testid="demo-feedback-email"]').setValue(' anna@example.com ')
    await wrapper.get('[data-testid="demo-feedback-panel"]').trigger('submit')
    await flushPromises()
    expect(service.send).toHaveBeenCalledWith({
      message: 'Ein CSV-Export wäre schön.',
      category: 'idea',
      email: 'anna@example.com',
      page: '/invoices',
      language: 'de',
      website: ''
    })
    expect(wrapper.get('[data-testid="demo-feedback-thanks"]').text()).toContain('Danke')
    await wrapper.get('.feedback-panel .btn-secondary').trigger('click')
    expect(wrapper.get('[data-testid="demo-feedback-message"]').element.value).toBe('')
  })

  it('does not send an empty message', async () => {
    const service = api()
    const wrapper = await render(service)
    await wrapper.get('[data-testid="demo-feedback-toggle"]').trigger('click')
    expect(wrapper.get('[data-testid="demo-feedback-send"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="demo-feedback-panel"]').trigger('submit')
    expect(service.send).not.toHaveBeenCalled()
  })

  it('shows the server message when a limit is reached, and keeps the text', async () => {
    const send = vi.fn().mockRejectedValue({
      response: { status: 429, data: { code: 'feedback.limit', params: {}, message: 'zu viele' } }
    })
    const wrapper = await render(api(undefined, send))
    await wrapper.get('[data-testid="demo-feedback-toggle"]').trigger('click')
    await wrapper.get('[data-testid="demo-feedback-message"]').setValue('Noch eine')
    await wrapper.get('[data-testid="demo-feedback-panel"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-testid="demo-feedback-error"]').text()).toContain('zu viele Nachrichten')
    expect(wrapper.get('[data-testid="demo-feedback-message"]').element.value).toBe('Noch eine')
  })
})
