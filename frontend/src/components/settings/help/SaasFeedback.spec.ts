import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../../../services/platform/baseService.js'
import { session } from '../../../services/platform/session.js'
import { applyLanguage } from '../../../i18n/index.js'
import { showToast } from '../../../composables/useToast.ts'
import SaasFeedback from './SaasFeedback.vue'

vi.mock('../../../services/platform/baseService.js', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../../../composables/useToast.ts', () => ({ showToast: vi.fn() }))

/** Exercise the real SaaS service down to the shared client, including the consent boundary. */
describe('SaaS feedback in Help', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    vi.mocked(apiClient.get).mockResolvedValue({ data: { enabled: true, maxLength: 2000 } })
  })

  afterEach(() => {
    session.legal.privacyUrl = ''
  })

  it('stays hidden without a configured channel or when the state cannot be read', async () => {
    vi.mocked(apiClient.get).mockResolvedValueOnce({ data: { enabled: false, maxLength: 2000 } })
      .mockRejectedValueOnce(new Error())
    for (let i = 0; i < 2; i++) {
      const wrapper = mount(SaasFeedback)
      await flushPromises()
      expect(wrapper.find('form').exists()).toBe(false)
    }
    expect(apiClient.get).toHaveBeenCalledWith('/feedback')
  })

  it('sends only the declared fields and resets consent after delivery', async () => {
    applyLanguage('en')
    session.legal.privacyUrl = 'https://example.org/privacy'
    const wrapper = mount(SaasFeedback)
    await flushPromises()
    expect(wrapper.get('a').attributes('href')).toBe(session.legal.privacyUrl)
    expect(wrapper.text()).toContain('ntfy')
    expect(wrapper.get('textarea').attributes('maxlength')).toBe('2000')
    await wrapper.get('textarea').setValue('   ')
    await wrapper.get('form').trigger('submit')
    expect(apiClient.post).not.toHaveBeenCalled()
    await wrapper.get('textarea').setValue('  Hello ')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(apiClient.post).toHaveBeenCalledWith('/feedback', {
      message: 'Hello', category: '', reply: false, language: 'en'
    })
    await wrapper.get('textarea').setValue('Another')
    await wrapper.get('select').setValue('idea')
    await wrapper.get('input').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(apiClient.post).toHaveBeenLastCalledWith('/feedback', {
      message: 'Another', category: 'idea', reply: true, language: 'en'
    })
    expect(wrapper.get('textarea').element.value).toBe('')
    expect(wrapper.get('select').element.value).toBe('')
    expect(wrapper.get('input').element.checked).toBe(false)
    expect(showToast).toHaveBeenCalledTimes(2)
  })

  it('shows the translated refusal and keeps the message', async () => {
    vi.mocked(apiClient.post).mockRejectedValueOnce({
      isAxiosError: true, response: { status: 429, data: { code: 'feedback.limit' } }
    })
    const wrapper = mount(SaasFeedback)
    await flushPromises()
    await wrapper.get('textarea').setValue('Frage')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('zu viele Nachrichten')
    expect(wrapper.get('textarea').element.value).toBe('Frage')
    expect(showToast).not.toHaveBeenCalled()
  })
})
