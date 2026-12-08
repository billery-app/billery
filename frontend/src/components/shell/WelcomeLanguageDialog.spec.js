import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import WelcomeLanguageDialog from './WelcomeLanguageDialog.vue'
import { applyLanguage, currentLanguage } from '../../i18n/index.js'

afterEach(() => applyLanguage('de'))

function api(result) {
  return {
    setLanguage: result instanceof Error ? vi.fn().mockRejectedValue(result) : vi.fn().mockResolvedValue(result)
  }
}

describe('WelcomeLanguageDialog (first start)', () => {
  it('preselects the given language and speaks it at once', () => {
    const wrapper = mount(WelcomeLanguageDialog, { props: { api: api({ language: 'en' }), initial: 'en' } })
    expect(currentLanguage()).toBe('en')
    expect(wrapper.find('h2').text()).toBe('Welcome to Billery')
    expect(wrapper.find('[data-testid="welcome-language-en"]').element.checked).toBe(true)
  })

  it('switches the dialog when another language is picked, and stores the choice with "Weiter"', async () => {
    const server = api({ language: 'de' })
    const wrapper = mount(WelcomeLanguageDialog, { props: { api: server, initial: 'en' } })
    await wrapper.find('[data-testid="welcome-language-de"]').setValue(true)
    expect(wrapper.find('h2').text()).toBe('Willkommen bei Billery')
    await wrapper.find('[data-testid="welcome-continue"]').trigger('click')
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(server.setLanguage).toHaveBeenCalledWith('de')
    expect(wrapper.emitted('done')).toEqual([['de']])
  })

  it('says so when storing fails and goes on with the second "Weiter", never blocking the app', async () => {
    const server = api(new Error('500'))
    const wrapper = mount(WelcomeLanguageDialog, { props: { api: server, initial: 'en' } })
    await wrapper.find('[data-testid="welcome-continue"]').trigger('click')
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)
    expect(wrapper.emitted('done')).toBeUndefined()
    await wrapper.find('[data-testid="welcome-continue"]').trigger('click')
    expect(wrapper.emitted('done')).toEqual([['en']])
    expect(currentLanguage()).toBe('en') // kept for this visit
  })
})
