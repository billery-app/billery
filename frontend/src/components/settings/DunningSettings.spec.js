import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import DunningSettings from './DunningSettings.vue'
import { applyLanguage } from '../../i18n/index.js'
import { dismissToast, toasts } from '../../composables/useToast.ts'

const STAGES = [0, 1, 2].map(stage => ({ stage, fee: 0, days: 7, text: `Text ${stage}` }))

async function mountSettings(service) {
  const wrapper = mount(DunningSettings, {
    props: { api: service },
    global: { stubs: { VariableTextInput: true, RouterLink: RouterLinkStub } }
  })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  applyLanguage('de')
  toasts.splice(0).forEach(toast => dismissToast(toast.id))
})

describe('DunningSettings', () => {
  it('shows the defaults of every stage and saves them', async () => {
    const saveSettings = vi.fn().mockImplementation(async stages => stages)
    const wrapper = await mountSettings({ settings: vi.fn().mockResolvedValue(STAGES), saveSettings })

    expect(wrapper.findAll('legend').map(l => l.text())).toEqual(['Zahlungserinnerung', '1. Mahnung', '2. Mahnung'])
    await wrapper.find('#dunning-fee-1').setValue('5')
    await wrapper.find('#dunning-days-1').setValue('10')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(saveSettings.mock.calls[0][0][1]).toEqual({ stage: 1, fee: 5, days: 10, text: 'Text 1' })
    expect(toasts[0].message).toBe('Mahnungsvorgaben gespeichert')
  })

  it('links directly to the email templates tab with its current label in both languages', async () => {
    const wrapper = await mountSettings({ settings: vi.fn().mockResolvedValue(STAGES), saveSettings: vi.fn() })
    const link = wrapper.getComponent(RouterLinkStub)
    expect(link.props('to')).toBe('/settings/mail?tab=templates')
    expect(link.text()).toBe('E-Mail-Vorlagen')

    applyLanguage('en')
    await wrapper.vm.$nextTick()
    expect(link.text()).toBe('Email templates')
  })

  it('shows a refused save', async () => {
    const saveSettings = vi.fn().mockRejectedValue(new Error('Die Zahlungsfrist muss 1 bis 365 Tage betragen.'))
    const wrapper = await mountSettings({ settings: vi.fn().mockResolvedValue(STAGES), saveSettings })

    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(wrapper.find('[role="alert"]').text()).toContain('365 Tage')
  })
})
