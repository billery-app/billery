import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import LegalSettings from './LegalSettings.vue'
import { session } from '../../services/platform/session.js'

afterEach(() => {
  session.legal = { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' }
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

  it('links the terms and the AV-Vertrag with their versions', () => {
    session.legal = { imprintUrl: '', privacyUrl: '', termsUrl: 'https://billery.example.com/agb', termsVersion: '2027-01', dpaUrl: 'https://billery.example.com/avv', dpaVersion: '1.1' }
    const wrapper = mount(LegalSettings)
    expect(wrapper.get('[data-testid="legal-terms"]').attributes('href')).toBe('https://billery.example.com/agb')
    expect(wrapper.text()).toContain('AGB · Fassung 2027-01')
    expect(wrapper.text()).toContain('AV-Vertrag · Fassung 1.1')
  })
})
