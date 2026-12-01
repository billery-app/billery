import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import LegalSettings from './LegalSettings.vue'
import { session } from '../services/session.js'

afterEach(() => {
  session.legal = { imprintUrl: '', privacyUrl: '' }
})

describe('LegalSettings (SaaS)', () => {
  it('links the configured pages in a new tab', () => {
    session.legal = { imprintUrl: 'https://billery.example.com/impressum', privacyUrl: 'https://billery.example.com/datenschutz' }
    const wrapper = mount(LegalSettings)
    const imprint = wrapper.get('[data-testid="legal-imprint"]')
    expect(imprint.text()).toBe('Impressum')
    expect(imprint.attributes('href')).toBe('https://billery.example.com/impressum')
    expect(imprint.attributes('target')).toBe('_blank')
    expect(imprint.attributes('rel')).toBe('noopener noreferrer')
    expect(wrapper.get('[data-testid="legal-privacy"]').text()).toBe('Datenschutzerklärung')
  })

  it('leaves out a page that is not configured', () => {
    session.legal = { imprintUrl: 'https://billery.example.com/impressum', privacyUrl: '' }
    const wrapper = mount(LegalSettings)
    expect(wrapper.find('[data-testid="legal-privacy"]').exists()).toBe(false)
  })
})
